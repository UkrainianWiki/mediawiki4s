package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

/** A table that a person chose, with no rows where it was not `isRead`. It `hasFunds` where a
  * column of it tells the fund, so that its rows may be of any.
  */
final case class ChosenTable(table: TableOfExpenses, isRead: Boolean, hasFunds: Boolean)
    extends Unshown

/** All that was spent of every fund in a year, in the local money that it was paid in: the `sum` of
  * the rows that have such an amount, each as the accounting has it and never converted. `others`
  * are the rows paid in another currency, or known in the fund's alone. The `currency` is `None`
  * where neither the rates nor the tables tell which money is the local one, and then every row is
  * among the others. `isAtLeast` where rows are not counted, or a table did not read.
  */
final case class AllSpent(
    currency: Option[String],
    sum: BigDecimal,
    rows: Int,
    others: Tally,
    isAtLeast: Boolean
) extends Unshown

/** What is known `today` of the money spent. `local` is the local currency, `isAnyRead` whether
  * there is a table that was read, `funds` those that such tables are of, and `notRead` the fund of
  * each table that did not read, `None` for one that may be of any.
  */
final case class Spending(
    placed: PlacedExpenses,
    local: Option[String],
    isAnyRead: Boolean,
    funds: Set[String],
    notRead: Vector[Option[String]],
    today: LocalDate
) extends Unshown:

  /** Whether anything is known of what this fund spent, be it nothing. */
  def isKnownOf(fund: String): Boolean = funds(fund)

  /** Whether a table that did not read may have expenses of the fund. */
  def lacksTable(fund: String): Boolean = notRead.exists(_.forall(_ == fund))

  /** Whether payments of a fund and year are not counted. What was received is none, and one whose
    * fund is not known is told apart from every fund.
    */
  def lacksRows(fund: String, year: Option[Int]): Boolean =
    placed.unused.exists(of =>
      of.fund.contains(fund) && Spending.isIn(of.year, year) && of.paid.rows > 0
    )

  /** What was spent in a `year`: the budget's for a fund that is looked at by year, and else that
    * of the day. `None` where no table was read.
    */
  def all(year: Int, budget: Budget): Option[AllSpent] =
    val currencies = budget.funds.map(fund => fund.id -> fund.currency).toMap
    val rows = placed.spent.toVector.flatMap((at, rows) =>
      rows.filter(row => at.year.getOrElse(row.date.getYear) == year).map(at.fund -> _)
    )
    val (ofLocal, others) =
      rows.partition((_, row) => row.own.map(_.currency).exists(local.contains))
    Option.when(isAnyRead)(
      AllSpent(
        local,
        ofLocal.flatMap((_, row) => row.own).map(_.amount).sum,
        ofLocal.size,
        Tally.of(
          others.map((fund, row) => row.own.orElse(currencies.get(fund).map(Money(row.amount, _))))
        ),
        notRead.nonEmpty ||
          placed.unused.exists(of => Spending.isIn(of.year, Some(year)) && of.paid.rows > 0)
      )
    )

object Spending:

  /** Whether rows of a year, which may not be known, may be in `year`. */
  private def isIn(of: Option[Int], year: Option[Int]): Boolean = of.isEmpty || of == year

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
    val ofRows = placed.until.keySet ++ placed.spent.keySet.map(_.fund) ++
      placed.unused.flatMap(_.fund)
    Spending(
      placed,
      localOf(files.rates, tables),
      read.nonEmpty,
      ofRows ++ read.flatMap(_.table.fund),
      notRead.map(of => of.table.fund.filterNot(_ => of.hasFunds)),
      today
    )

  /** The one local money of the rates, or else the one currency of the tables. */
  private def localOf(rates: Rates, tables: Vector[ChosenTable]): Option[String] =
    def only(all: Vector[String]) = Option.when(all.distinct.sizeIs == 1)(all.head)
    only(rates.all.map(_.local)).orElse(only(tables.flatMap(_.table.currency)))
