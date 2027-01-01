package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import OpenBracket.{Kind, Place}
import TreeReader.*

/** Reads the templates, parameters, extension tags, comments, ignored marks and headings of a
  * wikitext as MediaWiki's preprocessor does (`Preprocessor_Hash` of 1.47), for a page that is
  * viewed or for one that is transcluded.
  *
  * It goes over the text once. Every bracket that opens is put on a stack and its characters are
  * kept as text; the nodes that follow it are added to the one list of [[nodes]]. When it closes,
  * the nodes after it are taken from the list's end and become one node. So a bracket that never
  * closes needs nothing done: it is text already, and what it held stands after it. No nesting of
  * brackets is a call inside a call, and no node is moved more than once for each element it is in.
  * The content of a tag that holds wikitext is read by a reader of its own; a tag cannot hold
  * itself, so such readers are never more deeply nested than there are such tags.
  */
private final class TreeReader(
    source: String,
    within: Span,
    syntax: WikiSyntax,
    reading: Reading,
    finish: Vector[Node] => Vector[Node]
):

  private val text = Stretch(source, within)

  // The state of the reading.
  // scalafix:off DisableSyntax.var
  /** Where the reading is. */
  private var at = text.start

  /** Where the text begins that is read and not yet a node. */
  private var textFrom = text.start

  /** What is open, the innermost first. */
  private var open = List.empty[OpenBracket]

  /** That no `>` follows, so that no tag is looked for again. */
  private var noTagEnds = false
  // scalafix:on DisableSyntax.var

  private val nodes = mutable.ArrayBuffer.empty[Node]

  /** How many of each kind are open. */
  private val depths = Array.fill(Kind.values.length)(0)

  /** The tags of which no closing one follows, so that it is not looked for again. */
  private val unclosed = mutable.Set.empty[String]

  /** The numbers of the headings, by the places where they begin. */
  private val numbers = mutable.Map.empty[Int, Int]

  /** Whether only what stands between `<onlyinclude>` and `</onlyinclude>` counts. MediaWiki looks
    * for just these two texts, so with a blank or a capital in it a tag is none.
    */
  private val hasPieces = reading == Reading.Transcluded &&
    text.find(PieceStart, text.start).nonEmpty && text.find(PieceEnd, text.start).nonEmpty

  private def read(): Vector[Node] =
    if hasPieces then leaveOutToPiece()
    beginLine()
    while at < text.end do step()
    open.headOption.filter(_.kind == Kind.Line).foreach(endHeading)
    addTextUntil(text.end)
    nodes.mapInPlace:
      case heading: Node.Heading => heading.copy(number = numbers.get(heading.span.start))
      case node                  => node
    siblings(0, nodes.size)

  private def step(): Unit = text(at) match
    case '\n'                         => endLine()
    case '<'                          => readAngle()
    case '{'                          => openRun(Kind.Braces, afterDash = false)
    case '['                          => openRun(Kind.Squares, afterDash = false)
    case '-' if text.has('{', at + 1) => openVariant()
    case '}' | ']'                    => close()
    case '|'                          => readPipe()
    case '='                          => readEquals()
    case _                            => at += 1

  /** Leaves out all up to the next piece. Without one the reading ends here, and what is open stays
    * text, a heading's line too.
    */
  private def leaveOutToPiece(): Unit =
    val piece = text.find(PieceStart, at).map(_ + PieceStart.length)
    add(Node.Ignored(Span(at, piece.getOrElse(text.end))))
    if piece.isEmpty then open = Nil

  // Nodes

  /** Makes a node of the text before `until` that is not one yet. */
  private def addTextUntil(until: Int): Unit =
    if textFrom < until then nodes += Node.Text(Span(textFrom, until))
    textFrom = until

  /** Reads the next `length` characters as a text of their own, which may turn out to be a mark. */
  private def readMark(length: Int): Place =
    addTextUntil(at)
    val mark = Place(at, nodes.size)
    at += length
    addTextUntil(at)
    mark

  /** Adds a node, whose end is where the reading goes on. */
  private def add(node: Node): Unit =
    addTextUntil(node.span.start)
    nodes += node
    at = node.span.end
    textFrom = at

  /** The nodes from the index `from` until `until`, a whole list of siblings, as [[finish]] leaves
    * them.
    */
  private def siblings(from: Int, until: Int): Vector[Node] = finish(joined(from, until))

  /** The nodes from the index `from` until `until`, with neighbouring texts as one. */
  private def joined(from: Int, until: Int): Vector[Node] =
    nodes.view
      .slice(from, until)
      .foldLeft(Vector.empty[Node]): (done, node) =>
        (done.lastOption, node) match
          case (_, Node.Text(span)) if span.start == span.end => done
          case (Some(Node.Text(before)), Node.Text(span))     =>
            done.updated(done.size - 1, Node.Text(Span(before.start, span.end)))
          case _ => done :+ node

  // Lines and headings

  /** A line that begins with `=` may be a heading. A single `=` in an argument that has no name yet
    * is the one after its name instead.
    */
  private def beginLine(): Unit =
    val count = text.run('=', at, MostLevels)
    if count > 1 || (count == 1 && !awaitsEquals) then
      addTextUntil(at)
      push(OpenBracket(Kind.Line, at, count, nodes.size, afterDash = false))
      at += count

  /** The end of a heading's line belongs to no heading: it is read once more, as the start of the
    * next line.
    */
  private def endLine(): Unit = open.headOption match
    case Some(line) if line.kind == Kind.Line => endHeading(line)
    case _                                    =>
      at += 1
      beginLine()

  /** Makes a heading of the line that ends here, or leaves it as it is. */
  private def endHeading(line: OpenBracket): Unit =
    pop()
    val level = levelOf(line)
    if level > 0 then
      addTextUntil(at)
      val children = siblings(line.mark, nodes.size)
      nodes.takeInPlace(line.mark)
      numbers(line.from) = numbers.size + 1
      nodes += Node.Heading(Span(line.from, at), level, None, children)

  /** The level of a heading is the smaller number of `=` at the two ends of its line; blanks and
    * comments may follow the last ones. A line of nothing but `=` is parted in two around at least
    * one of them, which is its text.
    */
  private def levelOf(line: OpenBracket): Int =
    val lineEnd = text.beforeBlanks(at)
    val until = line.comments.filter(_.end == lineEnd).fold(lineEnd)(_.start)
    val closing = text.runBefore('=', until)
    if until - closing == line.from then math.min(MostLevels, (closing - 1) / LineEnds)
    else math.min(closing, line.count)

  // Brackets

  private def push(bracket: OpenBracket): Unit =
    open = bracket :: open
    depths(bracket.kind.ordinal) += 1

  private def pop(): Unit =
    open.headOption.foreach(bracket => depths(bracket.kind.ordinal) -= 1)
    open = open.drop(1)

  /** MediaWiki reads no more than so many open brackets of a kind; further ones are text. */
  private def isFull(kind: Kind): Boolean = depths(kind.ordinal) >= MostOpen

  /** All the same brackets that stand together open at once; a single one is text. */
  private def openRun(kind: Kind, afterDash: Boolean): Unit =
    openBracket(kind, text.run(text(at), at), afterDash)

  /** In `-{{` the braces belong together and the `-` is text, as long as two of them are left. */
  private def openVariant(): Unit =
    if text.has("{{", at + 1) then
      at += 1
      openRun(Kind.Braces, afterDash = true)
    else openBracket(Kind.Variant, Shortest, afterDash = false)

  private def openBracket(kind: Kind, count: Int, afterDash: Boolean): Unit =
    if count < Shortest || isFull(kind) then at += count
    else
      val mark = readMark(count)
      push(OpenBracket(kind, mark.at, count, mark.node, afterDash))

  private def close(): Unit =
    open.headOption.map(bracket => (bracket, closingLength(bracket.kind, bracket.count))) match
      case Some((bracket, length)) if length > 0 => closeBracket(bracket, length)
      case _                                     => at += 1

  /** How many characters here close a bracket that `count` characters opened: as many as have a
    * meaning, three or two, or 0.
    */
  private def closingLength(kind: Kind, count: Int): Int = kind match
    case Kind.Variant               => if text.has("}-", at) then Shortest else 0
    case Kind.Line                  => 0
    case Kind.Braces | Kind.Squares =>
      val length = text.run(kind.close, at, math.min(count, kind.most))
      if length < Shortest then 0 else length

  /** Closes the inner `length` characters of `bracket`. The others stay open if there are enough of
    * them, and what has closed is then the first thing they hold.
    */
  private def closeBracket(bracket: OpenBracket, length: Int): Unit =
    pop()
    if bracket.kind == Kind.Braces then replaceWithCall(bracket, length) else at += length
    val left = bracket.without(length)
    if left.count >= Shortest then push(left)
    else if left.count == 1 && left.afterDash then
      push(OpenBracket(Kind.Variant, left.from - 1, Shortest, left.mark, afterDash = false))

  /** Puts a template or a parameter in the place of the nodes since its opening braces. */
  private def replaceWithCall(bracket: OpenBracket, length: Int): Unit =
    addTextUntil(at)
    val start = bracket.from + bracket.count - length
    val span = Span(start, at + length)
    val name = part(bracket.content, bracket.pipes.headOption.fold(here)(_.at))
    val arguments = argumentsOf(bracket)
    nodes.takeInPlace(bracket.mark)
    nodes += Node.Text(Span(bracket.from, start))
    textFrom = start
    add(
      if length == Shortest then Node.Template(span, name, arguments)
      else Node.Parameter(span, name, arguments)
    )

  private def argumentsOf(bracket: OpenBracket): Vector[Argument] =
    val ends = bracket.pipes.drop(1).map(_.at) :+ here
    bracket.pipes
      .zip(ends)
      .map: (pipe, end) =>
        pipe.equals match
          case Some(equals) => Argument(Some(part(pipe.at.next, equals)), part(equals.next, end))
          case None         => Argument(None, part(pipe.at.next, end))

  private def here: Place = Place(at, nodes.size)

  private def part(from: Place, until: Place): Part =
    Part(Span(from.at, until.at), siblings(from.node, until.node))

  // Arguments

  private def awaitsEquals: Boolean = open.headOption.exists(_.awaitsEquals)

  /** A `|` begins the next argument of what is innermost. In the last bracket that may open at all
    * it is text, as in MediaWiki.
    */
  private def readPipe(): Unit = changeInnermost(bracket =>
    Option.when(bracket.kind.hasParts && !isFull(bracket.kind))(bracket.withPipe(readMark(1)))
  )

  private def readEquals(): Unit =
    changeInnermost(bracket => Option.when(bracket.awaitsEquals)(bracket.withEquals(readMark(1))))

  /** Puts another state of the innermost bracket in its place, or reads one character as text. */
  private def changeInnermost(change: OpenBracket => Option[OpenBracket]): Unit =
    open.headOption.flatMap(change) match
      case Some(changed) => open = changed :: open.drop(1)
      case None          => at += 1

  // Comments

  private def readAngle(): Unit =
    if hasPieces && text.has(PieceEnd, at) then leaveOutToPiece()
    else if text.has(CommentStart, at) then readComment()
    else
      openingTag() match
        case Some(tag) => readTag(tag)
        case None      => at += 1

  private def readComment(): Unit =
    val blanks = text.beforeBlanks(at)
    commentEnd(at) match
      case None      => add(Node.Comment(Span(at, text.end)))
      case Some(end) =>
        val line = if text.has('\n', blanks - 1) then commentsFrom(blanks, at) else Vector.empty
        if line.lastOption.exists(last => text.has('\n', last.end)) then addCommentLine(line)
        else
          add(Node.Comment(Span(at, end)))
          open = open match
            case bracket :: outer => bracket.withComment(blanks, end) :: outer
            case Nil              => Nil

  /** Comments with a line to themselves take all of it, its end too, so that no empty line is left:
    * each takes the blanks after it, and the first also those before it.
    */
  private def addCommentLine(comments: Vector[Span]): Unit =
    comments.dropRight(1).foreach(span => add(Node.Comment(span)))
    comments.lastOption.foreach(last => add(Node.Comment(Span(last.start, last.end + 1))))
    beginLine()

  /** The comments that follow one another, each with the blanks after it; the first one's `<!--` is
    * at `comment`, with blanks from `from` on.
    */
  private def commentsFrom(from: Int, comment: Int): Vector[Span] =
    @tailrec
    def next(from: Int, comment: Int, found: Vector[Span]): Vector[Span] =
      commentEnd(comment) match
        case None      => found
        case Some(end) =>
          val until = text.afterBlanks(end)
          val comments = found :+ Span(from, until)
          if text.has(CommentStart, until) then next(until, until, comments) else comments
    next(from, comment, Vector.empty)

  private def commentEnd(start: Int): Option[Int] =
    text.find(CommentEnd, start + CommentStart.length).map(_ + CommentEnd.length)

  // Tags

  /** The tag that opens here, if it is one that MediaWiki knows and its `>` follows. */
  private def openingTag(): Option[OpeningTag] =
    for
      nameEnd <- text.tagNameEnd(at + 1)
      name = source.substring(at + 1, nameEnd)
      if isTag(Stretch.lowerCase(name), syntax, reading)
      end <- tagEnd(nameEnd)
    yield OpeningTag(name, end)

  private def tagEnd(from: Int): Option[Int] =
    val found = if noTagEnds then None else text.find('>', from)
    noTagEnds = found.isEmpty
    found.map(_ + 1)

  /** A tag that closes itself (`/>`) has no content. One whose closing tag is missing is text, but
    * the element that is left out, when written in lower case, then runs to the end of the text.
    */
  private def readTag(opening: OpeningTag): Unit =
    val tag = Stretch.lowerCase(opening.name)
    if reading.marks(tag) then add(Node.Ignored(Span(at, opening.end)))
    else if text.has("/>", opening.end - "/>".length) then addElement(tag, opening.end, None)
    else
      closingTag(tag, opening.end) match
        case Some(closing) =>
          addElement(tag, closing.end, Some(Span(opening.end, closing.start)))
        case None if opening.name == reading.leftOut => add(Node.Ignored(Span(at, text.end)))
        case None                                    => at = opening.end

  private def addElement(tag: String, end: Int, content: Option[Span]): Unit =
    val span = Span(at, end)
    add(
      if tag == reading.leftOut then Node.Ignored(span)
      else Node.Extension(span, tag, content, childrenOf(tag, content))
    )

  /** The nodes of the content of `tag`, if that is wikitext: it is read as a text of its own. */
  private def childrenOf(tag: String, content: Option[Span]): Vector[Node] =
    content
      .filter(_ => WikiSyntax.WikitextTags(tag))
      .fold(Vector.empty[Node])(TreeReader.read(source, _, syntax, reading, finish))

  private def closingTag(tag: String, from: Int): Option[Span] =
    val found = if unclosed(tag) then None else text.closingTag(tag, from)
    if found.isEmpty then unclosed += tag
    found

private[wikitext] object TreeReader:

  /** The nodes of the part `within` of `source`, a page that is viewed, read as if it stood alone;
    * the spans are those of `source`. Links are still text, as in the tree of MediaWiki's
    * preprocessor.
    */
  def read(source: String, within: Span, syntax: WikiSyntax): Vector[Node] =
    read(source, within, syntax, Reading.Viewed)

  /** The same, read for `reading`. */
  def read(source: String, within: Span, syntax: WikiSyntax, reading: Reading): Vector[Node] =
    read(source, within, syntax, reading, identity)

  /** The same, with each list of siblings (the page, a part of a call, a heading's line, a tag's
    * content) as `finish` leaves it. It gets every list once, when that is whole, those inside a
    * node before the one the node is in. So what is found in the texts needs no walk of the tree.
    */
  def read(
      source: String,
      within: Span,
      syntax: WikiSyntax,
      reading: Reading,
      finish: Vector[Node] => Vector[Node]
  ): Vector[Node] =
    TreeReader(source, within, syntax, reading, finish).read()

  /** Whether `name`, in lower case and with its `/` when it closes, is that of a tag that means
    * something in a page that is viewed.
    */
  def isTag(name: String, syntax: WikiSyntax): Boolean = isTag(name, syntax, Reading.Viewed)

  private def isTag(name: String, syntax: WikiSyntax, reading: Reading): Boolean =
    syntax.words.extensionTags(name) || reading.marks(name) || name == reading.leftOut

  /** A tag's `name` as written, and the `end` of the tag that opens. */
  private final case class OpeningTag(name: String, end: Int)

  /** One bracket alone means nothing. */
  private val Shortest = 2

  private[wikitext] val MostLevels = 6

  /** The ends of a heading's line, each with its `=`. */
  private[wikitext] val LineEnds = 2

  /** MediaWiki reads no more open brackets of a kind. */
  val MostOpen: Int = 5000

  private val CommentStart = "<!--"
  private val CommentEnd = "-->"

  private val PieceStart = "<onlyinclude>"
  private val PieceEnd = "</onlyinclude>"
