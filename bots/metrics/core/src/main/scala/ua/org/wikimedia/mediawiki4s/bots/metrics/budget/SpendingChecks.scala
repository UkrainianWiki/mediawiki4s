package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.math.BigDecimal.RoundingMode

/** What does not go together of the money of one fund and year, by its id, and what was spent of
  * it.
  */
private[budget] final class SpendingChecks(fund: String, year: Option[Int], outlay: Outlay):

  import SpendingChecks.*

  /** Those of the `lines` that stand under none and of all under them, and of the fund's `total`,
    * whose line is the workbook's `own` one.
    */
  def of(lines: Vector[LineView], own: Option[Line], total: LineFigures): Vector[BudgetFinding] =
    val differing =
      if outlay.notCompared.isDefined then Vector.empty
      else
        BudgetView
          .withUnder(lines)
          .flatMap(view => differs(Some(view.line.key), view.line.reported, view.figures)) ++
          differs(None, own.flatMap(_.reported), total)
    differing ++ over(None, total, lines).findings

  /** A line's own sum reported against what was spent of it. */
  private def differs(
      line: Option[LineKey],
      reported: Option[BigDecimal],
      figures: LineFigures
  ): Option[BudgetFinding] =
    for
      sum <- reported
      spent <- figures.spent
      if (sum - spent).abs >= BudgetRows.Tolerance
    yield finding(BudgetCheck.SpentDiffers, line, Fills.Reported, sum, inCents(spent), false)

  /** What is told of a line and of those `under` it, which are over by the sum of `told`. */
  private final case class Over(told: BigDecimal, findings: Vector[BudgetFinding])

  private def over(line: Option[LineKey], figures: LineFigures, under: Vector[LineView]): Over =
    val parts = under.map(view => over(Some(view.line.key), view.figures, view.under))
    val told = parts.map(_.told).sum
    val more = excess(figures)
    val own = Option.when(more > told)(
      finding(
        BudgetCheck.OverBudget,
        line,
        Fills.Granted,
        inCents(figures.granted.getOrElse(Zero) + figures.moved.getOrElse(Zero)),
        inCents(figures.spent.getOrElse(Zero)),
        outlay.isAtLeast || figures.spent.isEmpty
      )
    )
    Over(more.max(told), parts.flatMap(_.findings) ++ own)

  private def finding(
      check: BudgetCheck,
      line: Option[LineKey],
      column: Fills,
      sum: BigDecimal,
      other: BigDecimal,
      isAtLeast: Boolean
  ): BudgetFinding = BudgetFinding(check, fund, year, line, column, sum, other, isAtLeast)

private[budget] object SpendingChecks:

  private val Zero = BigDecimal(0)
  private val Cents = 2

  /** A sum made by a rate has more digits than anybody pays, and than an explanation keeps. */
  private def inCents(sum: BigDecimal): BigDecimal = sum.setScale(Cents, RoundingMode.HALF_UP)

  /** By how much more was spent than there was, and 0 where it is not known. Where nothing is known
    * of what was spent, a line is over only when more was moved from it than it had.
    */
  def excess(figures: LineFigures): BigDecimal =
    val withoutSpent =
      for
        moved <- figures.moved
        granted <- figures.granted
        if figures.spent.isEmpty
      yield granted + moved
    inCents(-figures.left.orElse(withoutSpent).getOrElse(Zero)).max(Zero)
