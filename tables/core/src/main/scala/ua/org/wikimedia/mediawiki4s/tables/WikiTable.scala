package ua.org.wikimedia.mediawiki4s.tables

import java.io.Writer

import ua.org.wikimedia.mediawiki4s.title.Namespace

/** A wikitext table: `{| class="…"`, an optional caption, a header row, a `|-` and a line per row,
  * `|}`.
  *
  * A plain column's text cannot change the table: a line break is written as a space, `|` as
  * `&#124;` (not `{{!}}`, which the preprocessor turns back into a `|` before the table is parsed),
  * and a text that holds markup anywhere ([[WikiTable.Markup]]) is wrapped in `<nowiki>`, every `<`
  * inside it as `&lt;` so nothing closes it early; a header's `!` is written as `&#33;`. A markup
  * column's wikitext is written exactly as given. A link to a category or a file gets a leading
  * `:`, so the page is linked, not put in the category or shown as an image (a title of another
  * namespace never needs one: no page there has a title the wiki reads as a category, a file or
  * another wiki); a title no page can have (holding one of `[]{}|<>` or a control character) is
  * written as a plain text, not as a link.
  */
final case class WikiTable(options: WikiTable.Options) extends TableFormat:

  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R] =
    out.write(s"""{| class="${options.cssClass}"""" + WikiTable.LineEnd)
    options.caption.foreach(caption => WikiTable.line(out, "|+ " + WikiTable.plain(caption)))
    WikiTable.line(out, columns.headers.map(WikiTable.header).mkString("! ", " !! ", ""))
    new RowSink[R]:
      def emit(row: R): Unit =
        out.write("|-" + WikiTable.LineEnd)
        WikiTable.line(out, columns.columns.map(cell(_, row)).mkString("| ", " || ", ""))
        onRow()
      def finish(): Unit =
        out.write("|}" + WikiTable.LineEnd)
        out.flush()

  private def cell[R](column: Column[R], row: R): String =
    column.markup.fold(
      WikiTable.cell(column.cell(row), options.formatnum.contains(column.header))
    )(_(row))

object WikiTable:

  /** How a wikitext table is written.
    *
    * @param cssClass
    *   the table's `class`
    * @param caption
    *   its caption (`|+`), a plain text
    * @param formatnum
    *   the headers of the columns whose numbers are written as `{{formatnum:n}}`
    */
  final case class Options(cssClass: String, caption: Option[String], formatnum: Set[String])

  object Options:

    /** A sortable `wikitable`, without a caption or `formatnum`. */
    val Default: Options = Options("wikitable sortable", None, Set.empty)

  /** What makes a plain text be wrapped in `<nowiki>`, found anywhere in it: links, external links
    * and bare addresses included.
    */
  val Markup: Vector[String] =
    Vector("[", "]", "{{", "}}", "''", "<", "&", "~~~", "__", "://")

  private val LineEnd = "\n"

  private def line(out: Writer, text: String): Unit = out.write(text.stripTrailing + LineEnd)

  private def cell(cell: Cell, formatnum: Boolean): String = cell match
    case Cell.Whole(_) | Cell.Decimal(_) if formatnum => s"{{formatnum:${Plain.text(cell)}}}"
    case Cell.PageLink(_, title, _) if !linkable(title.value) => plain(title.value)
    case Cell.PageLink(namespace, title, label)               =>
      val target = if Colon(namespace) then ":" + title.value else title.value
      label.fold(s"[[$target]]")(text => s"[[$target|${plain(Plain.text(text))}]]")
    case other => plain(Plain.text(other))

  /** The characters no page title can hold (`$wgLegalTitleChars` leaves them out), so a link with
    * one would not be a link and could change the table; `#` is left in, as a link's section.
    */
  private val NotInTitles = "[]{}|<>".toSet

  /** The namespaces whose links take a leading `:`. */
  private val Colon = Set(Namespace.Category, Namespace.File)

  private def linkable(title: String): Boolean =
    title.nonEmpty && !title.exists(c => NotInTitles(c) || c.isControl)

  /** A plain text written so that it cannot change the table, nor the wikitext around it. */
  private[mediawiki4s] def plain(text: String): String =
    val single = Plain.oneLine(text)
    val wrapped = Markup.exists(single.contains)
    val escaped = single.replace("|", "&#124;")
    if wrapped then "<nowiki>" + escaped.replace("<", "&lt;") + "</nowiki>" else escaped

  private def header(text: String): String = plain(text).replace("!", "&#33;")
