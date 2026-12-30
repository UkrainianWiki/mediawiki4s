package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec
import scala.collection.immutable.VectorBuilder

/** The `rows` of a table laid out as a browser does it: a place for each column, up to the first
  * one that has no cell. Where one cell would cover another, the lower one is given, as wide as it
  * is.
  *
  * When it is not `isWhole`, each cell stands only in its own row, and its place there does not
  * tell its column. So it is for a table whose merged cells would fill more than 100,000 places,
  * and for one where a call says how much a cell covers.
  */
final case class TableGrid(rows: Vector[Vector[GridPlace]], isWhole: Boolean)

/** A place in a [[TableGrid]] and its `cell`, which `isCovered` in all its places but the first. */
final case class GridPlace(cell: TableCell, isCovered: Boolean)

private[wikitext] object TableGrid:

  /** The places that the merged cells of one table may fill: more than any real one has. */
  private val MostCovered = 100_000L

  def of(rows: Vector[TableRow]): TableGrid =
    val cells = rows.map(_.cells)
    val laid =
      if cells.exists(_.exists(!_.covered.isKnown)) then None
      else
        cells
          .foldLeft(Option(Laid(Vector.empty, Map.empty, 0)))((laid, row) =>
            laid.flatMap(_.next(row))
          )
          .map(_.rows)
    TableGrid(
      laid.getOrElse(cells.map(_.map(GridPlace(_, isCovered = false)))),
      isWhole = laid.isDefined
    )

  /** A cell that goes on for so many `rows` more. */
  private final case class Held(cell: TableCell, rows: Int)

  /** The rows laid out so far, and by their columns the cells that go on in the next one. */
  private final case class Laid(
      rows: Vector[Vector[GridPlace]],
      held: Map[Int, Held],
      covered: Long
  ):

    /** With a row more, `None` when the merged cells fill too many places. */
    def next(row: Vector[TableCell]): Option[Laid] =
      val filled = covered + held.size + row.map(_.colspan - 1L).sum
      Option.when(filled <= MostCovered):
        val places = VectorBuilder[GridPlace]()
        val own = Map.newBuilder[Int, Held]

        /** The first column from `at` on that no cell from above has; those before it are filled.
          */
        @tailrec def free(at: Int): Int = held.get(at) match
          case Some(Held(cell, _)) =>
            places += GridPlace(cell, isCovered = true)
            free(at + 1)
          case None => at

        val end = row.foldLeft(0): (at, cell) =>
          val start = free(at)
          (start until start + cell.colspan).foreach: column =>
            places += GridPlace(cell, isCovered = column > start)
            if cell.rowspan > 1 then own += column -> Held(cell, cell.rowspan - 1)
          start + cell.colspan
        free(end): Unit

        val left = held.collect {
          case (at, Held(cell, more)) if more > 1 => at -> Held(cell, more - 1)
        }
        Laid(rows :+ places.result(), longest(left, own.result()), filled)

    /** Of two cells in one column the one that goes on for longer holds it. */
    private def longest(above: Map[Int, Held], own: Map[Int, Held]): Map[Int, Held] =
      own.foldLeft(above):
        case (all, (at, held)) =>
          if all.get(at).exists(_.rows > held.rows) then all else all.updated(at, held)
