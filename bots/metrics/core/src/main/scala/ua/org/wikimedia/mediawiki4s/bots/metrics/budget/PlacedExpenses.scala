package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

/** The rows read of one table, with what a person said of it. No two tables have one `name`.
  *
  * `fund` is the id of its fund, and `currency` its own, each for the rows that do not tell
  * another. `replaces` are the names of the tables in whose place it stands.
  */
final case class TableOfExpenses(
    name: String,
    fund: Option[String],
    currency: Option[String],
    replaces: Set[String],
    rows: Vector[ExpenseRow]
) extends Unshown

/** A line of the budget among those of all funds and years. */
final case class LineAt(fund: String, year: Option[Int], key: LineKey)

/** An expense of a line, by its table and its row there. The `amount` is in the fund's currency, a
  * refund negative; `own` is the row's money as it was paid, `None` where only the amount in the
  * fund's currency is known.
  */
final case class Spent(
    table: String,
    at: Int,
    date: LocalDate,
    amount: BigDecimal,
    own: Option[Money]
) extends Unshown

/** Why a row is not counted, the first of these that holds. */
enum UnusedReason:

  /** Neither the row nor its table tells a fund that is there. */
  case NoFund
  case NoDate

  /** Its day is after today. */
  case InFuture

  /** Its day, or its budget year, is none of the fund's. */
  case OutsideFund

  /** Something else stands in the place of its budget year. */
  case NoYear

  /** The table names no line. */
  case NoLine

  /** What is written fits no line for certain: one of the [[PlacedExpenses.ways]]. */
  case UnknownLine

  /** What is written was paired with a line that is there no more: one of [[PlacedExpenses.gone]].
    */
  case LineGone

  /** It has no amount, or one that could not be read. */
  case NoAmount

  /** Something is there that does not tell its currency for certain, or nobody told the table's. */
  case NoCurrency
  case NoRate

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
)

/** A way in which the accounting names a line that is not known, `written` as in its first row.
  * Refunds lower the sums of its `rows`. `likely` are three lines at most, the best first, for a
  * person to choose from.
  */
final case class WrittenWay(
    fund: String,
    year: Option[Int],
    written: String,
    rows: Tally,
    first: LocalDate,
    last: LocalDate,
    likely: Vector[LineKey]
) extends Unshown

/** How many `rows` of a fund are equal in date, money and line in two tables, or stand again in one
  * table, where both names are the same. All of them are counted.
  */
final case class Repeated(fund: String, table: String, other: String, rows: Int)

/** The expenses by budget line, and all that is to be told of the others.
  *
  * `spent` has a line's own rows, not those of the lines under it. `until` is the last day by fund
  * that any of its rows has, counted or not, days after today left out. `gone` are the pairs whose
  * line is not in the budget, with rows or without, and `replaced` the names of the tables that are
  * left out, since another stands in their place.
  */
final case class PlacedExpenses(
    spent: Map[LineAt, Vector[Spent]],
    unused: Vector[Unused],
    ways: Vector[WrittenWay],
    until: Map[String, LocalDate],
    repeated: Vector[Repeated],
    gone: Vector[LinePair],
    replaced: Vector[String]
) extends Unshown

object Expenses:

  /** Finds the budget line and the sum in the fund's currency of every row of the `tables`, as it
    * is known `today`.
    *
    *   - A line is found by the `pairs`, which are each of one fund and year; else by a number, a
    *     name or both that exactly one line has. What fits two, or none, is asked about.
    *   - A sum is the row's own in the fund's currency, else its amount in that currency or by the
    *     `rates`.
    */
  def placed(
      tables: Vector[TableOfExpenses],
      budget: Budget,
      pairs: Vector[LinePair],
      rates: Rates,
      today: LocalDate
  ): PlacedExpenses =
    ExpensePlacing(tables, budget, pairs, rates, today).placed
