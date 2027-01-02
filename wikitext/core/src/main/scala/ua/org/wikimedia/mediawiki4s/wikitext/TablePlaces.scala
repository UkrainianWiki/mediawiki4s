package ua.org.wikimedia.mediawiki4s.wikitext

import TablePlaces.EndTag

/** What an edit of a cell asks about the tables of `page`. It is found once for a page. */
private[wikitext] final class TablePlaces(page: Document):

  /** The tables with marks that stand in no other one. */
  private val marked = TableReader.apart(page.tables.filterNot(_.isHtml).map(_.span))
  private val markedStarts = marked.map(_.start).toArray

  /** Where the first of them begins that lacks its `|}`: MediaWiki looks for it to the end of the
    * page, also where something else ends the table in its HTML.
    */
  private val open: Option[Int] =
    marked.find(table => page.source.charAt(table.end - 1) != '}').map(_.start)

  /** Whether the lines in `span` are looked at for the marks of a table. */
  def isInMarks(span: Span): Boolean =
    open.exists(_ < span.start) || marked
      .lift(NodeRow.lastUpTo(markedStarts, span.start))
      .exists(span.end <= _.end)

  /** Where calls begin that may stand for rows or cells. */
  private lazy val callLines: Array[Int] =
    val loose = page.tables.flatMap(_.loose).map(_.start).toSet
    if loose.isEmpty then Array.empty
    else
      page.allWithoutLinks
        .collect { case call: (Node.Template | Node.Parameter) => call.span.start }
        .filter(loose)
        .toArray
        .distinct
        .sorted

  /** Whether a line begins in `span` with a call, in a table in it too. */
  def hasCallLine(span: Span): Boolean =
    firstFrom(callLines, span.start).exists(_ < span.end)

  /** Where the marks of cells stand. */
  private lazy val cellMarks: Array[Int] =
    page.tables
      .flatMap(_.rows)
      .flatMap(_.cells)
      .map(_.span.start)
      .filter(page.source.charAt(_) != '<')
      .toArray
      .sorted

  private lazy val lineEnds: Array[Int] =
    page.source.indices.filter(page.source.charAt(_) == '\n').toArray

  /** Whether the line of `place` has the mark of a cell behind it. */
  def isBeforeCell(place: Int): Boolean =
    firstFrom(cellMarks, place).exists(at => !hasLineEnd(Span(place, at)))

  /** The mark of the cell that begins at `place`, where the one before it ends: one of
    * [[TableMarks.Seconds]], however it is written.
    */
  def secondAt(place: Int): Option[String] =
    firstFrom(cellMarks, place)
      .filter(_ == place)
      .map(at => if page.source.charAt(at) == '!' then TableMarks.Headers else TableMarks.Cells)

  /** Whether a line ends in `span`. */
  def hasLineEnd(span: Span): Boolean = firstFrom(lineEnds, span.start).exists(_ < span.end)

  /** Whether `span` ends with a `</table>`. */
  def endsWithTag(span: Span): Boolean = tagEnds(span.end)

  /** All of the page are found at once: to look for the beginning of the tag back from the end of
    * each table would read the page once for each.
    */
  private lazy val tagEnds: Set[Int] = EndTag.findAllMatchIn(page.source).map(_.end).toSet

  private def firstFrom(places: Array[Int], place: Int): Option[Int] =
    places.lift(NodeRow.lastUpTo(places, place - 1) + 1)

  /** Another cell in the row of `cell`, the one before it if there is one. */
  def besides(cell: TableCell): Option[TableCell] =
    places.get(cell).flatMap(_.besides)

  /** Where `cell` stands, for people. */
  def nameOf(cell: TableCell): String = places.get(cell).fold("a cell")(_.name)

  /** The same for the innermost cell that has all of `span`. */
  def nameAt(span: Span): Option[String] = places
    .filter((cell, _) => cell.span.start <= span.start && span.end <= cell.span.end)
    .minByOption((cell, _) => cell.span.end - cell.span.start)
    .map((_, place) => place.name)

  private final case class Place(name: String, besides: Option[TableCell])

  private lazy val places: Map[TableCell, Place] =
    page.tables.iterator.zipWithIndex
      .flatMap: (table, n) =>
        val name = TablePlaces.table(n)
        table.caption.map(_ -> Place(TablePlaces.caption(name), None)) ++
          table.rows.iterator.zipWithIndex.flatMap((row, r) => inRow(row, TablePlaces.row(r), name))
      .toMap

  private def inRow(row: TableRow, place: String, table: String): Iterator[(TableCell, Place)] =
    row.cells.iterator.zipWithIndex.map: (cell, c) =>
      val other = if c == 0 then 1 else c - 1
      cell -> Place(TablePlaces.cell(place, c, table), row.cells.lift(other))

private[wikitext] object TablePlaces:

  private val EndTag = "(?i)</table[^<>]*>".r

  /** The names of parts by their numbers, which count from 0 here and from 1 in the names. */
  def table(n: Int): String = s"table ${n + 1}"
  def caption(table: String): String = s"the caption of $table"
  def row(n: Int): String = s"row ${n + 1}"
  def cell(row: String, n: Int, table: String): String = s"$row, column ${n + 1} of $table"
