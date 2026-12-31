package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

/** The place of a cell in its sheet, both counted from 0. */
final case class CellRef(column: Int, row: Int):

  /** As spreadsheets write it, `B19`. */
  def text: String = CellRef.letters(column, "") + (row.toLong + 1).toString

object CellRef:

  /** What a sheet of an `.xlsx` file can have. */
  private[published] val Columns = 16384
  private[published] val Rows = 1048576

  private val Letters = 26

  private val Typed = """\$?([A-Za-z]{1,3})\$?([0-9]{1,7})""".r

  /** The cell that `text` names, in any case and with or without `$`. */
  private[metrics] def read(text: String): Option[CellRef] = text match
    case Typed(column, row) =>
      Some(CellRef(columnOf(column), row.toInt - 1)).filter(_.isInSheet)
    case _ => None

  extension (ref: CellRef)
    private[published] def isInSheet: Boolean =
      ref.column >= 0 && ref.column < Columns && ref.row >= 0 && ref.row < Rows

  private def columnOf(letters: String): Int =
    // A letter alone is the same in every locale, unlike a text.
    letters.foldLeft(0)((before, letter) => before * Letters + (letter.toUpper - 'A') + 1) - 1

  private def letters(column: Int, after: String): String =
    val all = ('A' + column % Letters).toChar.toString + after
    if column < Letters then all else letters(column / Letters - 1, all)

/** The cells between two corners, both included. */
private[metrics] final case class CellRange private (first: CellRef, last: CellRef):

  def size: Long = (last.column - first.column + 1).toLong * (last.row - first.row + 1)

  /** Whether it goes over several columns. */
  def isWide: Boolean = last.column > first.column

  /** Whether it goes over several rows. */
  def isTall: Boolean = last.row > first.row

  def contains(ref: CellRef): Boolean =
    ref.column >= first.column && ref.column <= last.column &&
      ref.row >= first.row && ref.row <= last.row

  /** All its cells, row by row: look at its [[size]] first. */
  def cells: Vector[CellRef] =
    for
      row <- (first.row to last.row).toVector
      column <- first.column to last.column
    yield CellRef(column, row)

private[metrics] object CellRange:

  /** Between any two opposite corners. */
  def of(one: CellRef, other: CellRef): CellRange = CellRange(
    CellRef(one.column.min(other.column), one.row.min(other.row)),
    CellRef(one.column.max(other.column), one.row.max(other.row))
  )

  /** `B19:F19`, or one cell. */
  def read(text: String): Option[CellRange] = text.split(":", -1).toVector.map(CellRef.read) match
    case Vector(Some(one))              => Some(of(one, one))
    case Vector(Some(one), Some(other)) => Some(of(one, other))
    case _                              => None
