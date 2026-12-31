package ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{
  CellRange,
  CellRef,
  Sheet,
  SheetCell
}

/** A sheet with its texts cut to what may be a name or a figure, so that no text of a file is
  * costly to look at, and with its merged cells by their rows.
  */
private[metrics] final class SheetView private (
    sheet: Sheet,
    merged: Map[Int, Vector[CellRange]]
):

  val name: String = PublishedText.tab(sheet.name)

  /** A cell as a person is told of it, `2025 Results!B19`. */
  def place(at: CellRef): String = s"$name!${at.text}"

  /** The columns with cells of each row that has any, from the top. */
  val rows: Vector[(Int, Vector[Int])] =
    sheet.cells.keys.toVector
      .groupMap(_.row)(_.column)
      .toVector
      .sortBy((row, _) => row)
      .map((row, columns) => row -> columns.sorted)

  def cell(at: CellRef): Option[SheetCell] = sheet.cells.get(at)

  def text(at: CellRef): String = cell(at).fold("")(of => PublishedText.short(of.value))

  /** Whether a formula has no value, as programs that do not calculate leave it. */
  def lacksValue(at: CellRef): Boolean =
    cell(at).exists(of => of.value.isBlank && of.formula.isDefined)

  /** Whether the cell has neither a figure nor any other text, nor should have one. */
  def isBlank(at: CellRef): Boolean = !lacksValue(at) && PublishedText.isBlank(text(at))

  /** The merged cells that this one is among. */
  def merge(at: CellRef): Option[CellRange] =
    merged.get(at.row).flatMap(_.find(_.contains(at)))

private[metrics] object SheetView:

  /** A tab by programmes has some thousands of cells; one with more than this is something else. */
  private val MostCells = 50_000

  /** Of merged ranges, each counted in every row that it goes through. */
  private val MostMerged = 1_000_000L

  /** `None` for a sheet that is too big to be one by programmes. */
  def of(sheet: Sheet): Option[SheetView] =
    Option
      .when(sheet.cells.sizeIs <= MostCells)(sheet.cells.keys.map(_.row).toVector.distinct.sorted)
      .flatMap { rows =>
        val through = sheet.merged
          .filter(_.size > 1)
          .map(range => range -> (from(rows, range.first.row), from(rows, range.last.row + 1)))
        val size = through.map { case (_, (first, end)) => (end - first).toLong }.sum
        Option.when(size <= MostMerged)(
          SheetView(
            sheet,
            through
              .flatMap { case (range, (first, end)) => rows.slice(first, end).map(_ -> range) }
              .groupMap((row, _) => row)((_, range) => range)
          )
        )
      }

  /** Where the first of `rows` at or after `row` stands. */
  private def from(rows: Vector[Int], row: Int): Int = rows.search(row).insertionPoint
