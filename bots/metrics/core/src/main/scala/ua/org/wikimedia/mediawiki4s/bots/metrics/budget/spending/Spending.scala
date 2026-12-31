package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.{LocalDate, Month, YearMonth}

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{Budget, Fund, Money, Rates, Tally}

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
  * the others. `missing` are the ids of the funds that have a line in the year, with a sum
  * requested or granted, and of which no table tells anything. `isAtLeast` where there is such a
  * fund, other rows are not counted, a table did not read, or the tables that tell of a fund begin
  * after its first month in the year, or end before its last one there once that is over.
  */
final case class AllSpent(
    currency: Option[String],
    sum: Option[BigDecimal],
    rows: Int,
    others: Tally,
    missing: Vector[String],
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
  * that may be of any. `byColumn` are the names of the tables in which a column tells the fund, and
  * which name lines: a bank's statement is no part of an accounting.
  *
  * A table tells of a fund and year only by a payment of them: the budget year for a fund that is
  * looked at by year, and else that of the day. The fund's own tables do, whose rows are of it by
  * what they or their table tell, and a table of other funds by evidence, which is a payment that a
  * person put from it on a line of the fund, where no table of the fund's own that tells of the
  * year has a day in it. The tables with a column for the fund are one accounting: where one has a
  * row of the fund all are its own, and where one tells of a year all do, since one without a
  * payment says that nothing was spent in its days. Where no table tells of the year, the fund's
  * own tables tell that it is missing. By these alone the fund is known [[since]] a day and
  * [[until]] one, and what was spent is only the least where they begin after the first month; in
  * the sums of all funds also where they end before the last one of a year that is over, and for a
  * fund that has a line in the year of which no table has a payment.
  */
final case class Spending(
    placed: PlacedExpenses,
    local: Option[String],
    read: Vector[Option[String]],
    notRead: Vector[Option[String]],
    byColumn: Set[String],
    today: LocalDate
) extends Unshown:

  /** The last day of a payment of a fund and year in the tables that tell of it: in one that begins
    * after the year's last day only where no other has one. `None` where they have nothing of it:
    * then what was spent is not known, and not nothing.
    */
  def until(fund: Fund, year: Option[Int]): Option[LocalDate] =
    val (later, inTime) =
      telling(fund, year).partition(_.first.isAfter(Spending.lastDay(fund, year)))
    def paid(tables: Vector[Covered]) = tables
      .flatMap(of => of.own.toVector ++ of.put)
      .collect { case (at, day) if isOf(fund, year)(at) => day }
      .maxOption
    paid(inTime).orElse(paid(later))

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

  /** Whether the tables that tell of a fund and begin by its last day, in the `year` where one is
    * given, end before its last month there.
    */
  def endEarly(fund: Fund, year: Option[Int]): Boolean =
    val last = Spending.lastDay(fund, year)
    telling(fund, year)
      .filterNot(_.first.isAfter(last))
      .map(_.last)
      .maxOption
      .exists(isMonthAfter(last, _))

  /** Whether a payment is of the fund, and of the `year` where one is given. */
  private def isOf(fund: Fund, year: Option[Int])(at: PaidIn): Boolean =
    at.fund == fund.id && year.forall(_ == at.year)

  /** The tables that tell of a fund, in the `year` where one is given, as [[Spending]] says. */
  private def telling(fund: Fund, year: Option[Int]): Vector[Covered] =
    val (first, last) = (Spending.firstDay(fund, year), Spending.lastDay(fund, year))
    val accounting = placed.covered.filter(of => byColumn(of.table)).flatMap(_.own.keys)
    // What a table has of its own; one of the accounting has all that the accounting has.
    def paid(of: Covered) = if byColumn(of.table) then accounting else of.own.keys.toVector
    val (ofYear, others) = placed.covered.partition(paid(_).exists(isOf(fund, year)))
    val hasOwn = ofYear.exists(of => !of.last.isBefore(first) && !of.first.isAfter(last))
    val told =
      if hasOwn then ofYear else ofYear ++ others.filter(_.put.keys.exists(isOf(fund, year)))
    if told.nonEmpty then told else others.filter(paid(_).exists(_.fund == fund.id))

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
    val missing = budget.funds.filter(isMissing(_, year, budget)).map(_.id)
    Option.when(placed.years(year))(
      AllSpent(
        local,
        Option.when(ofLocal.nonEmpty)(ofLocal.map(_.amount).sum),
        ofLocal.size,
        Tally.of(others.map(Some(_)) ++ inFund),
        missing,
        missing.nonEmpty || notRead.nonEmpty ||
          budget.funds.exists(of => of.hasDayIn(year) && lacksDays(of, year)) ||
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
        budget.funds.exists(of =>
          of.currency == currency && (isAtLeast(of, year) || isMissing(of, year, budget))
        )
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
    from(fund, Some(year)).exists(isMonthAfter(_, first)) ||
    last.isBefore(today) && endEarly(fund, Some(year))

  /** Whether a fund has a line in the `year`, with a sum requested or granted, and no table tells
    * anything of it there: none has a payment of the year, and none of the accounting that has the
    * fund a day in it.
    */
  private def isMissing(fund: Fund, year: Int, budget: Budget): Boolean =
    val own = Option.when(fund.byYear)(year)
    val (first, last) = (Spending.firstDay(fund, Some(year)), Spending.lastDay(fund, Some(year)))
    val isTold = telling(fund, Some(year)).exists(of =>
      (of.own.keys ++ of.put.keys).exists(isOf(fund, Some(year))) ||
        byColumn(of.table) && !of.last.isBefore(first) && !of.first.isAfter(last)
    )
    fund.hasDayIn(year) && !isTold && budget.lines.exists(line =>
      line.fund == fund.id && line.year == own &&
        (line.requested.isDefined || line.granted.isDefined)
    )

object Spending:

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
    Spending(
      placed,
      localOf(files.rates, tables),
      read.map(fundOf),
      notRead.map(fundOf),
      tables.filter(of => of.hasFunds && of.table.namesLines).map(_.table.name).toSet,
      today
    )

  /** The one local money of the rates, or else the one currency of the tables. */
  private def localOf(rates: Rates, tables: Vector[ChosenTable]): Option[String] =
    def only(all: Vector[String]) = Option.when(all.distinct.sizeIs == 1)(all.head)
    only(rates.all.map(_.local)).orElse(only(tables.flatMap(_.table.currency)))
