package ua.org.wikimedia.mediawiki4s.wikitext

import TableRows.*

/** What an edit of a row asks about the rows of `table`, the one with the number `n` in `page`. All
  * is found once for a table, however many of its rows are edited.
  */
private[wikitext] final class TableRows(page: Document, val table: Table, n: Int):

  private val rows = table.rows
  private val source = page.source

  def size: Int = rows.size
  def name: String = TablePlaces.table(n)
  def nameOf(r: Int): String = s"${TablePlaces.row(r)} of $name"

  private lazy val laid: Vector[Vector[GridPlace]] = table.grid.rows

  /** How many columns the table has: as many as its widest row. */
  lazy val columns: Int = laid.map(_.size).maxOption.getOrElse(0)

  /** Whether a merged cell covers the rows before `r` and that one; behind the last row, whether
    * one would cover a row more.
    */
  def isJoinedAt(r: Int): Boolean =
    if r < rows.size then laid(r).exists(_.cell.span.start < rows(r).span.start) else reachesOut

  private lazy val reachesOut: Boolean = rows.zipWithIndex.exists: (row, r) =>
    row.cells.exists(cell => r + cell.rowspan > rows.size)

  /** For each column whether it has headers only, as the names of the rows do: in all rows that
    * have another cell too. In a table of headings alone there is none.
    */
  lazy val headers: Vector[Boolean] =
    val named = laid
      .filter(_.exists(!_.cell.isHeader))
      .flatMap(_.zipWithIndex)
      .groupMapReduce((_, column) => column)((place, _) => place.cell.isHeader)(_ && _)
    Vector.tabulate(columns)(named.getOrElse(_, false))

  /** What stands in no cell: a line of a cell that begins with a call is in [[Table.loose]] too. */
  private lazy val outside: Vector[Span] =
    val cells = (table.caption ++ rows.flatMap(_.cells)).map(_.span).toVector.sortBy(_.start)
    val starts = cells.map(_.start).toArray
    table.loose.filterNot: span =>
      cells.lift(NodeRow.lastUpTo(starts, span.start)).exists(span.start < _.end)

  /** Where a text of the table stands that is in no cell and is more than calls. */
  private lazy val texts: Array[Int] =
    outside.filterNot(page.tablePlaces.isOfCalls).map(_.start).toArray

  /** Whether `span` has such a text. */
  def hasText(span: Span): Boolean =
    NodeRow.lastUpTo(texts, span.end - 1) > NodeRow.lastUpTo(texts, span.start - 1)

  /** Whether a call stands in no cell: it may give rows, also behind another text. */
  lazy val hasCallBetween: Boolean = outside.exists(page.tablePlaces.hasCall)

  /** Whether the last cell of the row `r` has a line of this table that begins with a call. */
  def endsWithCallLine(r: Int): Boolean =
    val last = rows(r).cells.last.span
    val at = NodeRow.lastUpTo(calls, last.end - 1)
    at >= 0 && calls(at) >= last.start

  private lazy val calls: Array[Int] =
    table.loose.map(_.start).filter(page.tablePlaces.isCallLine).toArray

  /** Where the row `r` stands with the whole of its lines, or by itself where it shares one. */
  def linesOf(r: Int): Span =
    val (row, lines) = (rows(r).span, lined(r))
    if !lines.isAtLine then row
    else if startsLine(lines.behind) then Span(lines.from, lines.behind)
    else Span(lines.from, row.end)

  /** Where a row more may stand below the row `r`: on the next line, if that one ends there. */
  def below(r: Int): Int = lined(r).behind

  def startsLine(place: Int): Boolean = place > 0 && source.charAt(place - 1) == '\n'

  /** What is blank at the beginning of the line of the row `r`. */
  def indentOf(r: Int): String = page.text(Span(lined(r).from, rows(r).span.start))

  private lazy val lined: Vector[Lined] =
    val ends = rows.scanLeft(table.span.start)((_, row) => row.span.end)
    rows
      .zip(ends)
      .map: (row, before) =>
        val first = source.lastIndexWhere(!isIndent(_), row.span.start - 1) + 1
        val isAtLine = first >= before && startsLine(first)
        val end = source.indexWhere(char => !isIndent(char) && char != '\r', row.span.end)
        val behind = if source.startsWith("\n", end) then end + 1 else row.span.end
        Lined(if isAtLine then first else row.span.start, isAtLine, behind)

  /** How a row below the row `r` is written: as that one, or if it has one cell only, as the
    * nearest one that has more.
    */
  def layoutBelow(r: Int): Option[RowLayout] = layouts(models(r))

  private lazy val layouts: Vector[Option[RowLayout]] = rows.map(RowLayout.of(page, _))

  private lazy val models: Vector[Int] =
    val many = rows.indices.filter(rows(_).cells.size > 1).toArray
    rows.indices.toVector.map: r =>
      val last = NodeRow.lastUpTo(many, r)
      many.lift(last).orElse(many.headOption).getOrElse(r)

private[wikitext] object TableRows:

  /** Why a row of a table whose grid is not whole is neither added nor removed. */
  val Unknown: String = "the page does not tell which columns and rows its merged cells cover"

  /** A row whose lines begin at `from`, if it `isAtLine` and not behind something else, and what
    * stands `behind` them, or behind the row itself where more follows in its last line.
    */
  private final case class Lined(from: Int, isAtLine: Boolean, behind: Int)

  private def isIndent(char: Char): Boolean = char == ' ' || char == '\t'
