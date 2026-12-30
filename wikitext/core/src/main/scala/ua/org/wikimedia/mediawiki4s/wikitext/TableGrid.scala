package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.immutable.VectorBuilder

/** The `rows` of a table laid out as a browser does it: a place for each column, up to the first
  * one that has no cell. Where two cells would cover one place, the lower one is given there.
  *
  * It `isWhole` when each cell is in all its places. When not, `lack` tells why.
  */
final class TableGrid private[wikitext] (
    val rows: Vector[Vector[GridPlace]],
    val lack: Option[TableGrid.Lack]
):

  def isWhole: Boolean = lack.isEmpty

/** A place in a [[TableGrid]] and its `cell`, which `isCovered` in all its places but the first. */
final class GridPlace private[wikitext] (val cell: TableCell, val isCovered: Boolean)

object TableGrid:

  /** Why a grid is not whole. With `Unknown` and `TooLarge` nothing is laid out: each cell stands
    * only in its own row, and its place there does not tell its column.
    */
  enum Lack:

    /** A cell from above goes on behind a column that a row lacks, and is not in that row. */
    case Gap

    /** The source does not tell the columns: rows or cells of the table are written in HTML, `<tr>`
      * or `<td>`, or an HTML table begins or ends in it (the tags are in [[Table.loose]]), or a
      * call stands among a cell's attributes, where it may say how much the cell covers.
      */
    case Unknown

    /** The merged cells would fill more than 100,000 places. */
    case TooLarge

  /** The places that the merged cells of one table may fill: more than any real one has. */
  private val MostCovered = 100_000L

  /** `isKnown` is whether these are all rows and cells that the page writes. */
  private[wikitext] def of(rows: Vector[TableRow], isKnown: Boolean): TableGrid =
    val cells = rows.map(_.cells)
    val laid =
      if !isKnown || cells.exists(_.exists(!_.covered.isKnown)) then Left(Lack.Unknown)
      else
        val none: Either[Lack, Laid] = Right(Laid(Vector.empty, Map.empty, 0, hasGap = false))
        cells.foldLeft(none)((laid, row) => laid.flatMap(_.next(row)))
    laid match
      case Right(all) => TableGrid(all.rows, Option.when(all.hasGap)(Lack.Gap))
      case Left(lack) => TableGrid(cells.map(_.map(GridPlace(_, isCovered = false))), Some(lack))

  /** A cell that goes on for so many `rows` more. */
  private final case class Held(cell: TableCell, rows: Int)

  /** The rows laid out so far, and by their columns the cells that go on in the next one. Of
    * several in a column the lowest is first, and each goes on for longer than those before it. It
    * `hasGap` when one of them lay behind the end of a row.
    */
  private final case class Laid(
      rows: Vector[Vector[GridPlace]],
      held: Map[Int, List[Held]],
      covered: Long,
      hasGap: Boolean
  ):

    /** With a row more. */
    def next(row: Vector[TableCell]): Either[Lack, Laid] =
      val filled = covered + held.size + row.map(_.colspan - 1L).sum
      if filled > MostCovered then Left(Lack.TooLarge)
      else
        val places = VectorBuilder[GridPlace]()
        val own = Map.newBuilder[Int, Held]

        /** The first column from `at` on that no cell from above has; those before it are filled.
          */
        @tailrec def free(at: Int): Int = held.get(at) match
          case Some(Held(cell, _) :: _) =>
            places += GridPlace(cell, isCovered = true)
            free(at + 1)
          case _ => at

        val end = row.foldLeft(0): (at, cell) =>
          val start = free(at)
          (start until start + cell.colspan).foreach: column =>
            places += GridPlace(cell, isCovered = column > start)
            if cell.rowspan > 1 then own += column -> Held(cell, cell.rowspan - 1)
          start + cell.colspan
        val width = free(end)
        val isGap = held.keysIterator.exists(_ >= width)
        Right(Laid(rows :+ places.result(), under(own.result()), filled, hasGap || isGap))

    /** What goes on below a row whose `own` cells go on. */
    private def under(own: Map[Int, Held]): Map[Int, List[Held]] =
      val left = held.collect:
        case (at, cells) if cells.exists(_.rows > 1) =>
          at -> cells.filter(_.rows > 1).map(one => one.copy(rows = one.rows - 1))
      own.foldLeft(left):
        case (all, (at, one)) =>
          all.updated(at, one :: all.getOrElse(at, Nil).filter(_.rows > one.rows))
