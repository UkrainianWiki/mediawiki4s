package ua.org.wikimedia.mediawiki4s.tables

import java.io.Writer
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** An HTML table, an element a line: `<table>`, an optional `<caption>`, a `<thead>` with
  * `<th scope="col">`, a `<tbody>` with a `<tr>` per row. `&`, `<`, `>`, `"` and `'` are escaped in
  * every text and attribute; a markup column writes its plain form. A link is an `<a>` under the
  * wiki's page address when the options give one, else its text.
  */
final case class HtmlTable(options: HtmlTable.Options) extends TableFormat:

  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R] =
    val lines = HtmlTable.Lines(out)
    lines(s"""<table class="${HtmlTable.escaped(options.cssClass)}">""")
    options.caption.foreach(caption => lines(s"<caption>${HtmlTable.escaped(caption)}</caption>"))
    lines("<thead>")
    lines(
      columns.headers
        .map(header => s"""<th scope="col">${HtmlTable.escaped(header)}</th>""")
        .mkString("<tr>", "", "</tr>")
    )
    lines("</thead>")
    lines("<tbody>")
    new RowSink[R]:
      def emit(row: R): Unit =
        lines(
          columns.columns
            .map(column => s"<td>${cell(column.cell(row))}</td>")
            .mkString("<tr>", "", "</tr>")
        )
        onRow()
      def finish(): Unit =
        lines("</tbody>")
        lines("</table>")
        out.flush()

  private def cell(cell: Cell): String = cell match
    case Cell.PageLink(_, title, label) =>
      val text = HtmlTable.escaped(Plain.text(cell))
      options.pageBase.fold(text)(base =>
        s"""<a href="${HtmlTable.escaped(base + HtmlTable.address(title.value))}">$text</a>"""
      )
    case other => HtmlTable.escaped(Plain.text(other))

object HtmlTable:

  /** How an HTML table is written.
    *
    * @param cssClass
    *   the table's `class`
    * @param caption
    *   its caption
    * @param pageBase
    *   the address a page's title is put after to link it (`https://{host}/wiki/`)
    */
  final case class Options(cssClass: String, caption: Option[String], pageBase: Option[String])

  object Options:

    /** A sortable `wikitable`, without a caption, links as text. */
    val Default: Options = Options("wikitable sortable", None, None)

  private final class Lines(out: Writer):
    def apply(text: String): Unit = out.write(text + "\n")

  private val Escapes =
    Map('&' -> "&amp;", '<' -> "&lt;", '>' -> "&gt;", '"' -> "&quot;", '\'' -> "&#39;")

  private def escaped(text: String): String =
    text.flatMap(c => Escapes.getOrElse(c, c.toString))

  /** A title as a page address writes it: spaces as `_`, the rest encoded, `/` and `:` kept. */
  private def address(title: String): String =
    URLEncoder
      .encode(title.replace(' ', '_'), StandardCharsets.UTF_8)
      .replace("%2F", "/")
      .replace("%3A", ":")
