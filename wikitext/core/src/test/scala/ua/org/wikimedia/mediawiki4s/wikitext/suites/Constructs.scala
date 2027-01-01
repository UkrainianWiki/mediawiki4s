package ua.org.wikimedia.mediawiki4s.wikitext.suites

import ua.org.wikimedia.mediawiki4s.wikitext.*

import Constructs.*
import Differences.Piece

/** What the parser reads of a text, as pieces of the wikitext, each kind in the order of the text.
  * The tokens of a suite are told in the same form, so that the two compare.
  */
final case class Constructs(
    templates: Vector[Call],
    parameters: Vector[Parameter],
    comments: Vector[String],
    headings: Vector[Heading],
    links: Vector[Link],
    tags: Vector[Tag],
    tables: Vector[TablePart],
    webLinks: Vector[Link],
    elements: Vector[HtmlElement],
    emphasis: Vector[Emphasised] = Vector.empty
):

  /** The same as pieces, to be compared one by one. */
  def pieces: Pieces = Map(
    "templates" -> templates.flatMap(call =>
      Piece("name", call.name) +: call.values.flatMap(value =>
        value.name.map(Piece("argument", _)).toVector :+ Piece("value", value.text)
      )
    ),
    "parameters" -> parameters.flatMap(it =>
      Piece("name", it.name) +: it.default.map(Piece("default", _)).toVector
    ),
    "comments" -> comments.map(Piece("comment", _)),
    "headings" -> headings.flatMap(it =>
      Vector(Piece("level", it.level.toString), Piece("heading", it.text))
    ),
    "links" -> links.flatMap(it =>
      Piece("target", it.target) +: it.text.map(Piece("label", _)).toVector
    ),
    "tags" -> tags.flatMap(it =>
      Piece("tag", it.name) +: it.content.map(Piece("content", _)).toVector
    ),
    "tables" -> tables.flatMap(it =>
      Piece(it.name, it.attributes) +: it.text.map(Piece("text", _)).toVector
    ),
    "addresses" -> webLinks.flatMap(it =>
      Piece("address", it.target) +: it.text.map(Piece("label", _)).toVector
    ),
    "elements" -> elements.flatMap(_.pieces),
    "emphasis" -> emphasis.map(_.piece)
  )

object Constructs:

  final case class Call(name: String, values: Vector[Value])

  /** An argument of a call, its `name` `None` without a `=`. */
  final case class Value(name: Option[String], text: String)

  final case class Parameter(name: String, default: Option[String])

  final case class Heading(level: Int, text: String)

  final case class Link(target: String, text: Option[String])

  /** An extension's tag; `content` is `None` for `<ref />`. */
  final case class Tag(name: String, content: Option[String])

  /** A table, a row or a cell by the `name` of its element in HTML, and the `text` of a cell; both
    * without the blanks at their ends.
    */
  final case class TablePart(name: String, attributes: String, text: Option[String])

  /** A tag of HTML that begins something, and its attributes in their order. The value of one is
    * `None` where a suite does not tell it as MediaWiki reads it.
    */
  final case class HtmlElement(name: String, attributes: Vector[(String, Option[String])]):
    def pieces: Vector[Piece] =
      Piece("element", name) +: attributes
        .sortBy((name, _) => name)
        .flatMap((name, value) => Vector(Piece("attribute", name), Piece("said", value)))

  object HtmlElement:
    def of(tag: HtmlTag): HtmlElement =
      HtmlElement(tag.name, tag.attributes.toVector.map((name, value) => name -> Some(value)))

  /** A bold or an italic text, whose own marks are left out. One that is both is two, the italic
    * one first.
    */
  final case class Emphasised(isBold: Boolean, text: Option[String]):
    def piece: Piece = Piece(
      if isBold then "bold" else "italic",
      text.map(_.replaceAll("<!--.*?-->|''+", ""))
    )

  object Emphasised:
    def of(page: Document, one: Emphasis): Vector[Emphasised] =
      val text = Some(page.text(one.content))
      Option.when(one.isItalic)(Emphasised(isBold = false, text)).toVector ++
        Option.when(one.isBold)(Emphasised(isBold = true, text))

  /** What the parser reads. A call that no page can be the target of is left out, since the wiki
    * shows it as text: [[TemplateCall.isCallable]] tells which.
    */
  def of(page: Document): Constructs =
    val nodes = page.all.toVector
    Constructs(
      templates = page.templates.filter(_.isCallable).map(call => callIn(page, call.node)),
      parameters = nodes.collect { case node: Node.Parameter => parameterIn(page, node) },
      comments = nodes.collect { case Node.Comment(span) => commentIn(page.text(span)) },
      headings = nodes.collect { case node: Node.Heading => headingIn(page, node) },
      links = page.links.map(link =>
        Link(page.text(link.target.span), over(page, link.parts.map(_.span)))
      ),
      tags = nodes.collect:
        case Node.Extension(_, tag, content, _) => Tag(tag, content.map(page.text)),
      tables = tablesIn(page),
      webLinks =
        page.webLinks.map(link => Link(page.text(link.address), link.label.map(page.text))),
      elements = page.tags.filterNot(_.isEnd).map(HtmlElement.of),
      emphasis = page.emphasis.flatMap(Emphasised.of(page, _))
    )

  /** The parts of all tables in the order of the text. A row that no `|-` begins is not one of its
    * own here.
    */
  private def tablesIn(page: Document): Vector[TablePart] =
    def part(name: String, attributes: Span, text: Option[Span]) =
      TablePart(name, page.text(attributes).trim, text.map(page.text(_).trim))
    val parts = page.tables.flatMap: table =>
      val rows = table.rows.filter(row => page.text(row.span).startsWith("|-"))
      val cells = table.rows.flatMap(_.cells)
      (table.span.start -> part("table", table.attributes, None)) +:
        (rows.map(row => row.span.start -> part("tr", row.attributes, None)) ++
          cells.map: cell =>
            val name = if cell.isHeader then "th" else "td"
            cell.span.start -> part(name, cell.attributes, Some(cell.content)))
    parts.sortBy((start, _) => start).map((_, part) => part)

  private def callIn(page: Document, node: Node.Template): Call =
    val values = node.arguments.map(argument =>
      Value(argument.name.map(name => page.text(name.span)), page.text(argument.value.span))
    )
    Call(page.text(node.name.span), values)

  private def parameterIn(page: Document, node: Node.Parameter): Parameter =
    val defaults = node.defaults.flatMap(it => it.name.toVector :+ it.value).map(_.span)
    Parameter(page.text(node.name.span), over(page, defaults))

  /** The source from the first of `spans` to the last. */
  private def over(page: Document, spans: Vector[Span]): Option[String] =
    for
      first <- spans.headOption
      last <- spans.lastOption
    yield page.text(Span(first.start, last.end))

  /** What stands between the marks; the parser's node may also hold the blanks of its line. */
  private def commentIn(text: String): String =
    val content = text.substring(text.indexOf(CommentStart) + CommentStart.length)
    val end = content.lastIndexOf(CommentEnd)
    if end < 0 then content else content.substring(0, end)

  /** What stands between the `=`; blanks and comments may follow the last ones. */
  private def headingIn(page: Document, node: Node.Heading): Heading =
    val end = node.children
      .filter:
        case Node.Comment(_) => false
        case child           => !page.text(child.span).isBlank
      .lastOption
      .fold(node.span.end)(_.span.end)
    val line = page.text(Span(node.span.start, end)).stripTrailing
    Heading(node.level, line.substring(node.level, line.length - node.level))

  private val CommentStart = "<!--"
  private val CommentEnd = "-->"
