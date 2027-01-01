package ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund

import scala.collection.immutable.TreeMap

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{PublishedText, Reason}
import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.*

/** A cell of a page's table. `text` is what it says, without its attributes and bold marks and with
  * a `#switch` replaced by what it gives; `source` is all that the page has for it. A cell that
  * covers several rows or columns `isMerged`, and stands in each of them, `isRepeated` in all but
  * the first.
  */
private[metrics] final case class PageCell(
    text: String,
    source: String,
    isHeader: Boolean,
    isMerged: Boolean,
    isRepeated: Boolean
):

  /** The text as a name, a long one cut with `…`, that as the name of a column, and whether it says
    * nothing. Each is read once, for all the rows in which a merged cell [[repeated]] stands.
    */
  private[published] lazy val name: String = PublishedText.shortLine(text)
  private[published] lazy val key: String = PublishedText.name(name)
  private[published] lazy val heading: String = PublishedText.heading(name)
  private[published] lazy val isBlank: Boolean = PublishedText.isBlank(PublishedText.short(text))

  /** The cell as it stands in all rows but its first, the same one in each. */
  private[published] lazy val repeated: PageCell =
    if isRepeated then this else copy(isRepeated = true)

/** The cells of a row, one for each column, up to the first column that has none. */
private[metrics] final case class PageTableRow(cells: Vector[PageCell])

/** A table, with the heading of the section in which it stands. It is `notLaidOut` when its merged
  * cells would make it huge, or when the page does not tell the columns of its cells: each cell is
  * then only in its own row, and its place is not its column. `hasLooseText` tells of text in no
  * cell, as that of a template that makes rows.
  */
private[metrics] final case class PageTable(
    section: Option[String],
    caption: Option[String],
    rows: Vector[PageTableRow],
    notLaidOut: Option[Reason],
    hasLooseText: Boolean
):

  private[published] def isLaidOut: Boolean = notLaidOut.isEmpty

/** The tables of a page as [[Wikitext]] reads them, in the bot's words. */
private[metrics] object PageTables:

  private val Quotes = "'{2,}".r
  private val TableStart = "{|"

  /** Where a row only lacks a cell, the row itself is told. */
  private val NotLaidOut: PartialFunction[TableGrid.Lack, Reason] =
    case TableGrid.Lack.TooLarge => Reason.WideTable
    case TableGrid.Lack.Unknown  => Reason.UnknownCells

  /** Only the names of namespaces depend on it, and a table has none. */
  private val Syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty, Vector.empty))

  /** All tables, in the order in which they begin. The table in a cell is one of its own, and the
    * cell keeps the mark of its beginning.
    */
  def read(text: String): Vector[PageTable] =
    val page = Wikitext.parse(text, Syntax)
    val source = Shown(page)
    page.tables.map(tableOf(source, _))

  private def tableOf(page: Shown, table: Table): PageTable =
    val cells = table.rows.flatMap(_.cells).map(cell => cell -> cellOf(page, cell)).toMap
    val own =
      (table.caption.toVector ++ table.rows.flatMap(_.cells))
        .map(cell => cell.span.start -> cell.span)
        .to(TreeMap)
    PageTable(
      table.section.map(heading => plain(withoutMarks(page.lines(heading.span, Vector.empty)))),
      table.caption.map(it => plain(page.lines(it.content, it.tables))),
      table.grid.rows.map(row =>
        PageTableRow(row.map(place =>
          val cell = cells(place.cell)
          if place.isCovered then cell.repeated else cell
        ))
      ),
      notLaidOut = table.grid.lack.collect(NotLaidOut),
      hasLooseText =
        table.loose.exists(it => !own.maxBefore(it.start + 1).exists((_, cell) => isIn(it, cell)))
    )

  private def cellOf(page: Shown, cell: TableCell): PageCell =
    // What stands around its content in HTML are its tags.
    val source =
      if page.isHtml(cell) then cell.content
      else Span(cell.attributes.start.min(cell.content.start), cell.span.end)
    PageCell(
      plain(page.lines(cell.content, cell.tables)),
      page.lines(source, cell.tables),
      cell.isHeader,
      isMerged = cell.rowspan > 1 || cell.colspan > 1,
      isRepeated = false
    )

  /** A heading without the `=` around it. */
  private def withoutMarks(heading: String): String =
    val text = heading.dropWhile(_ == '=')
    text.take(text.lastIndexWhere(_ != '=') + 1)

  private def isIn(part: Span, whole: Span): Boolean =
    part.start >= whole.start && part.end <= whole.end

  /** What a text says without its marks. */
  private def plain(text: String): String =
    Quotes.replaceAllIn(WikiTemplates.resolved(text), "").trim

  /** A page without its comments. */
  private final class Shown(page: Document):

    /** By their beginnings, so that no cell looks through all of them. */
    private val comments =
      page.all.collect { case Node.Comment(span) => span.start -> span }.to(TreeMap)

    def isHtml(cell: TableCell): Boolean = page.text(cell.span).startsWith("<")

    /** The lines of `span` that have a text, without the blanks around each and with a mark for
      * each of `tables`. The lines in a template stay as they are.
      */
    def lines(span: Span, tables: Vector[Table]): String =
      val inTables = tables.map(_.span).sortBy(_.start)
      val besides = (span.start +: inTables.map(_.end)).zip(inTables.map(_.start) :+ span.end)
      val cut = inTables.map(_ -> s"\n$TableStart\n") ++
        besides.flatMap(comments.range(_, _).values).map(_ -> "")
      val parts = cut.sortBy((it, _) => it.start)
      val starts = span.start +: parts.map((it, _) => it.end)
      val ends = parts.map((it, _) => it.start) :+ span.end
      val kept = starts.zip(ends).map((from, until) => page.text(Span(from, until)))
      WikiTemplates.trimmedLines(
        kept.zipAll(parts.map((_, mark) => mark), "", "").map(_ + _).mkString
      )
