package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

/** A table that a person chose, with no rows where it was not `isRead`. It `hasFunds` where a
  * column of it tells the fund, so that its rows may be of any.
  */
final case class ChosenTable(table: TableOfExpenses, isRead: Boolean, hasFunds: Boolean)
    extends Unshown

/** All that was spent of every fund in a year, in the local money that it was paid in: the `sum` of
  * the rows that have such an amount, each as the accounting has it and never converted, so that
  * those that lack only a rate are in it too. It is `None` where there is no such row. `others` are
  * the rows paid in another currency, or known in the fund's alone. The `currency` is `None` where
  * neither the rates nor the tables tell which money is the local one, and then every row is among
  * the others. `isAtLeast` where other rows are not counted, or a table did not read.
  */
final case class AllSpent(
    currency: Option[String],
    sum: Option[BigDecimal],
    rows: Int,
    others: Tally,
    isAtLeast: Boolean
) extends Unshown

/** What is known `today` of the money spent. `local` is the local currency, and `read` and
  * `notRead` have the fund of each table that was read and of each that was not, `None` for one
  * that may be of any.
  */
final case class Spending(
    placed: PlacedExpenses,
    local: Option[String],
    read: Vector[Option[String]],
    notRead: Vector[Option[String]],
    today: LocalDate
) extends Unshown:

  /** The last day that the tables have of a fund and year, `None` where they have nothing of it:
    * then what was spent is not known, and not nothing.
    */
  def until(fund: String, year: Option[Int]): Option[LocalDate] =
    placed.until.get(FundAt(fund, year))

  /** Whether a table, read or not, may have expenses of the fund. */
  def hasTable(fund: String): Boolean = (read ++ notRead).exists(_.forall(_ == fund))

  /** Whether a table that did not read may have expenses of the fund. */
  def lacksTable(fund: String): Boolean = notRead.exists(_.forall(_ == fund))

  /** Whether payments that may be of a fund and year are not counted. What was received is none. */
  def lacksRows(fund: Fund, year: Option[Int]): Boolean =
    placed.uncounted.exists(_.mayBeOf(fund, year))

  /** What was spent in a `year`: the budget's for a fund that is looked at by year, and else that
    * of the day. `None` where no table has a row of it.
    */
  def all(year: Int, budget: Budget): Option[AllSpent] =
    val currencies = budget.funds.map(fund => fund.id -> fund.currency).toMap
    val rows = placed.spent.toVector.flatMap((at, rows) =>
      rows.filter(row => at.year.getOrElse(row.date.getYear) == year).map(at.fund -> _)
    )
    val inFund = rows.collect {
      case (fund, row) if row.own.isEmpty =>
        currencies.get(fund).map(Money(row.amount, _))
    }
    val paid = rows.flatMap((_, row) => row.own) ++ placed.withoutRate.getOrElse(year, Vector.empty)
    val (ofLocal, others) = paid.partition(of => local.contains(of.currency))
    Option.when(placed.years(year))(
      AllSpent(
        local,
        Option.when(ofLocal.nonEmpty)(ofLocal.map(_.amount).sum),
        ofLocal.size,
        Tally.of(others.map(Some(_)) ++ inFund),
        notRead.nonEmpty ||
          placed.uncounted.exists(of => of.reason != UnusedReason.NoRate && of.mayBeIn(year))
      )
    )

object Spending:

  /** Places the rows of the `tables` as [[Expenses.placed]] does. One that did not read still
    * stands in the place of those that it replaces, and one that is replaced is not missed.
    */
  def of(
      tables: Vector[ChosenTable],
      budget: Budget,
      files: SpendingFiles,
      today: LocalDate
  ): Spending =
    val placed =
      Expenses.placed(tables.map(_.table), budget, files.pairs, files.rates, today)
    val (read, notRead) =
      tables.filterNot(of => placed.replaced.contains(of.table.name)).partition(_.isRead)
    def fundOf(of: ChosenTable) = of.table.fund.filterNot(_ => of.hasFunds)
    Spending(
      placed,
      localOf(files.rates, tables),
      read.map(fundOf),
      notRead.map(fundOf),
      today
    )

  /** The one local money of the rates, or else the one currency of the tables. */
  private def localOf(rates: Rates, tables: Vector[ChosenTable]): Option[String] =
    def only(all: Vector[String]) = Option.when(all.distinct.sizeIs == 1)(all.head)
    only(rates.all.map(_.local)).orElse(only(tables.flatMap(_.table.currency)))
