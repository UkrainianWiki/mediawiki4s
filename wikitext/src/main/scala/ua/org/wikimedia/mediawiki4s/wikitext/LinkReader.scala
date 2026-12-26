package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import LinkReader.*

/** Finds the links in the text of `siblings` as MediaWiki 1.47 does
  * (`Parser::handleInternalLinks2`).
  *
  * The text is cut at every `[[`, and each piece is looked at alone: it is a link when it has an
  * end of its own. So of links in links only the innermost is one. Only a file may hold links in
  * its caption: when its piece has no end, the pieces after it are searched for one. No piece is
  * searched twice, so the time grows with the text and not with the number of `[[` in it.
  *
  * A position here is one in the text of `siblings`. Only the methods that make nodes, the last
  * ones, turn it into a place of the source.
  */
private final class LinkReader(source: String, siblings: Siblings, syntax: WikiSyntax):

  private val text = siblings.text
  private val pieces = piecesFrom(text.indexOf(Opening), Vector.empty)

  @tailrec
  private def piecesFrom(opening: Int, found: Vector[Piece]): Vector[Piece] =
    if opening < 0 then found
    else
      val start = opening + Opening.length
      val next = text.indexOf(Opening, start)
      piecesFrom(next, found :+ Piece(start, if next < 0 then text.length else next))

  /** The links from the piece `n` on, after those already `found`. The pieces before `searched`
    * were searched for a file's end in vain, so no other file among them has one either.
    */
  @tailrec
  private def linksFrom(n: Int, searched: Int, found: Vector[Found]): Vector[Found] =
    if n >= pieces.size then found
    else
      val piece = pieces(n)
      linkIn(piece) match
        case Some(link) => linksFrom(n + 1, searched, found :+ link)
        case None if n < searched || !opensCaption(piece) => linksFrom(n + 1, searched, found)
        case None                                         =>
          captionEnd(n + 1) match
            case CaptionEnd.At(last, end) =>
              linksFrom(last + 1, searched, found :+ fileOf(n, last, end))
            case CaptionEnd.Missing(next) => linksFrom(n + 1, next, found)

  /** The link that a piece is, if it has an end of its own: `]]` after the target, or `|`, a label
    * of at least one character and the first `]]` after that character.
    */
  private def linkIn(piece: Piece): Option[Found] =
    val targetEnd = endOfTarget(piece.start, piece)
    for
      end <- endOfLink(targetEnd, piece)
      kind <- kindOf(piece, targetEnd)
    yield Found(kind, piece.start, targetEnd, end, Vector.empty)

  private def endOfLink(targetEnd: Int, piece: Piece): Option[Int] =
    if hasBar(targetEnd, piece) then
      val label = targetEnd + 1
      closingIn(label + 1, piece).map(withSquare(label, _, piece))
    else Option.when(text.startsWith(Closing, targetEnd))(targetEnd)

  /** Of three `]` in a row the first belongs to a label that holds a `[`: it closes the link to a
    * web page in `[[a|[https://example.org b]]]`.
    */
  private def withSquare(label: Int, end: Int, piece: Piece): Int =
    val third = end + Closing.length
    if third < piece.end && text.charAt(third) == ']' && text.indexOf('[', label, end) >= 0
    then end + 1
    else end

  // Files with links in their captions

  /** Whether a piece without an end of its own begins a file's caption. */
  private def opensCaption(piece: Piece): Boolean =
    val targetEnd = endOfTarget(piece.start, piece)
    hasBar(targetEnd, piece) && kindOf(piece, targetEnd).contains(LinkTarget.File)

  /** Looks for the end of a caption from the piece `n` on. A piece with one `]]` is a link in the
    * caption, or a text like one; in a piece with two the second ends the caption; one with none
    * ends the search.
    */
  @tailrec
  private def captionEnd(n: Int): CaptionEnd =
    if n >= pieces.size then CaptionEnd.Missing(n)
    else
      val piece = pieces(n)
      closingIn(piece.start, piece) match
        case None        => CaptionEnd.Missing(n + 1)
        case Some(first) =>
          closingIn(first + Closing.length, piece) match
            case Some(second) => CaptionEnd.At(n, second)
            case None         => captionEnd(n + 1)

  /** The file that opens with the piece `first` and whose caption ends at `end`, in the piece
    * `last`. No file in it has a caption with links: its end would have ended this one.
    */
  private def fileOf(first: Int, last: Int, end: Int): Found =
    val piece = pieces(first)
    val inside = pieces.slice(first + 1, last) :+ Piece(pieces(last).start, end)
    Found(
      LinkTarget.File,
      piece.start,
      endOfTarget(piece.start, piece),
      end,
      inside.filterNot(hasStyleInTarget).flatMap(linkIn)
    )

  /** Whether the target of a piece in a caption holds a mark of italic or bold. MediaWiki makes
    * tags of a caption's marks before it looks for the links there, and no page's name can hold a
    * tag.
    */
  private def hasStyleInTarget(piece: Piece): Boolean =
    text.indexOf(StyleMark, piece.start, endOfTarget(piece.start, piece)) >= 0

  // The parts of a piece

  /** The first character that no target can have. */
  @tailrec
  private def endOfTarget(from: Int, piece: Piece): Int =
    if from >= piece.end || isNeverInTarget(text.charAt(from)) || beginsTag(from) ||
      isCallAsText(from)
    then from
    else endOfTarget(from + 1, piece)

  /** Whether an HTML tag may begin at `at`. MediaWiki has any other `<`, and every `>`, as `&lt;`
    * and `&gt;` by now. Those end no target, though only the name of a section can have them.
    */
  private def beginsTag(at: Int): Boolean =
    text.charAt(at) == '<' && at + 1 < text.length && beginsTagName(text.charAt(at + 1))

  /** Whether a call stands at `at` whose name no page can have. The wiki shows it as it is written,
    * and no target can have its braces.
    */
  private def isCallAsText(at: Int): Boolean =
    text.charAt(at) == Siblings.Unknown && (siblings.nodeAt(at) match
      case call: Node.Template =>
        TemplateNames.of(source, call, syntax) == CalledName.Impossible
      case _ => false)

  private def kindOf(piece: Piece, targetEnd: Int): Option[LinkTarget] =
    Option
      .when(targetEnd > piece.start)(text.substring(piece.start, targetEnd))
      .flatMap(LinkTarget.of(_, syntax))

  private def hasBar(at: Int, piece: Piece): Boolean = at < piece.end && text.charAt(at) == '|'

  /** The first `]]` of `piece` from `from` on. */
  private def closingIn(from: Int, piece: Piece): Option[Int] =
    Option.when(from <= piece.end)(text.indexOf(Closing, from, piece.end)).filter(_ >= 0)

  // Nodes

  /** The nodes of the source in `span`, with `links` in the places of what they are made of. */
  private def nodesOf(span: Span, links: Vector[Found]): Vector[Node] =
    val nodes = links.map(nodeOf)
    val between = spansBetween(span, nodes.map(_.span)).map(siblings.in)
    between.zipAll(nodes.map(Vector(_)), Vector.empty, Vector.empty).flatMap(_ ++ _)

  private def nodeOf(link: Found): Node =
    val target = siblings.between(link.target - 1, link.targetEnd)
    Node.Link(
      Span(siblings.place(link.target - Opening.length), siblings.place(link.end + 1) + 1),
      Part(target, siblings.in(target)),
      if link.end == link.targetEnd then Vector.empty else partsOf(link)
    )

  /** What follows the target: the parts of a file, or the label of any other link, with every `|`
    * in it.
    */
  private def partsOf(link: Found): Vector[Part] =
    val span = siblings.between(link.targetEnd, link.end)
    val nodes = nodesOf(span, link.inside)
    link.kind match
      case LinkTarget.File => fileParts(source, span, nodes)
      case LinkTarget.Page => Vector(Part(span, nodes))

private[wikitext] object LinkReader:

  /** `nodes`, which stand one after another in `source`, with the links in their texts as nodes. */
  def read(source: String, nodes: Vector[Node], syntax: WikiSyntax): Vector[Node] =
    val walls = nodes.indices.filter(n => isWall(source, nodes(n))).toVector
    val starts = 0 +: walls.map(_ + 1)
    val ends = walls :+ nodes.size
    starts
      .zip(ends)
      .flatMap: (from, until) =>
        readRun(source, nodes.slice(from, until), syntax) ++ nodes.slice(until, until + 1)

  /** Whether no link can reach over `node`: a heading with brackets of links in its own text. They
    * are part of the text around it for MediaWiki, but a link is only looked for among siblings.
    */
  private def isWall(source: String, node: Node): Boolean = node match
    case Node.Heading(_, _, children) =>
      children.exists:
        case Node.Text(span) => holds(source, span, Opening) || holds(source, span, Closing)
        case _: (Node.Link | Node.Heading) => true
        case _                             => false
    case _ => false

  private def readRun(source: String, nodes: Vector[Node], syntax: WikiSyntax): Vector[Node] =
    val mayHoldLinks = nodes.exists:
      case Node.Text(span) => holds(source, span, "[")
      case _               => false
    if !mayHoldLinks then nodes
    else
      val reader = LinkReader(source, Siblings(source, nodes), syntax)
      reader.linksFrom(0, 0, Vector.empty) match
        case Vector() => nodes
        case links    => reader.nodesOf(Span(nodes.head.span.start, nodes.last.span.end), links)

  private def holds(source: String, span: Span, text: String): Boolean =
    source.indexOf(text, span.start, span.end) >= 0

  private val Opening = "[["
  private val Closing = "]]"

  /** Two make a text italic, three make it bold. */
  private val StyleMark = "''"

  /** What stands between a `[[` and the next one. */
  private final case class Piece(start: Int, end: Int)

  /** A link whose target begins at `target` and ends at `targetEnd`, whose `]]` is at `end`, and
    * the links `inside` its caption.
    */
  private final case class Found(
      kind: LinkTarget,
      target: Int,
      targetEnd: Int,
      end: Int,
      inside: Vector[Found]
  )

  /** What the search for the end of a caption gave. */
  private enum CaptionEnd:

    /** The `]]` at `end`, in the piece `last`. */
    case At(last: Int, end: Int)

    /** None; the pieces before `next` were searched. */
    case Missing(next: Int)

  private def isNeverInTarget(char: Char): Boolean =
    "[]{}|".indexOf(char) >= 0 || char < ' ' || char == '\u007f'

  private def beginsTagName(char: Char): Boolean =
    char == '/' || (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z')

  /** The parts of `whole` before, between and after `spans`, which stand in it in order. */
  def spansBetween(whole: Span, spans: Vector[Span]): Vector[Span] =
    val starts = whole.start +: spans.map(_.end)
    val ends = spans.map(_.start) :+ whole.end
    starts.zip(ends).map(Span(_, _))

  /** The parts of a file: `nodes`, those of `span`, parted at every `|` that is in no link. */
  private def fileParts(source: String, span: Span, nodes: Vector[Node]): Vector[Part] =
    val caption = Siblings(source, nodes)
    val bars = barsIn(caption.text).map(caption.place).map(at => Span(at, at + 1))
    spansBetween(span, bars).map(part => Part(part, caption.in(part)))

  /** The `|` that part a file's caption: those outside `-{…}-`, a text for the variants of a
    * language. MediaWiki only counts the two marks, so after a `}-` too many none does
    * (`StringUtils::delimiterExplode`).
    */
  private def barsIn(caption: String): Vector[Int] =
    VariantOrBar
      .findAllMatchIn(caption)
      .foldLeft(Bars(0, Vector.empty)): (bars, mark) =>
        mark.matched match
          case "-{" => bars.copy(depth = bars.depth + 1)
          case "}-" => bars.copy(depth = bars.depth - 1)
          case _    => if bars.depth == 0 then bars.copy(at = bars.at :+ mark.start) else bars
      .at

  private val VariantOrBar = """-\{|\}-|\|""".r

  /** The `|` found, and how many `-{` are open. */
  private final case class Bars(depth: Int, at: Vector[Int])
