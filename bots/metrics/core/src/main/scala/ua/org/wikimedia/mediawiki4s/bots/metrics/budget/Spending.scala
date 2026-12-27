package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.{LocalDate, Month, YearMonth}

/** A table that a person chose, with no rows where it was not `isRead`. It `hasFunds` where a
  * column of it tells the fund, so that its rows may be of any; so may those of a table that names
  * no lines.
  */
final case class ChosenTable(table: TableOfExpenses, isRead: Boolean, hasFunds: Boolean)
    extends Unshown

/** All that was spent of every fund in a year, in the local money that it was paid in: the `sum` of
  * the rows that have such an amount, each as the accounting has it and never converted, so that
  * those that lack only a rate are in it too. It is `None` where there is no such row. `others` are
  * the rows paid in another currency, or known in the fund's alone. The `currency` is `None` where
  * neither the rates nor the tables tell which money is the local one, and then every row is among
  * the others. `isAtLeast` where other rows are not counted, a table did not read, or the tables
  * that tell of a fund begin after its first month in the year, or end before its last one there
  * once that is over.
  */
final case class AllSpent(
    currency: Option[String],
    sum: Option[BigDecimal],
    rows: Int,
    others: Tally,
    isAtLeast: Boolean
) extends Unshown

/** What was spent of all funds of one `currency` in a year, by category; the `funds` are the ids of
  * those that have a payment there. It `isAtLeast` this where more may have been spent of a fund of
  * the currency than the tables tell, as [[AllSpent]] is.
  */
final case class CategoryTotals(
    currency: String,
    funds: Vector[String],
    sums: Vector[CategorySum],
    isAtLeast: Boolean
)

/** What is known `today` of the money spent. `local` is the local currency, and `read` and
  * `notRead` have the fund of each table that was read and of each that was not, `None` for one
  * that may be of any.
  *
  * From which day to which the spending of a fund is known, in a year where it is looked at by
  * year, the tables tell that have a payment of it: its own, whose rows are of the fund by what
  * they or their table tell, and a table of other funds only by evidence, which is a payment that a
  * person put from it on a line of that fund and year, and only where no table of the fund's own
  * that has a payment of that year has a day in it. By these alone it is known [[since]] a day and
  * [[until]] one, and what was spent is only the least where they begin after the first month; in
  * the sum of all funds also where they end before the last one of a year that is over.
  */
final case class Spending(
    placed: PlacedExpenses,
    local: Option[String],
    read: Vector[Option[String]],
    notRead: Vector[Option[String]],
    today: LocalDate
) extends Unshown:

  /** The last day of a payment of a fund and year in the tables that tell of it, `None` where they
    * have nothing of it: then what was spent is not known, and not nothing.
    */
  def until(fund: Fund, year: Option[Int]): Option[LocalDate] =
    val at = Spending.at(fund, year)
    telling(fund, year).flatMap(of => of.own.get(at) ++ of.put.get(at)).maxOption

  /** The first day of a fund, in its `year` where it is looked at by year, that the tables cover
    * which tell of it: that of the fund's own beginning there where one has rows from before it,
    * and a day after its end where they all begin later, so that its beginning is not known. A
    * table that ends before that tells nothing. `None` where [[until]] is, or no table is left.
    */
  def since(fund: Fund, year: Option[Int]): Option[LocalDate] =
    until(fund, year).flatMap(_ => from(fund, year))

  /** Whether the tables of a fund begin after its first month, in its `year` where it is looked at
    * by year, so that what was spent before is not known. Not every month begins with a payment.
    */
  def beginLate(fund: Fund, year: Option[Int]): Boolean =
    since(fund, year).exists(isMonthAfter(_, Spending.firstDay(fund, year)))

  /** The tables that tell of the days of a fund, in the `year` where one is given: its own, and
    * those from which a person put a payment on a line of it, where none of its own that has a
    * payment of that year has a day there.
    */
  private def telling(fund: Fund, year: Option[Int]): Vector[Covered] =
    val at = Spending.at(fund, year)
    val (first, last) = (Spending.firstDay(fund, year), Spending.lastDay(fund, year))
    val hasOwn = placed.covered.exists(of =>
      of.own.contains(at) && !of.last.isBefore(first) && !of.first.isAfter(last)
    )
    placed.covered.filter(of =>
      of.own.keys.exists(_.fund == fund.id) || !hasOwn && of.put.contains(at)
    )

  private def from(fund: Fund, year: Option[Int]): Option[LocalDate] =
    val first = Spending.firstDay(fund, year)
    telling(fund, year)
      .filterNot(_.last.isBefore(first))
      .map(of => if of.first.isBefore(first) then first else of.first)
      .minOption

  private def isMonthAfter(day: LocalDate, other: LocalDate): Boolean =
    YearMonth.from(day).isAfter(YearMonth.from(other))

  /** Whether a table, read or not, may have expenses of a fund and year, or a person put some of
    * them there.
    */
  def hasTable(fund: Fund, year: Option[Int]): Boolean =
    (read ++ notRead).exists(_.forall(_ == fund.id)) ||
      until(fund, year).isDefined || placed.missed(FundAt(fund.id, year))

  /** Whether a table that did not read may have expenses of a fund and year: also one of another
    * fund, while no table has a payment that a person put there.
    */
  def lacksTable(fund: String, year: Option[Int]): Boolean =
    notRead.exists(_.forall(_ == fund)) ||
      notRead.nonEmpty && placed.missed(FundAt(fund, year))

  /** Whether payments that may be of a fund and year are not counted. What was received is none. */
  def lacksRows(fund: Fund, year: Option[Int]): Boolean =
    placed.uncounted.exists(_.mayBeOf(fund, year))

  /** What was spent in a `year`: the budget's for a fund that is looked at by year, and else that
    * of the day. `None` where no table has a row of it.
    */
  def all(year: Int, budget: Budget): Option[AllSpent] =
    val currencies = budget.funds.map(fund => fund.id -> fund.currency).toMap
    val rows = spentIn(year)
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
        notRead.nonEmpty || budget.funds.exists(of => of.hasDayIn(year) && lacksDays(of, year)) ||
          placed.uncounted.exists(of => of.reason != UnusedReason.NoRate && of.mayBeIn(year))
      )
    )

  /** What was spent in a `year`, as in [[all]], by category: each currency of the funds for itself.
    */
  def categories(year: Int, budget: Budget): Vector[CategoryTotals] =
    val rows = spentIn(year).groupMap((fund, _) => fund)((_, row) => row)
    val funds = budget.funds.filter(of => rows.contains(of.id))
    funds.map(_.currency).distinct.map { currency =>
      val same = funds.filter(_.currency == currency)
      CategoryTotals(
        currency,
        same.map(_.id),
        CategorySum.of(same.flatMap(of => rows.getOrElse(of.id, Vector.empty))),
        budget.funds.exists(of => of.currency == currency && isAtLeast(of, year))
      )
    }

  /** The rows of a `year`, each with its fund. */
  private def spentIn(year: Int): Vector[(String, Spent)] =
    placed.spent.toVector.flatMap((at, rows) =>
      rows.filter(row => at.year.getOrElse(row.date.getYear) == year).map(at.fund -> _)
    )

  /** Whether more may have been spent of a `fund` in a `year` than the tables tell. */
  private def isAtLeast(fund: Fund, year: Int): Boolean =
    val own = Option.when(fund.byYear)(year)
    fund.hasDayIn(year) && (lacksTable(fund.id, own) || lacksDays(fund, year) ||
      placed.uncounted.exists(of => of.mayBeOf(fund, own) && of.mayBeIn(year)))

  /** Whether the tables that tell of a fund begin after its first month in the `year`, also where
    * they have nothing of it there, or end before its last month there, once that is over.
    */
  private def lacksDays(fund: Fund, year: Int): Boolean =
    val (first, last) = (Spending.firstDay(fund, Some(year)), Spending.lastDay(fund, Some(year)))
    val ended = telling(fund, Some(year)).filterNot(_.first.isAfter(last)).map(_.last).maxOption
    from(fund, Some(year)).exists(isMonthAfter(_, first)) ||
    last.isBefore(today) && ended.exists(isMonthAfter(last, _))

object Spending:

  /** A fund with the budget `year`, which is none for one that is not looked at by year. */
  private def at(fund: Fund, year: Option[Int]): FundAt =
    FundAt(fund.id, year.filter(_ => fund.byYear))

  /** The fund's first day, in the `year` where one is given. */
  private def firstDay(fund: Fund, year: Option[Int]): LocalDate =
    year
      .map(LocalDate.of(_, Month.JANUARY, 1))
      .filter(_.isAfter(fund.first))
      .getOrElse(fund.first)

  /** The fund's last day, in the `year` where one is given. */
  private[budget] def lastDay(fund: Fund, year: Option[Int]): LocalDate =
    year
      .map(LocalDate.of(_, Month.DECEMBER, Month.DECEMBER.maxLength))
      .filter(_.isBefore(fund.last))
      .getOrElse(fund.last)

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
      Expenses.placed(tables.map(_.table), budget, files.pairs, files.choices, files.rates, today)
    val (read, notRead) =
      tables.filterNot(of => placed.replaced.contains(of.table.name)).partition(_.isRead)
    def fundOf(of: ChosenTable) =
      of.table.fund.filterNot(_ => of.hasFunds).filter(_ => of.table.namesLines)
    Spending(placed, localOf(files.rates, tables), read.map(fundOf), notRead.map(fundOf), today)

  /** The one local money of the rates, or else the one currency of the tables. */
  private def localOf(rates: Rates, tables: Vector[ChosenTable]): Option[String] =
    def only(all: Vector[String]) = Option.when(all.distinct.sizeIs == 1)(all.head)
    only(rates.all.map(_.local)).orElse(only(tables.flatMap(_.table.currency)))
