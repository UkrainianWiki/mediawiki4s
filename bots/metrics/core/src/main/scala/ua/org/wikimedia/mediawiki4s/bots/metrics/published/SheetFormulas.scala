package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import scala.collection.mutable

/** The formulas of a sheet's totals, each read once, while they take no more cells than a sheet by
  * programmes could need.
  */
private[published] final class SheetFormulas(sheet: SheetView):

  private val read = mutable.HashMap.empty[CellRef, Option[SumFormula]]

  // The state of one reading.
  private var left = SheetFormulas.MostCells // scalafix:ok DisableSyntax.var

  /** Whether some formula may not have been read any more. */
  def isSpent: Boolean = left <= 0

  /** What the formula of a cell takes, `None` too once [[isSpent]]. */
  def of(at: CellRef): Option[SumFormula] =
    read.getOrElseUpdate(
      at, {
        val sum = sheet.cell(at).flatMap(_.formula).filterNot(_ => isSpent).flatMap(SumFormula.read)
        left -= sum.fold(0)(of => of.plus.size + of.minus.size)
        sum
      }
    )

private[published] object SheetFormulas:

  private val MostCells = 1_000_000
