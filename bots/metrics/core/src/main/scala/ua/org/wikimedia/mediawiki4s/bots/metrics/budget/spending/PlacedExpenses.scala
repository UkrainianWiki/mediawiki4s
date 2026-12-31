package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.{LocalDate, YearMonth}

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.ExpenseRow

/** The rows read of one table, with what a person said of it. No two tables have one `name`.
  *
  * `fund` is the id of its fund, and `currency` its own, each for the rows that do not tell
  * another. `replaces` are the names of the tables in whose place it stands. One that `isPlainText`
  * is of a file that cannot tell a number from a text, as [[ExpenseTable.isPlainText]] says. One
  * that `namesLines` has a column for the budget line; of one without it, as a bank's statement, a
  * person may put a payment on a line of any fund.
  */
final case class TableOfExpenses(
    name: String,
    fund: Option[String],
    currency: Option[String],
    replaces: Set[String],
    isPlainText: Boolean,
    namesLines: Boolean,
    rows: Vector[ExpenseRow]
) extends Unshown

/** A line of the budget among those of all funds and years. */
final case class LineAt(fund: String, year: Option[Int], key: LineKey)

/** An expense of a line, by its table and its row there. The `amount` is in the fund's currency, a
  * refund negative; its `category` is by a person's word, and `own` is the row's money as it was
  * paid, `None` where only the amount in the fund's currency is known.
  */
final case class Spent(
    table: String,
    at: Int,
    date: LocalDate,
    amount: BigDecimal,
    own: Option[Money],
    category: Option[CategoryKey]
) extends Unshown

/** Why a row is not counted, the first of these that holds; `id` is its name in the data. */
enum UnusedReason(val id: String):

  /** Whether it goes once a person puts the payment on a line, by which the fund and the year are
    * told too.
    */
  def needsLine: Boolean = this match
    case NoFund | NoYear | NoLine | LostZero | UnknownLine | LineGone | LinesDiffer    => true
    case NoDate | InFuture | OutsideFund | SumsDiffer | NoAmount | NoCurrency | NoRate => false

  /** Neither the row nor its table tells a fund that is there. */
  case NoFund extends UnusedReason("no-fund")
  case NoDate extends UnusedReason("no-date")

  /** Its day is after today. */
  case InFuture extends UnusedReason("in-future")

  /** Its day, or its budget year, is none of the fund's. */
  case OutsideFund extends UnusedReason("outside-fund")

  /** Something else stands in the place of its budget year. */
  case NoYear extends UnusedReason("no-year")

  /** The table names no line, and nobody chose one. */
  case NoLine extends UnusedReason("no-line")

  /** A spreadsheet may have made one number of those of several lines: one of the
    * [[PlacedExpenses.ways]], which no pair settles.
    */
  case LostZero extends UnusedReason("lost-zero")

  /** What is written fits no line for certain: one of the [[PlacedExpenses.ways]]. */
  case UnknownLine extends UnusedReason("unknown-line")

  /** What is written was paired with a line that is there no more: one of [[PlacedExpenses.gone]].
    * Or a person put the payment on such a line.
    */
  case LineGone extends UnusedReason("line-gone")

  /** Its tables name different lines, and nobody chose one. */
  case LinesDiffer extends UnusedReason("lines-differ")

  /** Its tables have different sums of it in the fund's currency. */
  case SumsDiffer extends UnusedReason("sums-differ")

  /** It has no amount, or one that could not be read. */
  case NoAmount extends UnusedReason("no-amount")

  /** Something is there that does not tell its currency for certain, or nobody told the table's. */
  case NoCurrency extends UnusedReason("no-currency")
  case NoRate extends UnusedReason("no-rate")

/** The rows of a fund and year that are not counted for one reason, those of money `received` with
  * positive sums and apart from what was `paid`. The `fund` or the `year` is `None` where it is not
  * known, the year also of a fund that is not looked at by year.
  */
final case class Unused(
    fund: Option[String],
    year: Option[Int],
    reason: UnusedReason,
    paid: Tally,
    received: Tally
):

  /** Whether the numbers of a `year` have it. */
  def isToldIn(year: Int, budget: Budget): Boolean =
    Unused.isToldIn(year, budget, fund, this.year)

object Unused:

  /** Whether the numbers of a `year` tell a row of this `fund` and budget year `of`: also one of
    * which either is not known, or whose year is none of the fund's.
    */
  private[budget] def isToldIn(
      year: Int,
      budget: Budget,
      fund: Option[String],
      of: Option[Int]
  ): Boolean =
    fund.forall(id =>
      budget.funds
        .find(_.id == id)
        .exists(own => own.hasDayIn(year) && of.forall(one => one == year || !own.hasDayIn(one)))
    )

/** A fund with one of its budget years, `None` for a fund that is not looked at by year. */
final case class FundAt(fund: String, year: Option[Int])

/** A fund with the year of one of its payments: the budget year for a fund that is looked at by
  * year, and else that of the payment's day.
  */
final case class PaidIn(fund: String, year: Int)

/** The days of one `table`, by its name: from that of its `first` row to that of its `last`, of
  * whatever fund these are and counted or not, days after today left out. With them the last day,
  * by fund and year, of its payments: `own` of those that are of the fund by what the row or its
  * table tells, and `put` of those that a person put on a line of another fund than that. A row
  * whose budget year is not known tells of no fund that is looked at by year.
  */
final case class Covered(
    table: String,
    first: LocalDate,
    last: LocalDate,
    own: Map[PaidIn, LocalDate],
    put: Map[PaidIn, LocalDate]
)

/** What is known of a payment that is not counted, without its money. The `fund`, the budget `year`
  * and the `day` are `None` where they are not known, the year also of a fund that is not looked at
  * by year.
  */
final case class Uncounted(
    fund: Option[String],
    year: Option[Int],
    day: Option[LocalDate],
    reason: UnusedReason
):

  /** Whether it may be of the `fund`, in its budget `year` where it has years. One whose fund is
    * not known may be of any that has its day.
    */
  def mayBeOf(fund: Fund, year: Option[Int]): Boolean =
    val isOfFund = this.fund match
      case Some(id) => id == fund.id
      case None     => day.forall(of => !of.isBefore(fund.first) && !of.isAfter(fund.last))
    isOfFund && year.forall(of => this.year.forall(_ == of))

  /** Whether it may be of a `year`: the budget's, or else that of its day. */
  def mayBeIn(year: Int): Boolean = this.year.orElse(day.map(_.getYear)).forall(_ == year)

/** What a spreadsheet may have made of a line's number that somebody typed. `text` says so, and
  * what helps, without a value of the table.
  */
enum ChangedNumber(val text: String) extends Unshown:

  /** `2.10` became the number 2.1, which is another line's. `numbers` are those of the lines. */
  case LostZero(numbers: Vector[String])
      extends ChangedNumber(
        "a spreadsheet took the zero off the end of a line's number, so that it may be that of " +
          s"another line: ${ChangedNumber.Help}"
      )

  /** `1.3` became the first of March. `typed` is what may have been typed, the likeliest first. */
  case Date(typed: Vector[String])
      extends ChangedNumber(
        s"a spreadsheet made a date of a line's number: ${ChangedNumber.Help}, or tell the line"
      )

object ChangedNumber:
  private val Help = "make the column text and type the numbers again"

/** A way in which the accounting names a line that is not known, `written` as in its first row.
  * Refunds lower the sums of its `rows`. `changed` tells what a spreadsheet may have made of it.
  * `likely` are three lines at most, the best first, for a person to choose from; `None` where they
  * were not looked for, since there are too many ways and this one has few rows.
  */
final case class WrittenWay(
    fund: String,
    year: Option[Int],
    written: String,
    rows: Tally,
    first: LocalDate,
    last: LocalDate,
    changed: Option[ChangedNumber],
    likely: Option[Vector[LineKey]]
) extends Unshown

/** How many `rows` of a fund are equal in date, money and line in two tables, or stand again in one
  * table, where both names are the same. All of those that are counted are so each time, a divided
  * payment also where only a part of it is on a line; the others are equal in what is written for
  * the line, also in nothing, or are not from a grant.
  */
final case class Repeated(
    fund: String,
    table: String,
    other: String,
    areCounted: Boolean,
    rows: Int
)

/** How many `payments` stand in both of two tables for certain, and are counted once. */
final case class Joined(table: String, other: String, payments: Int)

/** The payments of a `year`, by their days, that a person said were not paid from a grant. */
final case class OfNoGrant(year: Int, paid: Tally, received: Tally)

/** How many choices count nowhere, or not whole: those `withoutPayment` in any table given, those
  * of `otherNumber`, since more or fewer payments than then are equal to theirs, so that a person
  * is asked again; and those of which a line is `gone` from the budget.
  */
final case class ChoicesTold(withoutPayment: Int, otherNumber: Int, gone: Int)

object ChoicesTold:
  val Nothing: ChoicesTold = ChoicesTold(0, 0, 0)

/** How many rows of a table are `onLines`, a divided one also where only a part of it is, and how
  * many of money paid are not counted, or not whole. `first` and `last` are the days that it
  * reaches, those after today left out, `None` where no row has one.
  */
final case class RowsPlaced(
    onLines: Int,
    notOnLines: Int,
    first: Option[LocalDate],
    last: Option[LocalDate]
)

/** How many `rows` of a fund and budget year lack nothing but the rate of the `currency` that was
  * paid, of this `month` or its year.
  */
final case class RateLacking(
    fund: String,
    year: Option[Int],
    currency: String,
    month: YearMonth,
    rows: Int
):

  /** Whether the numbers of a `year` have such rows. */
  def isToldIn(year: Int, budget: Budget): Boolean =
    Unused.isToldIn(year, budget, Some(fund), this.year)

/** The expenses by budget line, and all that is to be told of the others.
  *
  * `spent` has a line's own rows, not those of the lines under it. `covered` has the days of each
  * table that has one, in the order of the tables: [[Spending]] tells by them from which day to
  * which a fund is known. `years` are those of all rows until today whose year is known, of a fund
  * that is not looked at by year those of their days. `uncounted` are the payments that are not
  * counted, equal ones once, and `withoutRate` has by such a year the money of the rows that lack
  * nothing but a rate, a refund negative; `ratesLacking` tells those rates. `ofTables` has the rows
  * of each table that is read by its name: a payment of two tables is a row of each. `gone` are the
  * pairs whose line is not in the budget, with rows or without, and `replaced` the names of the
  * tables that are left out, since another stands in their place. `zeroInFund` is by table how many
  * rows are counted by a rate, or as they are, though they have a 0 in the fund's currency beside
  * an amount. `maybeLostZero` has by table the numbers of the rows of
  * [[ExpenseNote.MaybeLostZero]].
  *
  * `payments` has how each payment of the tables is known again, with how many equal ones there are
  * in one table; where two tables have another number of them, both. `ofNoGrant` are in no other
  * sum here, and `choices` tells of those that count nowhere, `missed` being the funds and years of
  * their lines where no table has the payment. The parts of a divided payment count each as a row.
  * `maybeTwice` is by the fund and year of a line how many payments on lines may be counted twice,
  * since another table may have them too: those of [[repeated]] in two tables, each once.
  */
final case class PlacedExpenses(
    spent: Map[LineAt, Vector[Spent]],
    unused: Vector[Unused],
    ways: Vector[WrittenWay],
    covered: Vector[Covered],
    years: Set[Int],
    uncounted: Set[Uncounted],
    withoutRate: Map[Int, Vector[Money]],
    ratesLacking: Vector[RateLacking],
    ofTables: Map[String, RowsPlaced],
    repeated: Vector[Repeated],
    maybeTwice: Map[FundAt, Int],
    joined: Vector[Joined],
    gone: Vector[LinePair],
    replaced: Vector[String],
    zeroInFund: Map[String, Int],
    maybeLostZero: Map[String, Vector[Int]],
    payments: Map[PaymentId, Set[Int]],
    ofNoGrant: Vector[OfNoGrant],
    choices: ChoicesTold,
    missed: Set[FundAt]
) extends Unshown

object Expenses:

  /** Finds the budget line and the sum in the fund's currency of every row of the `tables`, as it
    * is known `today`.
    *
    *   - A person's choice for a payment comes first, with its fund and year.
    *   - A line is found by the `pairs`, which are each of one fund and year; else by a number, a
    *     name or both that exactly one line has. What fits two, or none, is asked about.
    *   - A sum is the row's own in the fund's currency, else its amount in that currency or by the
    *     `rates`.
    */
  def placed(
      tables: Vector[TableOfExpenses],
      budget: Budget,
      pairs: Vector[LinePair],
      choices: Vector[PaymentChoice],
      rates: Rates,
      today: LocalDate
  ): PlacedExpenses =
    ExpensePlacing(tables, budget, pairs, choices, rates, today).placed

  /** Every row of the `tables` with where [[placed]] has it, and what may help a person to put it
    * on a line. Its words are there only where the tables were read with them.
    */
  def payments(
      tables: Vector[TableOfExpenses],
      budget: Budget,
      files: SpendingFiles,
      today: LocalDate
  ): Vector[Payment] =
    ExpensePlacing(tables, budget, files.pairs, files.choices, files.rates, today)
      .payments(files.categories.getOrElse(Vector.empty))
