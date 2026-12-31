package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Checked, Register}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.PublishedMoney
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{PlainNumber, Reason}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.{NotReadView, OursView, ProblemView}
import upickle.default.{ReadWriter, readwriter}

/** How the budget's sums and days are written: a sum is a text, as `1234.50`, since a number of
  * JavaScript is not exact.
  */
private[ui] object BudgetJson:
  given ReadWriter[BigDecimal] =
    readwriter[String].bimap[BigDecimal](
      _.bigDecimal.toPlainString,
      PlainNumber.read(_).getOrElse(throw IllegalArgumentException("no number"))
    )
  given ReadWriter[LocalDate] = readwriter[String].bimap[LocalDate](_.toString, LocalDate.parse(_))

import BudgetJson.given

/** The words by which the page and the bot name the sums that a workbook gives. */
object FillsView:
  private val Requested = "requested"
  private val Granted = "granted"
  private val Reported = "reported"

  val All: Vector[String] = Vector(Requested, Granted, Reported)

  private[ui] def of(fills: Fills): String = fills match
    case Fills.Requested => Requested
    case Fills.Granted   => Granted
    case Fills.Reported  => Reported

  private[ui] def read(word: String): Option[Fills] = Fills.values.find(of(_) == word)

/** A fund of the project; `id` is `None` for one that a workbook proposes. */
final case class BudgetFundView(
    id: Option[String],
    name: String,
    currency: String,
    first: LocalDate,
    last: LocalDate,
    byYear: Boolean
) derives ReadWriter

object BudgetFundView:
  private[ui] def of(fund: Fund): BudgetFundView =
    BudgetFundView(Some(fund.id), fund.name, fund.currency, fund.first, fund.last, fund.byYear)

/** Where names and sums were read: `kind` is a constant of [[BudgetSourceView$ BudgetSourceView]],
  * and `where` the address or the file's name, `None` for what was typed. Anybody may see what is
  * `published`.
  */
final case class BudgetSourceView(
    id: String,
    kind: String,
    where: Option[String],
    sheet: Option[String],
    readOn: LocalDate,
    fills: Option[String],
    published: Boolean
) derives ReadWriter

object BudgetSourceView:
  val Address: String = "address"
  val File: String = "file"
  val Typed: String = "typed"

  val Kinds: Vector[String] = Vector(Address, File, Typed)

  private[ui] def of(source: Source): BudgetSourceView =
    val (kind, where) = source.of match
      case SourceOf.Address(url) => Address -> Some(url)
      case SourceOf.File(name)   => File -> Some(name)
      case SourceOf.Typed        => Typed -> None
    BudgetSourceView(
      source.id.value,
      kind,
      where,
      source.sheet,
      source.readOn,
      source.fills.map(FillsView.of),
      source.isPublished
    )

/** A sum with the ids of its `sources`: its own, or those of the lines under it that make it up. It
  * is `published` when all of them are, and `atLeast` when some line's sum is not known.
  */
final case class BudgetSumView(
    amount: BigDecimal,
    sources: Vector[String],
    published: Boolean,
    atLeast: Boolean
) derives ReadWriter

object BudgetSumView:
  private[ui] def of(
      budget: Budget,
      fills: Fills,
      sum: Option[BigDecimal],
      sources: Vector[SourceId],
      atLeast: Set[Fills]
  ): Option[BudgetSumView] =
    sum.map(amount =>
      BudgetSumView(
        amount,
        sources.map(_.value),
        budget.isPublished(sources),
        atLeast(fills)
      )
    )

/** What a line pays for, by ids: programmes, or all of a direction. It is `inherited` when it is
  * said of a line above, and not of the line itself.
  */
final case class PaysForView(
    programmes: Vector[String],
    direction: Option[String],
    inherited: Boolean
) derives ReadWriter

object PaysForView:
  private[ui] def of(of: LineOf): Option[PaysForView] = of match
    case LineOf.Programmes(ids) => Some(PaysForView(ids, None, inherited = false))
    case LineOf.Direction(id)   => Some(PaysForView(Vector.empty, Some(id), inherited = false))
    case LineOf.Nothing         => None

/** A line of a budget with those `under` it. `namePublished` tells whether its name was read where
  * anybody may see it. `pays` is `None` where neither the line nor one above it says anything. A
  * note is of no source, so it is not known to be published.
  *
  * What was `moved`, `spent` and is `left` is of the line and of those under it, each `None` where
  * it is not known, and `moved` also where nothing was moved in the fund. The `months` are those of
  * what was spent, and the `moves` the line's own. The `categories` make what was spent, by their
  * keys, and are at least that where it is.
  */
final case class BudgetLineView(
    key: String,
    number: Option[String],
    name: String,
    nameFrom: String,
    namePublished: Boolean,
    requested: Option[BudgetSumView],
    granted: Option[BudgetSumView],
    moved: Option[BigDecimal],
    spent: Option[SpentView],
    left: Option[LeftView],
    reported: Option[BudgetSumView],
    over: Boolean,
    months: Vector[MonthView],
    categories: Vector[CategorySumView],
    moves: Vector[MoveView],
    pays: Option[PaysForView],
    activity: Option[String],
    note: Option[String],
    under: Vector[BudgetLineView]
) derives ReadWriter

object BudgetLineView:

  /** `fund` has the line, `moves` are those of the file with their places, and `above` is what the
    * line above pays for.
    */
  private[ui] def of(
      budget: Budget,
      fund: FundView,
      view: LineView,
      moves: Vector[(Move, Int)],
      above: Option[PaysForView]
  ): BudgetLineView =
    val line = view.line
    val pays = PaysForView.of(line.of).orElse(above.map(_.copy(inherited = true)))
    def sum(of: Fills) =
      BudgetSumView.of(budget, of, view.figures.sum(of), view.sources(of), view.atLeast)
    BudgetLineView(
      line.key.value,
      line.number,
      line.name,
      line.from.name.value,
      budget.isPublished(Vector(line.from.name)),
      sum(Fills.Requested),
      sum(Fills.Granted),
      view.figures.moved,
      view.figures.spent.map(SpentView.of(_, fund)),
      LeftView.of(view.figures, fund),
      sum(Fills.Reported),
      view.isOver,
      view.months.map(MonthView.of),
      CategorySumView.of(view.categories),
      moves.filter((move, _) => view.moves.contains(move)).map(MoveView.of(_, _, fund.fund)),
      pays,
      line.activity,
      line.note,
      view.under.map(of(budget, fund, _, moves, pays))
    )

/** The total of a fund: the workbook's `own`, or where that is not known what the lines make. */
final case class BudgetTotalView(
    own: Boolean,
    requested: Option[BudgetSumView],
    granted: Option[BudgetSumView],
    moved: Option[BigDecimal],
    spent: Option[SpentView],
    left: Option[LeftView],
    reported: Option[BudgetSumView],
    note: Option[String],
    categories: Vector[CategorySumView]
) derives ReadWriter

/** Two sums that should be one: `check` is the id of a [[BudgetCheck]], `line` the key of a line,
  * `None` for the whole fund, and `column` one of [[FillsView.All]]. `key` and both sums are what
  * an explanation gives back.
  */
final case class BudgetFindingView(
    key: String,
    check: String,
    line: Option[String],
    column: String,
    sum: BigDecimal,
    other: BigDecimal,
    atLeast: Boolean
) derives ReadWriter

object BudgetFindingView:
  private[ui] def of(finding: BudgetFinding): BudgetFindingView = BudgetFindingView(
    finding.key,
    finding.check.id,
    finding.line.map(_.value),
    FillsView.of(finding.column),
    finding.sum,
    finding.other,
    finding.isAtLeast
  )

/** A finding with what a person said of it. */
final case class BudgetExplainedView(finding: BudgetFindingView, reason: String) derives ReadWriter

/** The budget of a `fund`, by its id, in a year: `year` is `None` for one that is not looked at by
  * year. `until` is the last day that the tables of expenses have of the fund's year, and without
  * one nothing is known of what was spent; it may be after the year, of a payment made later.
  * `since` is the first day of the fund in the year that they cover, `None` also where they all end
  * before that day though there is an `until`, and it may be after the year too. They `beginLate`
  * where it is after the fund's first month there: then what was spent is at least what is known.
  * `notCompared` is the id of a [[PageNotCompared]], and `spentNotCompared` that of a
  * [[SpentNotCompared]]. `maybeTwice` payments on its lines may stand in two tables, and then what
  * was spent is less.
  */
final case class FundInYearView(
    fund: String,
    year: Option[Int],
    lines: Vector[BudgetLineView],
    total: BudgetTotalView,
    findings: Vector[BudgetFindingView],
    explained: Vector[BudgetExplainedView],
    notCompared: Option[String],
    since: Option[LocalDate],
    until: Option[LocalDate],
    beginLate: Boolean,
    maybeTwice: Int,
    spentNotCompared: Option[String]
) derives ReadWriter

object FundInYearView:
  private[ui] def of(
      budget: Budget,
      view: FundView,
      moves: Vector[Move],
      said: Vector[BudgetExplained],
      maybeTwice: Int
  ): FundInYearView =
    val placed = moves.zipWithIndex
    def sum(of: Fills) =
      BudgetSumView.of(budget, of, view.total.sum(of), view.sources(of), view.atLeast)
    val (explained, open) = view.checks
      .map(finding => finding -> said.find(_.isOf(finding)))
      .partition((_, reason) => reason.isDefined)
    FundInYearView(
      view.fund.id,
      view.year,
      view.lines.map(BudgetLineView.of(budget, view, _, placed, None)),
      BudgetTotalView(
        view.own.isDefined,
        sum(Fills.Requested),
        sum(Fills.Granted),
        view.total.moved,
        view.total.spent.map(SpentView.of(_, view)),
        LeftView.of(view.total, view),
        sum(Fills.Reported),
        view.own.flatMap(_.note),
        CategorySumView.of(view.categories)
      ),
      open.map((finding, _) => BudgetFindingView.of(finding)),
      explained.flatMap((finding, reason) =>
        reason.map(of => BudgetExplainedView(BudgetFindingView.of(finding), of.reason))
      ),
      view.notCompared.map(_.id),
      view.since,
      view.until,
      view.beginLate,
      maybeTwice,
      view.spentNotCompared.map(_.id)
    )

/** What the page of the year's published report tells of the money spent, as it was last read; the
  * total and the currency are `None` where they are not certain, and `notRead` tells why.
  */
final case class PageMoneyView(
    currency: Option[String],
    total: Option[BigDecimal],
    notRead: Vector[NotReadView]
) derives ReadWriter

object PageMoneyView:
  private[ui] def of(money: PublishedMoney): PageMoneyView =
    PageMoneyView(money.currency, money.total, money.notRead.map(NotReadView.of))

/** An activity of the register that a line may be of. */
final case class OurActivity(id: String, name: String) derives ReadWriter

object OurActivity:
  private[ui] def of(register: Checked[Register]): Vector[OurActivity] =
    register.fold(_ => Vector.empty, _.activities.map(one => OurActivity(one.id, one.name)))

/** What the project has of its budget, seen in a year.
  *
  * @param version
  *   that of the eight files of the budget together, empty without any, which a save gives back
  * @param canSave
  *   whether there can be a save: not when a file does not read or has columns of a person's own
  * @param funds
  *   all of the project's
  * @param shown
  *   the funds with a day in the year, with their lines
  * @param sources
  *   what the lines name by id
  * @param explainedVersion
  *   the version of the file of the explanations, which a save gives back
  * @param page
  *   `None` when nothing is known of what the published report's page tells
  * @param ours
  *   the programmes and the directions that a line may pay for, and `activities` those of the
  *   register
  * @param files
  *   the workbooks of the folder that can be read
  * @param problems
  *   those of the files; a budget that does not read is not shown at all, and without its rates,
  *   pairs or moves nothing is known of what was moved and spent
  * @param tables
  *   the tables of expenses
  * @param unused
  *   the rows that are not counted, of the shown funds and years and of those that no fund has
  * @param uncounted
  *   the same all together
  * @param ways
  *   those in which the tables name lines that are not known, to be paired, the most money first
  * @param allSpent
  *   `None` where no table that was read has a row of the year
  * @param rates
  *   all of the project's
  * @param ratesNeeded
  *   those that payments of the year lack
  * @param proposedRates
  *   those of the workbooks kept since the server began for the year, which no rate is of yet
  * @param pairs
  *   those of the shown funds and years
  * @param payments
  *   what a person chose for single payments, which [[PaymentsAnswer]] alone tells
  * @param joined
  *   the payments that two tables have, of all years
  * @param categories
  *   the project's list
  * @param byCategory
  *   what was spent in the year, one for each currency of the funds
  */
final case class BudgetAnswer(
    year: Int,
    version: String,
    canSave: Boolean,
    funds: Vector[BudgetFundView],
    shown: Vector[FundInYearView],
    sources: Vector[BudgetSourceView],
    explainedVersion: String,
    page: Option[PageMoneyView],
    ours: OursView,
    activities: Vector[OurActivity],
    files: Vector[String],
    problems: Vector[ProblemView],
    tables: ExpenseTablesView,
    unused: Vector[UnusedView],
    uncounted: UncountedView,
    ways: Vector[WrittenWayView],
    repeated: Vector[RepeatedView],
    allSpent: Option[AllSpentView],
    rates: Vector[RateView],
    ratesNeeded: Vector[RateNeededView],
    proposedRates: Vector[ProposedRateView],
    pairs: Vector[LinePairView],
    payments: PaymentSumsView,
    joined: Vector[JoinedView],
    categories: CategoriesView,
    byCategory: Vector[CategoryTotalsView]
) derives ReadWriter

/** Why a workbook is not to be kept: `reason` is the id of a [[Reason]] or a constant of
  * [[BudgetProblemView$ BudgetProblemView]], with the `values` that it has and the `text` in
  * English.
  */
final case class BudgetProblemView(reason: String, values: Vector[String], text: String)
    derives ReadWriter

object BudgetProblemView:
  private val OtherCurrency = "other-currency"
  private val OtherYear = "other-year"
  private val SeveralSheets = "several-sheets"
  private val NoSuchSheet = "no-such-sheet"
  private val NoSuchFund = "no-such-fund"
  private val UnknownForm = "unknown-form"

  /** The reasons beside those of a [[Reason]]. */
  val Reasons: Vector[String] =
    Vector(OtherCurrency, OtherYear, SeveralSheets, NoSuchSheet, NoSuchFund, UnknownForm)

  /** The values are the workbook's and the fund's currency. */
  private[ui] def otherCurrency(ofWorkbook: String, ofFund: String): BudgetProblemView =
    BudgetProblemView(
      OtherCurrency,
      Vector(ofWorkbook, ofFund),
      s"the workbook is in $ofWorkbook, and the fund in $ofFund"
    )

  /** The values are the fund's first and last day. */
  private[ui] def otherYear(fund: Fund): BudgetProblemView = BudgetProblemView(
    OtherYear,
    Vector(fund.first.toString, fund.last.toString),
    "the fund has no day in this year"
  )

  /** The values are the sheets of which a person says one. */
  private[ui] def severalSheets(names: Vector[String]): BudgetProblemView =
    BudgetProblemView(SeveralSheets, names, "several sheets have a budget: say which one")

  /** The values are the sheets that there are. */
  private[ui] def noSuchSheet(names: Vector[String]): BudgetProblemView =
    BudgetProblemView(NoSuchSheet, names, "the workbook has no such sheet")

  /** The values are the funds that there are. */
  private[ui] def noSuchFund(names: Vector[String]): BudgetProblemView =
    BudgetProblemView(NoSuchFund, names, "the sheet has no such fund")

  /** The values are the forms that the bot knows. */
  private[ui] def unknownForm(known: Vector[String]): BudgetProblemView =
    BudgetProblemView(UnknownForm, known, "no sheet is a budget of a form that the bot knows")

  /** The values are the sheets that are too large. */
  private[ui] def tooLarge(names: Vector[String]): BudgetProblemView =
    BudgetProblemView(Reason.LargeSheet.id, names, Reason.LargeSheet.text)

  private[ui] def of(reason: Reason): BudgetProblemView =
    BudgetProblemView(reason.id, Vector.empty, reason.text)

/** A line as it is in the files or would be, with its own sums alone and what is said of itself;
  * `under` is the key of the line above.
  */
final case class PreviewLineView(
    key: String,
    under: Option[String],
    total: Boolean,
    number: Option[String],
    name: String,
    requested: Option[BigDecimal],
    granted: Option[BigDecimal],
    reported: Option[BigDecimal],
    pays: Option[PaysForView],
    activity: Option[String],
    note: Option[String]
) derives ReadWriter

object PreviewLineView:
  private[ui] def of(line: Line): PreviewLineView = PreviewLineView(
    line.key.value,
    line.under.map(_.value),
    line.isTotal,
    line.number,
    line.name,
    line.requested,
    line.granted,
    line.reported,
    PaysForView.of(line.of),
    line.activity,
    line.note
  )

final case class ChangedLineView(before: PreviewLineView, now: PreviewLineView) derives ReadWriter

/** A line, by its key, that the workbook has no more and that stays, since so many `moves`, `pairs`
  * and `payments` name it, or a line under it.
  */
final case class StayingLineView(key: String, moves: Int, pairs: Int, payments: Int)
    derives ReadWriter

/** A line that was found under another name: as it is kept, and its `name` in the workbook. */
final case class RewordedLineView(line: PreviewLineView, name: String) derives ReadWriter

/** A line of which a report's budgeted sum is not the one that is kept as granted. */
final case class GrantedDiffersView(line: PreviewLineView, budgeted: BigDecimal) derives ReadWriter

/** A workbook's own total `of` one of [[FillsView.All]]. */
final case class ReadTotalView(of: String, sum: BigDecimal) derives ReadWriter

/** What a workbook would change. Nothing is written yet.
  *
  * @param read
  *   the id by which it is kept, `None` when it cannot be, for the `problem`
  * @param form
  *   the name of the workbook's form in English, and `sheet` that of the sheet that was read
  * @param newFund
  *   whether `fund` is a proposal, which a person may correct
  * @param fundInSheet
  *   the fund of the sheet that this is of, and `otherFunds` those that can be asked for instead
  * @param currency
  *   the workbook's, `None` where it does not tell one; one of it is `rate` of `local`
  * @param totals
  *   the workbook's own totals of what it fills, so without the budgeted one that `leavesGranted`
  * @param sourcesOnly
  *   of how many lines, which are not among the `changed`, nothing changes but that what they have
  *   is from a public address now
  * @param gone
  *   the lines that go, with what a person said of them, which goes too; `staying` are those among
  *   them that are kept all the same
  * @param reworded
  *   the lines found under another name, at which a person has to look
  * @param leavesGranted
  *   whether the budgeted sums of a report were left out, `grantedDiffers` those that differ
  * @param revenues
  *   how many revenues were read, which are not kept
  * @param notes
  *   what else is to be known, in English
  * @param proposedRate
  *   the workbook's rate, where the project has none for the year: it is not kept with the reading
  */
final case class BudgetPreviewAnswer(
    read: Option[String],
    problem: Option[BudgetProblemView],
    form: Option[String],
    sheet: Option[String],
    newFund: Boolean,
    fund: Option[BudgetFundView],
    fundInSheet: Option[String],
    otherFunds: Vector[String],
    currency: Option[String],
    local: Option[String],
    rate: Option[BigDecimal],
    totals: Vector[ReadTotalView],
    added: Vector[PreviewLineView],
    changed: Vector[ChangedLineView],
    sourcesOnly: Int,
    gone: Vector[PreviewLineView],
    staying: Vector[StayingLineView],
    reworded: Vector[RewordedLineView],
    leavesGranted: Boolean,
    grantedDiffers: Vector[GrantedDiffersView],
    revenues: Int,
    notRead: Vector[NotReadView],
    notes: Vector[String],
    proposedRate: Option[ProposedRateView]
) derives ReadWriter

object BudgetPreviewAnswer:

  /** That of a workbook of which nothing is known yet but the `problem`. */
  private[ui] def bare(problem: Option[BudgetProblemView]): BudgetPreviewAnswer =
    BudgetPreviewAnswer(
      read = None,
      problem = problem,
      form = None,
      sheet = None,
      newFund = false,
      fund = None,
      fundInSheet = None,
      otherFunds = Vector.empty,
      currency = None,
      local = None,
      rate = None,
      totals = Vector.empty,
      added = Vector.empty,
      changed = Vector.empty,
      sourcesOnly = 0,
      gone = Vector.empty,
      staying = Vector.empty,
      reworded = Vector.empty,
      leavesGranted = false,
      grantedDiffers = Vector.empty,
      revenues = 0,
      notRead = Vector.empty,
      notes = Vector.empty,
      proposedRate = None
    )

/** A spreadsheet that the affiliate's pages link to, by its own `title` where the site told it and
  * the `names` of the links; `from` are the ids of the pages' kinds (`LinkedFrom`). `problem` tells
  * why its tabs are not known.
  */
final case class OfferedSheetView(
    address: String,
    title: Option[String],
    names: Vector[String],
    from: Vector[String],
    tabs: Vector[String],
    problem: Option[BudgetProblemView]
) derives ReadWriter

final case class BudgetOfferedAnswer(
    sheets: Vector[OfferedSheetView],
    notRead: Vector[NotReadView]
) derives ReadWriter
