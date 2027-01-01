package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.mutable

import ListTag.Element
import SourceLines.*
import TableTag.Kind

/** The text of `nodes`, which stand one after another in `source`, as MediaWiki has it when it
  * looks for tables and lists, line by line. By then comments and ignored marks are gone. A call, a
  * parameter and an extension's tag are one character each, so none is cut and no end of a line in
  * them counts; `{{!}}` is the `|` that it gives, and what stands in an HTML tag is hidden.
  *
  * A position is one in [[text]]; [[span]] and [[place]] turn it into one of the source.
  */
private[wikitext] final class SourceLines(source: String, nodes: Vector[Node], syntax: WikiSyntax):

  private val siblings = Siblings(source, flat(nodes), isBar(source, syntax))

  /** Where the nodes end in the source. */
  val end: Int = nodes.lastOption.fold(0)(_.span.end)

  private val hidden = Hidden(siblings.text)

  val text: String = hidden.text

  /** The tag of HTML that begins at `at`, if one does. */
  def tagAt(at: Int): Option[Tag] = SourceLines.tagAt(siblings.text, at)

  /** The extension's tag that the character at `at` stands for. */
  def extensionAt(at: Int): Option[Node.Extension] =
    Option
      .when(siblings.text.charAt(at) == Siblings.Marker)(siblings.nodeAt(at))
      .collect { case tag: Node.Extension => tag }

  /** The link to a page that the character at `at` stands for. */
  def linkAt(at: Int): Option[Node.Link] =
    Option
      .when(siblings.text.charAt(at) == Siblings.Marker)(siblings.nodeAt(at))
      .collect { case link: Node.Link => link }

  /** The tags of HTML in the order of the text. */
  def tags: Vector[Tag] = hidden.tags

  /** `tag` as it stands in the source. */
  def spanOf(tag: Tag): Span = Span(place(tag.start), after(tag.end))

  /** What `tag` says by the names of its attributes. What is no text in a value, such as a call, is
    * there as it is written, and the text that it may give is none of the names.
    */
  def attributesOf(tag: Tag): Map[String, String] =
    val from = tag.start + 1 + tag.name.length
    val until = if isClosed(tag) then tag.end - 1 else tag.end
    TagAttributes
      .read(siblings.text.substring(from, until))((start, end) => valueIn(from + start, from + end))
      .toMap

  private def valueIn(from: Int, until: Int): String =
    val text = siblings.text
    val start = firstIn(text, from, until)
    val end = lastIn(text, start, until)
    val others = (start until end).filter: at =>
      (text.charAt(at) == Siblings.Unknown || text.charAt(at) == Siblings.Marker) &&
        !siblings.nodeAt(at).isInstanceOf[Node.Text]
    if others.isEmpty then TagAttributes.valueOf(text.substring(start, end))
    else
      val pieces = (start +: others.map(_ + 1))
        .zip(others :+ end)
        .map: (first, last) =>
          CharacterReferences.decoded(TagAttributes.withSingleBlanks(text.substring(first, last)))
      pieces
        .zipAll(others.map(at => siblings.nodeAt(at).span.in(source)), "", "")
        .map(_ + _)
        .mkString

  /** The tags of HTML that a table is made of, in their order. */
  def tableTags: Vector[TableTag] = tagsOf(TableParts): (tag, kind) =>
    val until = tag.end + 1
    if tag.isEnd then TableTag.End(kind, tag.start, tag.start, until)
    else
      val from = tag.start + 1 + tag.name.length
      val end = if isClosed(tag) then tag.end - 1 else tag.end
      TableTag.Begin(
        kind,
        tag.start,
        tag.start,
        until,
        // Its ends are looked for in the page's own text, since this one hides them.
        trimmedIn(siblings.text, from, end),
        Covered.of(siblings.text.substring(from, end)),
        isHtml = true,
        isFirst = false,
        line = tag.start
      )

  /** The tags of HTML that begin and end lists, in their order. Only an item can be empty:
    * MediaWiki reads `<ul/>` as `<ul>`.
    */
  def listTags: Vector[ListTag] =
    tagsOf(ListParts): (tag, element) =>
      val until = tag.end + 1
      if tag.isEnd then Vector(ListTag.End(element, tag.start, until, isHtml = true))
      else
        val begin = ListTag.Begin(element, tag.start, tag.start, until, isHtml = true)
        if isClosed(tag) && Element.Items(element) then
          Vector(begin, ListTag.End(element, tag.end, until, isHtml = true))
        else Vector(begin)
    .flatten

  private def tagsOf[A, B](parts: Map[String, A])(read: (Tag, A) => B): Vector[B] =
    hidden.tags.flatMap(tag => parts.get(tag.name).map(read(tag, _)))

  /** Whether a `/` ends the tag, which begins something: `<name/>`. */
  def isClosed(tag: Tag): Boolean = siblings.text.charAt(tag.end - 1) == '/'

  /** Where in the source the character at `at` stands; behind the last one, where the nodes end. */
  def place(at: Int): Int = if at < text.length then siblings.place(at) else end

  /** Where what stands behind the character at `at` begins. */
  def after(at: Int): Int = siblings.after(at)

  /** The first character that stands at `place` of the source or behind it. */
  def at(place: Int): Int =
    @tailrec def between(from: Int, until: Int): Int =
      if from >= until then from
      else
        val middle = (from + until) >>> 1
        if siblings.place(middle) < place then between(middle + 1, until)
        else between(from, middle)
    between(0, text.length)

  /** The source from behind the character before `from` until the one at `until`, so with the
    * comments at both ends.
    */
  def between(from: Int, until: Int): Span = Span(after(from - 1), place(until))

  /** The source from the character at `from` until that at `until`. */
  def span(from: Int, until: Int): Span = Span(place(from), place(until))

  /** The same without the blanks at its ends; it begins behind the character before `from`. */
  def trimmed(from: Int, until: Int): Span = trimmedIn(text, from, until)

  private def trimmedIn(text: String, from: Int, until: Int): Span =
    val start = firstIn(text, from, until)
    if start == until then
      val nowhere = after(from - 1)
      Span(nowhere, nowhere)
    else Span(place(start), after(lastIn(text, start, until) - 1))

  def afterBlanks(from: Int, until: Int): Int = firstIn(text, from, until)

  def beforeBlanks(from: Int, until: Int): Int = lastIn(text, from, until)

  /** Whether the character at `at` stands for a call or a parameter. */
  def isCall(at: Int): Boolean =
    text.charAt(at) == Siblings.Unknown && (siblings.nodeAt(at) match
      case _: (Node.Template | Node.Parameter) => true
      case _                                   => false)

  /** Gives `read` each line, from its first character until its end. */
  def foreach(read: (Int, Int) => Unit): Unit = linesIn(0, text.length)(read)

  /** The same of what stands from `start` until `until`. */
  def linesIn(start: Int, until: Int)(read: (Int, Int) => Unit): Unit =
    @tailrec def from(at: Int): Unit =
      val end = text.indexOf('\n', at)
      val isLast = end < 0 || end >= until
      read(at, if isLast then until else end)
      if !isLast then from(end + 1)
    from(start)

private[wikitext] object SourceLines:

  /** The levels of headings in HTML. */
  private val MostLevels = 6

  /** The name of the variable that gives a `|`. */
  private val Bar = "!"

  /** Whether a node of `source` is the `{{!}}` that gives a `|`. */
  def isBar(source: String, syntax: WikiSyntax): Node => Boolean =
    val hasBars = syntax.variableId(Bar).isDefined
    node =>
      node match
        case Node.Template(_, Part(_, Vector(Node.Text(name))), Vector()) =>
          hasBars && Blanks.trimmed(name.in(source)) == Bar
        case _ => false

  /** A tag of HTML from the `<` at `start` to the `>` at `end`: `</name>` when it `isEnd`.
    * `<name/>` begins one, as in HTML.
    */
  final case class Tag(name: String, start: Int, end: Int, isEnd: Boolean)

  /** What a table in HTML is made of. */
  private val TableParts = Map(
    "table" -> Kind.Table,
    "caption" -> Kind.Caption,
    "tr" -> Kind.Row,
    "th" -> Kind.Header,
    "td" -> Kind.Data
  )

  /** What decides in HTML which lists there are. */
  private val ListParts = Map(
    "ul" -> Element.Bullets,
    "ol" -> Element.Numbers,
    "dl" -> Element.Definitions,
    "li" -> Element.Entry,
    "dt" -> Element.Term,
    "dd" -> Element.Description,
    "div" -> Element.Division,
    "blockquote" -> Element.Quotation,
    "center" -> Element.Center
  ) ++ (1 to MostLevels).map(level => s"h$level" -> Element.Heading)

  @tailrec private def firstIn(text: String, from: Int, until: Int): Int =
    if from < until && Blanks.isBlank(text.charAt(from)) then firstIn(text, from + 1, until)
    else from

  @tailrec private def lastIn(text: String, from: Int, until: Int): Int =
    if until > from && Blanks.isBlank(text.charAt(until - 1)) then lastIn(text, from, until - 1)
    else until

  /** `nodes` with those of a heading's line in the place of the heading. No depth takes stack. */
  def flat(nodes: Vector[Node]): Vector[Node] =
    if !nodes.exists(isHeading) then nodes
    else
      val found = Vector.newBuilder[Node]
      val left = mutable.Stack(nodes.iterator)
      while left.nonEmpty do
        if !left.top.hasNext then left.pop(): Unit
        else
          left.top.next() match
            case Node.Heading(_, _, _, children) => left.push(children.iterator): Unit
            case node                            => found += node
      found.result()

  private def isHeading(node: Node): Boolean = node match
    case _: Node.Heading => true
    case _               => false

  /** `text` with marks for what its HTML tags hold: MediaWiki has written them anew by now, with
    * codes for what would cut a table and without ends of lines.
    */
  private final case class Hidden(text: String, tags: Vector[Tag])

  private object Hidden:

    def apply(text: String): Hidden =
      if text.indexOf('<') < 0 then Hidden(text, Vector.empty)
      else
        val tags = Vector.newBuilder[Tag]
        val chars = text.toCharArray
        @tailrec def from(at: Int): Unit =
          if at >= 0 then
            tagAt(text, at) match
              case Some(tag) =>
                tags += tag
                (at + 1 until tag.end).foreach(n => chars(n) = Siblings.Marker)
                from(text.indexOf('<', tag.end))
              case None => from(text.indexOf('<', at + 1))
        from(text.indexOf('<'))
        new Hidden(String(chars), tags.result())

  private def tagAt(text: String, at: Int): Option[Tag] =
    Option
      .when(text.charAt(at) == '<')(HtmlTags.nameAt(text, at))
      .flatten
      .map(Tag(_, at, text.indexOf('>', at), text.charAt(at + 1) == '/'))
