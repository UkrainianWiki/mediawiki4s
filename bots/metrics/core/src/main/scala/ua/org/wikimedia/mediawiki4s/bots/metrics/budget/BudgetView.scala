package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.{LocalDate, YearMonth}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form.BudgetRows
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{
  CategorySum,
  OfLine,
  Outlay,
  Spending,
  SpendingChecks
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings.Finding
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.PublishedMoney

/** The sums of a line or of a whole fund, each `None` where it is not known. */
final case class LineFigures(
    requested: Option[BigDecimal],
    granted: Option[BigDecimal],
    moved: Option[BigDecimal],
    spent: Option[BigDecimal],
    left: Option[BigDecimal],
    reported: Option[BigDecimal]
):

  def sum(of: Fills): Option[BigDecimal] = of match
    case Fills.Requested => requested
    case Fills.Granted   => granted
    case Fills.Reported  => reported

/** A line with its sums and the lines `under` it. A sum is its own where that is known, else that
  * of the lines under it: `atLeast` names those that are only the least they can be, since of a
  * line under it the sum is not known. `isOver` is of one over what it may spend: what was granted
  * and moved to it.
  *
  * What was moved and spent is of the line and of all those under it, as are the `months`, which
  * are those in which something was spent, in their order, and the `categories`, which make what
  * was spent: those of its payments, and what has none. The `moves` are the line's own, in and out.
  */
final case class LineView(
    line: Line,
    figures: LineFigures,
    atLeast: Set[Fills],
    under: Vector[LineView],
    isOver: Boolean,
    months: Vector[(YearMonth, BigDecimal)],
    moves: Vector[Move],
    categories: Vector[CategorySum]
):

  /** Where its sum came from: its own source, or those of the lines under it that make it up. */
  def sources(of: Fills): Vector[SourceId] = BudgetView.sources(Some(line), under, of)

/** What was held against each other; `id` is its name in the data. */
enum BudgetCheck(val id: String):

  /** A line's own sum is not that of the lines under it. */
  case PartsDiffer extends BudgetCheck("parts-differ")

  /** The workbook's own total is not the sum of the lines. */
  case TotalDiffers extends BudgetCheck("total-differs")

  /** What the fund reported in all is not the total spent on the published report's page. */
  case PublishedDiffers extends BudgetCheck("published-differs")

  /** What a line reported is not what the accounting has. */
  case SpentDiffers extends BudgetCheck("spent-differs")

  /** More was spent than was granted and moved to a line. */
  case OverBudget extends BudgetCheck("over-budget")

/** Two sums of a fund, in its currency, that should be one: the budget's own `sum` and the `other`,
  * of the lines, of the page or of what was spent; of [[BudgetCheck.OverBudget]] what there was and
  * what was spent, which should not be more. It is of a `line`, or without one of the whole fund,
  * and of the sums of one `column`. Where the other `isAtLeast` what is given, the sum of some line
  * is not known. An explanation holds while [[key]] and both sums stay the same.
  */
final case class BudgetFinding(
    check: BudgetCheck,
    fund: String,
    year: Option[Int],
    line: Option[LineKey],
    column: Fills,
    sum: BigDecimal,
    other: BigDecimal,
    isAtLeast: Boolean
):

  /** The finding without its sums, by which an explained one is known again. */
  def key: String = Finding.key(
    Vector(
      check.id,
      fund,
      year.fold("")(_.toString),
      line.fold("")(_.value),
      column.toString.toLowerCase(Locale.ROOT)
    )
  )

/** Why the total spent on the published report's page, which is of the year, was held against
  * nothing; `id` is its name in the data.
  */
enum PageNotCompared(val id: String):

  /** No fund that is looked at by year has the page's currency, which may not be known. */
  case NoFund extends PageNotCompared("no-fund")

  /** More than one such fund, and the page does not say which it is of. */
  case SeveralFunds extends PageNotCompared("several-funds")

  /** Nothing is known yet of what the fund reported. */
  case NothingReported extends PageNotCompared("nothing-reported")

  /** What the fund reported is not known of all its lines, nor in all. */
  case NotInFull extends PageNotCompared("not-in-full")

/** Why what a fund reported was not held against what was spent; `id` is its name in the data. */
enum SpentNotCompared(val id: String):

  /** The fund's last day in the year is today or still to come. */
  case YearNotOver extends SpentNotCompared("year-not-over")

  /** A table that may have expenses of the fund did not read. */
  case NotRead extends SpentNotCompared("not-read")

  /** Payments of the fund and year are not counted. */
  case Unused extends SpentNotCompared("unused")

  /** No table has a row of the fund and year. */
  case NoRows extends SpentNotCompared("no-rows")

  /** The tables of the fund begin after its first month in the year. */
  case NotFromTheStart extends SpentNotCompared("not-from-the-start")

  /** No row of the fund and year is of the fund's last month in the year, or of a later one. */
  case NotToTheEnd extends SpentNotCompared("not-to-the-end")

/** The budget of one fund as it is shown in a year: of `year`, or `None` for one that is not looked
  * at by year and is there whole. The `total` is the workbook's `own` where that is known, else
  * that of the lines, its `categories` make what was spent, and `atLeast` as of a [[LineView]].
  * `notCompared` tells why the page's total was not held against the fund's, `None` where it was or
  * where there is none, and `spentNotCompared` the same of what was spent.
  *
  * `until` is the last day that the tables have of the fund and year; without one nothing is known
  * of what was spent. `since` is the first day of the fund in the year that they cover, as
  * [[Spending.since]] has it, and they `beginLate` where that is after its first month there. Where
  * `isSpentAtLeast` they do, or payments that may be of the fund and year are not counted, or a
  * table did not read: every sum spent is the least that it can be, and what is left the most.
  */
final case class FundView(
    fund: Fund,
    year: Option[Int],
    lines: Vector[LineView],
    own: Option[Line],
    total: LineFigures,
    categories: Vector[CategorySum],
    atLeast: Set[Fills],
    checks: Vector[BudgetFinding],
    notCompared: Option[PageNotCompared],
    since: Option[LocalDate],
    until: Option[LocalDate],
    beginLate: Boolean,
    isSpentAtLeast: Boolean,
    spentNotCompared: Option[SpentNotCompared]
):

  /** The line of a `key`, wherever it stands. */
  def line(key: LineKey): Option[LineView] =
    BudgetView.withUnder(lines).find(_.line.key == key)

  /** Where the total came from, as [[LineView.sources]]. */
  def sources(of: Fills): Vector[SourceId] = BudgetView.sources(own, lines, of)

/** Adds up a budget and tells what does not add up in it.
  *
  *   - A line's own sum is held against that of the lines under it, and the workbook's own total
  *     against the lines under none. Below [[BudgetRows.Tolerance]] a difference is of rounding.
  *   - Where the sum of a line under it is not known, though another of its sums is, as of one that
  *     only the plan has, it may be what is missing: then only lines that make more already are
  *     told. A line of which no sum is known, as an empty heading, keeps nothing from being told.
  *   - The total that was reported is held against the published report's page. That page is of the
  *     grant that is looked at by year, so nothing is compared where not exactly one such fund has
  *     the page's currency.
  *   - What is left is what was granted and moved less what was spent, and not known where one of
  *     these is not. A line over what it may spend is told by itself, and one above it only when it
  *     is over by more than those under it, each time from that same difference on.
  *   - What was reported is held against what was spent once the year is over and the tables go
  *     from its first month to its last.
  */
object BudgetView:

  /** The funds that have a day in the `year`, in the order of their file, without what was moved
    * and spent.
    */
  def of(budget: Budget, year: Int, published: Option[PublishedMoney]): Vector[FundView] =
    of(budget, year, published, None, None)

  /** The same with the `moves` and with what was spent, each `None` where it is not known. */
  def of(
      budget: Budget,
      year: Int,
      published: Option[PublishedMoney],
      moves: Option[Vector[Move]],
      spending: Option[Spending]
  ): Vector[FundView] =
    val views = budget.funds
      .filter(_.hasDayIn(year))
      .map(fund => viewOf(budget, fund, year, Outlay.of(fund, year, moves, spending)))
    published.filter(_.year == year).flatMap(_.total) match
      case None        => views
      case Some(spent) =>
        def isOfPage(fund: Fund) =
          fund.byYear && published.flatMap(_.currency).contains(fund.currency)
        views.count(view => isOfPage(view.fund)) match
          case 0 => views.map(_.copy(notCompared = Some(PageNotCompared.NoFund)))
          case 1 =>
            views.map(view => if isOfPage(view.fund) then withPage(view, spent) else view)
          case _ =>
            views.map(view =>
              if isOfPage(view.fund) then
                view.copy(notCompared = Some(PageNotCompared.SeveralFunds))
              else view
            )

  private def viewOf(budget: Budget, fund: Fund, year: Int, outlay: Outlay): FundView =
    val own = Option.when(fund.byYear)(year)
    val lines = budget.tree(fund.id, own).map(lineOf(_, outlay))
    val ownTotal = budget.total(fund.id, own)
    val used = outlay.ofAll(lines)
    val total = Summed(ownTotal, lines, used)
    def findings(check: BudgetCheck, line: Option[LineKey], of: Summed) =
      of.differing.map((column, sum, other) =>
        BudgetFinding(check, fund.id, own, line, column, sum, other.sum, other.isAtLeast)
      )
    FundView(
      fund,
      own,
      lines,
      ownTotal,
      total.figures,
      used.categories,
      total.atLeast,
      withUnder(lines).flatMap(view =>
        findings(
          BudgetCheck.PartsDiffer,
          Some(view.line.key),
          Summed(Some(view.line), view.under, OfLine.Nothing)
        )
      ) ++ findings(BudgetCheck.TotalDiffers, None, total) ++
        SpendingChecks(fund.id, own, outlay).of(lines, ownTotal, total.figures, total.atLeast),
      None,
      outlay.since,
      outlay.until,
      outlay.beginLate,
      outlay.isAtLeast,
      Option
        .when(withUnder(lines).map(_.line).concat(ownTotal).exists(_.reported.isDefined))(outlay)
        .flatMap(_.notCompared)
    )

  private[budget] def sources(
      own: Option[Line],
      parts: Vector[LineView],
      of: Fills
  ): Vector[SourceId] =
    if own.exists(_.sum(of).isDefined) then own.flatMap(_.source(of)).toVector
    else parts.flatMap(_.sources(of)).distinct

  private def lineOf(node: LineNode, outlay: Outlay): LineView =
    val under = node.under.map(lineOf(_, outlay))
    val used = outlay.of(node.line.key, under)
    val summed = Summed(Some(node.line), under, used)
    LineView(
      node.line,
      summed.figures,
      summed.atLeast,
      under,
      SpendingChecks.isOver(SpendingChecks.excess(summed.figures, summed.atLeast)),
      used.months,
      used.moves,
      used.categories
    )

  private[budget] def withUnder(lines: Vector[LineView]): Vector[LineView] =
    lines.flatMap(line => line +: withUnder(line.under))

  /** What was added up, only the least that it can be where a part is not known. It `lacksKnown`
    * where such a part has another sum, so that it is a line of money and may be the rest.
    */
  private final case class Added(sum: BigDecimal, isAtLeast: Boolean, lacksKnown: Boolean)

  /** Whether the sum `of` this sort is not known of the line, or of one under it, while another is.
    */
  private def lacksKnown(view: LineView, of: Fills): Boolean =
    view.line.sum(of).isEmpty && (view.under.exists(lacksKnown(_, of)) ||
      view.figures.sum(of).isEmpty && Fills.values.exists(view.line.sum(_).isDefined))

  /** The sums of `own`, a line or the total, over its `parts`, with what was moved and `used`. */
  private final case class Summed(own: Option[Line], parts: Vector[LineView], used: OfLine):

    def figures: LineFigures =
      def sum(of: Fills) = ownSum(of).orElse(added(of).map(_.sum))
      val granted = sum(Fills.Granted)
      LineFigures(
        requested = sum(Fills.Requested),
        granted = granted,
        moved = used.moved,
        spent = used.spent,
        left =
          // Of a sum that is only the least it can be nothing is known to be left.
          if atLeast(Fills.Granted) then None
          else used.left(granted),
        reported = sum(Fills.Reported)
      )

    def atLeast: Set[Fills] =
      Fills.values.filter(of => ownSum(of).isEmpty && added(of).exists(_.isAtLeast)).toSet

    /** Its own sums that are not those of the parts, each beside what these make. */
    def differing: Vector[(Fills, BigDecimal, Added)] =
      for
        column <- Fills.values.toVector
        sum <- ownSum(column)
        other <- added(column)
        more = other.sum - sum
        if (if other.lacksKnown then more else more.abs) >= BudgetRows.Tolerance
      yield (column, sum, other)

    private def ownSum(of: Fills): Option[BigDecimal] = own.flatMap(_.sum(of))

    /** `None` where nothing is known of any part. */
    private def added(of: Fills): Option[Added] =
      val known = parts.flatMap(_.figures.sum(of))
      Option.when(known.nonEmpty)(
        Added(
          known.sum,
          isAtLeast = known.size < parts.size || parts.exists(_.atLeast(of)),
          lacksKnown = parts.exists(BudgetView.lacksKnown(_, of))
        )
      )

  /** The fund's view with its total held against what the page says was `spent`. */
  private def withPage(view: FundView, spent: BigDecimal): FundView =
    view.total.reported match
      case None => view.copy(notCompared = Some(PageNotCompared.NothingReported))
      case Some(_) if view.atLeast(Fills.Reported) =>
        view.copy(notCompared = Some(PageNotCompared.NotInFull))
      case Some(sum) if (sum - spent).abs < BudgetRows.Tolerance => view
      case Some(sum)                                             =>
        view.copy(checks =
          view.checks :+ BudgetFinding(
            BudgetCheck.PublishedDiffers,
            view.fund.id,
            view.year,
            None,
            Fills.Reported,
            sum,
            spent,
            isAtLeast = false
          )
        )
