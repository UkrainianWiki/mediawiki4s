package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{Finding, PublishedMoney}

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
  * line under it the sum is not known. `isOver` is of one over what it may spend.
  */
final case class LineView(
    line: Line,
    figures: LineFigures,
    atLeast: Set[Fills],
    under: Vector[LineView],
    isOver: Boolean
)

/** What was held against each other; `id` is its name in the data. */
enum BudgetCheck(val id: String):

  /** A line's own sum is not that of the lines under it. */
  case PartsDiffer extends BudgetCheck("parts-differ")

  /** The workbook's own total is not the sum of the lines. */
  case TotalDiffers extends BudgetCheck("total-differs")

  /** What the fund reported in all is not the total spent on the published report's page. */
  case PublishedDiffers extends BudgetCheck("published-differs")

/** Two sums of a fund, in its currency, that should be one: the budget's own `sum` and the `other`,
  * of the lines or of the page. It is of a `line`, or without one of the whole fund, and of the
  * sums of one `column`. Where the other `isAtLeast` what is given, the sum of some line is not
  * known. An explanation holds while [[key]] and both sums stay the same.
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

/** The budget of one fund as it is shown in a year: of `year`, or `None` for one that is not looked
  * at by year and is there whole. The `total` is the workbook's own where that is known, else that
  * of the lines, and `atLeast` as of a [[LineView]].
  */
final case class FundView(
    fund: Fund,
    year: Option[Int],
    lines: Vector[LineView],
    total: LineFigures,
    atLeast: Set[Fills],
    checks: Vector[BudgetFinding]
)

/** Adds up a budget and tells what does not add up in it.
  *
  *   - A line's own sum is held against that of the lines under it, and the workbook's own total
  *     against the lines under none. Below [[BudgetRows.Tolerance]] a difference is of rounding.
  *   - Where the sum of a line under it is not known, as that of one that only the plan has, it may
  *     be what is missing: then only lines that make more already are told.
  *   - The total that was reported is held against the published report's page. That page is of the
  *     grant that is looked at by year, so nothing is compared where not exactly one such fund has
  *     the page's currency.
  */
object BudgetView:

  /** The funds that have a day in the `year`, in the order of their file. */
  def of(budget: Budget, year: Int, published: Option[PublishedMoney]): Vector[FundView] =
    val views = budget.funds.filter(_.hasDayIn(year)).map(viewOf(budget, _, year))
    val findings = for
      money <- published.toVector.filter(_.year == year)
      finding <- views.filter(view =>
        view.fund.byYear && money.currency.contains(view.fund.currency)
      ) match
        case Vector(one) => againstPage(one, money)
        case _           => None
    yield finding
    views.map(view => view.copy(checks = view.checks ++ findings.filter(_.fund == view.fund.id)))

  /** The page rounds its sums to whole units. */
  private val PageTolerance = BigDecimal(1)

  private def viewOf(budget: Budget, fund: Fund, year: Int): FundView =
    val own = Option.when(fund.byYear)(year)
    val lines = budget.tree(fund.id, own).map(lineOf)
    val total = Summed(budget.total(fund.id, own), lines)
    def findings(check: BudgetCheck, line: Option[LineKey], of: Summed) =
      of.differing.map((column, sum, other) =>
        BudgetFinding(check, fund.id, own, line, column, sum, other.sum, other.isAtLeast)
      )
    FundView(
      fund,
      own,
      lines,
      total.figures,
      total.atLeast,
      withUnder(lines).flatMap(view =>
        findings(
          BudgetCheck.PartsDiffer,
          Some(view.line.key),
          Summed(Some(view.line), view.under)
        )
      ) ++ findings(BudgetCheck.TotalDiffers, None, total)
    )

  private def lineOf(node: LineNode): LineView =
    val under = node.under.map(lineOf)
    val summed = Summed(Some(node.line), under)
    LineView(node.line, summed.figures, summed.atLeast, under, isOver = false)

  private def withUnder(lines: Vector[LineView]): Vector[LineView] =
    lines.flatMap(line => line +: withUnder(line.under))

  /** What was added up, only the least that it can be where a part is not known. */
  private final case class Added(sum: BigDecimal, isAtLeast: Boolean)

  /** The sums of `own`, a line or the total, over its `parts`. */
  private final case class Summed(own: Option[Line], parts: Vector[LineView]):

    def figures: LineFigures =
      def sum(of: Fills) = ownSum(of).orElse(added(of).map(_.sum))
      LineFigures(
        requested = sum(Fills.Requested),
        granted = sum(Fills.Granted),
        moved = None,
        spent = None,
        left = None,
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
        if (if other.isAtLeast then more else more.abs) >= BudgetRows.Tolerance
      yield (column, sum, other)

    private def ownSum(of: Fills): Option[BigDecimal] = own.flatMap(_.sum(of))

    /** `None` where nothing is known of any part. */
    private def added(of: Fills): Option[Added] =
      val known = parts.flatMap(_.figures.sum(of))
      Option.when(known.nonEmpty)(
        Added(known.sum, known.size < parts.size || parts.exists(_.atLeast(of)))
      )

  private def againstPage(view: FundView, money: PublishedMoney): Option[BudgetFinding] =
    for
      sum <- view.total.reported
      if !view.atLeast(Fills.Reported)
      other <- money.total
      if (sum - other).abs >= PageTolerance
    yield BudgetFinding(
      BudgetCheck.PublishedDiffers,
      view.fund.id,
      view.year,
      None,
      Fills.Reported,
      sum,
      other,
      isAtLeast = false
    )
