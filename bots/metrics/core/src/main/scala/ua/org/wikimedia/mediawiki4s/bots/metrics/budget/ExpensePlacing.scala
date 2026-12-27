package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import scala.annotation.tailrec

/** Does the work of [[Expenses.placed]]. */
private[budget] final class ExpensePlacing(
    tables: Vector[TableOfExpenses],
    budget: Budget,
    pairs: Vector[LinePair],
    rates: Rates,
    today: LocalDate
):

  import ExpensePlacing.*

  def placed: PlacedExpenses =
    val (replaced, read) = tables.partition(isReplaced)
    val rows = read.flatMap(table => table.rows.map(looked(table, _)))
    val spent = rows.flatMap(row => row.spent.toOption)
    PlacedExpenses(
      spent = spent.groupMap(_.line)(_.spent),
      unused = unused(rows),
      ways = ways(rows),
      until = until(rows),
      years = rows.filter(isPast).flatMap(anyYear).toSet,
      uncounted = rows.flatMap(uncounted).toSet,
      withoutRate = rows
        .filter(_.spent.left.exists(_ == UnusedReason.NoRate))
        .flatMap(row => anyYear(row).zip(row.money))
        .groupMap((year, _) => year)((_, money) => money),
      repeated = repeated(read.map(_.name), comparable(rows)),
      gone = pairs.filterNot(pair => lineKeys(LineAt(pair.fund, pair.year, pair.key))),
      replaced = replaced.map(_.name),
      zeroInFund = rows
        .filter(row => row.spent.isRight && hasZeroBeside(row.row))
        .groupMapReduce(_.table)(_ => 1)(_ + _),
      maybeLostZero = read
        .filter(_.isPlainText)
        .map(table => table.name -> rows.filter(_.table == table.name).filter(mayLackZero))
        .collect { case (name, of) if of.nonEmpty => name -> of.map(_.row.at) }
        .toMap
    )

  /** Whether another table stands in the place of this one, also by way of a third, and is not
    * itself said to be replaced by it.
    */
  private def isReplaced(table: TableOfExpenses): Boolean =
    val replacedByIt = replacedBy(table.name)
    tables.exists(other =>
      other.name != table.name && replacedBy(other.name)(table.name) && !replacedByIt(other.name)
    )

  private lazy val replacedBy: Map[String, Set[String]] =
    val direct = tables.map(table => table.name -> table.replaces).toMap
    @tailrec def all(found: Set[String]): Set[String] =
      val more = found ++ found.flatMap(direct.getOrElse(_, Set.empty))
      if more == found then found else all(more)
    direct.map((name, of) => name -> all(of))

  private val lineKeys: Set[LineAt] =
    budget.lines.filterNot(_.isTotal).map(line => LineAt(line.fund, line.year, line.key)).toSet

  private val byId: Map[String, Fund] = budget.funds.map(fund => fund.id -> fund).toMap

  /** The funds by names that one alone has. */
  private val byName: Map[String, Fund] =
    budget.funds.groupBy(fund => WrittenLine(fund.name).key).collect { case (name, Vector(one)) =>
      name -> one
    }

  private val finders: Map[Place, LineFinder] =
    val lines = budget.lines.groupBy(line => Place(line.fund, line.year))
    val paired = pairs.groupBy(pair => Place(pair.fund, pair.year))
    (lines.keySet ++ paired.keySet)
      .map(place =>
        place -> LineFinder(
          lines.getOrElse(place, Vector.empty),
          paired
            .getOrElse(place, Vector.empty)
            .map(pair => WrittenLine(pair.written).key -> pair.key)
            .toMap
        )
      )
      .toMap

  private def finder(place: Place): LineFinder = finders.getOrElse(place, NoLines)

  /** Whether the row is counted on a line though a spreadsheet may have made its number of that of
    * another.
    */
  private def mayLackZero(row: Looked): Boolean =
    row.spent.exists(of => finder(Place(of.line.fund, of.line.year)).mayLackZero(row.way))

  private val written: Map[(String, LineCell), WrittenLine] =
    tables
      .flatMap(_.rows.map(row => (row.written, row.as)))
      .distinct
      .map((text, as) => (text, as) -> new WrittenLine(text, as))
      .toMap

  private def looked(table: TableOfExpenses, row: ExpenseRow): Looked =
    val fund = fundOf(table, row)
    val year = fund.filter(_.byYear).flatMap(_ => yearOf(row))
    val own = ownMoney(table, row)
    val way = written((row.written, row.as))
    val spent = for
      of <- fund.toRight(UnusedReason.NoFund)
      day <- dayOf(row, of)
      place <- placeOf(of, year)
      key <- keyOf(place, way)
      sum <- sumOf(table, row, of, day)
    yield OfLine(
      LineAt(of.id, place.year, key),
      Spent(table.name, row.at, day, sum, own)
    )
    val money = own.orElse(
      row.inFund.known.zip(fund).map((sum, of) => Money(sum, of.currency))
    )
    Looked(table.name, row, fund, year, way, money, spent)

  private def fundOf(table: TableOfExpenses, row: ExpenseRow): Option[Fund] = row.fund match
    case Told.Is(name)               => byId.get(name).orElse(byName.get(WrittenLine(name).key))
    case Told.Unknown(_)             => None
    case Told.NotChosen | Told.Empty => table.fund.flatMap(byId.get)

  private def yearOf(row: ExpenseRow): Option[Int] = row.year match
    case Told.Is(year)               => Some(year)
    case Told.Unknown(_)             => None
    case Told.NotChosen | Told.Empty => row.date.map(_.getYear)

  private def dayOf(row: ExpenseRow, fund: Fund): Either[UnusedReason, LocalDate] =
    for
      day <- row.date.toRight(UnusedReason.NoDate)
      _ <- Either.cond(!day.isAfter(today), (), UnusedReason.InFuture)
      isInside = !day.isBefore(fund.first) && !day.isAfter(fund.last)
      _ <- Either.cond(isInside, (), UnusedReason.OutsideFund)
    yield day

  private def placeOf(
      fund: Fund,
      year: Option[Int]
  ): Either[UnusedReason, Place] =
    if !fund.byYear then Right(Place(fund.id, None))
    else
      year
        .toRight(UnusedReason.NoYear)
        .filterOrElse(fund.hasDayIn, UnusedReason.OutsideFund)
        .map(of => Place(fund.id, Some(of)))

  private def keyOf(place: Place, way: WrittenLine): Either[UnusedReason, LineKey] =
    if way.isNothing then Left(UnusedReason.NoLine)
    else
      finder(place).find(way) match
        case FoundLine.At(key)  => Right(key)
        case FoundLine.Gone     => Left(UnusedReason.LineGone)
        case FoundLine.LostZero => Left(UnusedReason.LostZero)
        case FoundLine.Unknown  => Left(UnusedReason.UnknownLine)

  /** The row's sum in the fund's currency. A 0 beside an amount is none, and told. */
  private def sumOf(
      table: TableOfExpenses,
      row: ExpenseRow,
      fund: Fund,
      day: LocalDate
  ): Either[UnusedReason, BigDecimal] =
    val inFund = row.inFund.known.filterNot(_ => hasZeroBeside(row))
    def converted: Either[UnusedReason, BigDecimal] =
      for
        amount <- row.amount.toRight(UnusedReason.NoAmount)
        currency <- currencyOf(table, row).toRight(UnusedReason.NoCurrency)
        sum <- rates
          .convert(amount, currency, fund.currency, day)
          .toRight(UnusedReason.NoRate)
      yield sum
    if isUnknown(row.inFund) then Left(UnusedReason.NoAmount)
    else if isUnknown(row.currency) && currencyOf(table, row).isEmpty then
      Left(UnusedReason.NoCurrency)
    else inFund.fold(converted)(Right(_))

  private def ownMoney(table: TableOfExpenses, row: ExpenseRow): Option[Money] =
    row.amount.zip(currencyOf(table, row)).map(Money(_, _))

  private def currencyOf(table: TableOfExpenses, row: ExpenseRow): Option[String] =
    row.currency match
      case Told.Is(code)               => Some(code)
      case Told.NotChosen | Told.Empty => table.currency
      case Told.Unknown(seen)          => table.currency.filter(ExpenseMoney.isPerhaps(seen, _))

  private def isUnknown(told: Told[?]): Boolean = told match
    case Told.Unknown(_) => true
    case _               => false

  private def unused(rows: Vector[Looked]): Vector[Unused] =
    inOrder(rows.flatMap(row => row.spent.left.toOption.map(_ -> row))) { (reason, row) =>
      (row.fund.map(_.id), row.year, reason)
    }.map { case ((fund, year, reason), same) =>
      val (received, paid) = same.map((_, row) => row).partition(_.isReceived)
      Unused(
        fund,
        year,
        reason,
        Tally.of(paid.map(_.money)),
        Tally.of(received.map(_.money.map(of => of.copy(amount = -of.amount))))
      )
    }

  /** The ways of the rows whose line is not known, or gone. */
  private def ways(rows: Vector[Looked]): Vector[WrittenWay] =
    val asked = for
      row <- rows
      if row.spent.left.exists(Asked)
      fund <- row.fund
      day <- row.row.date
    yield (Place(fund.id, row.year), row, day)
    val all = inOrder(asked) { (place, row, _) =>
      // The same number as a text is another way where it may have lost a zero.
      (place, row.way.key, row.way.day, row.spent.left.toOption.contains(UnusedReason.LostZero))
    }
    val looked = all.zipWithIndex
      .sortBy { case ((_, same), _) => -same.size }
      .take(MostLookedFor)
      .map((_, at) => at)
      .toSet
    all.zipWithIndex.flatMap { case (((place, _, _, _), same), at) =>
      same.headOption.map { (_, first, _) =>
        val days = same.map((_, _, day) => day)
        val changed = finder(place).changed(first.way, days.min.getYear)
        WrittenWay(
          place.fund,
          place.year,
          first.row.written,
          Tally.of(same.map((_, row, _) => row.money)),
          days.min,
          days.max,
          changed,
          Option.when(looked(at))(finder(place).likely(first.way, changed))
        )
      }
    }

  /** The rows that have a fund, a day and money, as they are compared with others. */
  private def comparable(rows: Vector[Looked]): Vector[Comparable] =
    for
      row <- rows
      fund <- row.fund
      day <- row.row.date
      money <- row.money
      line = row.spent.fold(_ => Left(row.year, row.way.key), of => Right(of.line))
    yield Comparable(row.table, Compared(fund.id, day, money, line))

  private def isPast(row: Looked): Boolean = row.row.date.exists(!_.isAfter(today))

  /** The budget year of a row; where its fund is not known, the one that it would have. */
  private def budgetYear(row: Looked): Option[Int] =
    if row.fund.isEmpty then yearOf(row.row) else row.year

  /** That year, or else that of the row's day. */
  private def anyYear(row: Looked): Option[Int] =
    budgetYear(row).orElse(row.row.date.map(_.getYear))

  private def uncounted(row: Looked): Option[Uncounted] =
    row.spent.left.toOption
      .filterNot(_ => row.isReceived)
      .map(Uncounted(row.fund.map(_.id), budgetYear(row), row.row.date, _))

  /** A row whose budget year is not known tells nothing of any. */
  private def until(rows: Vector[Looked]): Map[FundAt, LocalDate] =
    val days = for
      row <- rows.filter(isPast)
      fund <- row.fund
      if row.year.isDefined || !fund.byYear
      day <- row.row.date
    yield FundAt(fund.id, row.year) -> day
    days.groupMapReduce((of, _) => of)((_, day) => day)((one, other) =>
      if one.isAfter(other) then one else other
    )

private[budget] object ExpensePlacing:

  private val Asked = Set(UnusedReason.LostZero, UnusedReason.UnknownLine, UnusedReason.LineGone)

  /** The ways with most rows, for which likely lines are looked for. More of them are no ways to
    * write lines, but a wrong column.
    */
  private val MostLookedFor = 500

  private val NoLines = LineFinder(Vector.empty, Map.empty)

  /** The lines of a fund, or of one of its years. */
  private final case class Place(fund: String, year: Option[Int])

  private final case class OfLine(line: LineAt, spent: Spent)

  /** What equal rows have in common: the `line` that was found, or the year and what is written. */
  private final case class Compared(
      fund: String,
      day: LocalDate,
      money: Money,
      line: Either[(Option[Int], String), LineAt]
  )

  private final case class Comparable(table: String, by: Compared)

  /** Whether the row has a sum of 0 in the fund's currency beside an amount that is none. */
  private def hasZeroBeside(row: ExpenseRow): Boolean =
    row.inFund.known.exists(_.signum == 0) && row.amount.exists(_.signum != 0)

  /** A row with all that is known of it: its `money` as it was paid, else in the fund's currency,
    * and what is `spent`, or why nothing is.
    */
  private final case class Looked(
      table: String,
      row: ExpenseRow,
      fund: Option[Fund],
      year: Option[Int],
      way: WrittenLine,
      money: Option[Money],
      spent: Either[UnusedReason, OfLine]
  ):
    def isReceived: Boolean = row.amount
      .filter(_.signum != 0)
      .orElse(row.inFund.known)
      .exists(_.signum < 0)

  /** Those of one key together, in the order in which the keys come first. */
  private def inOrder[A, K](all: Vector[A])(key: A => K): Vector[(K, Vector[A])] =
    val same = all.groupBy(key)
    all.map(key).distinct.map(of => of -> same(of))

  /** The rows that are equal in two of the `tables`, or stand again in one. */
  private def repeated(tables: Vector[String], rows: Vector[Comparable]): Vector[Repeated] =
    val places = tables.zipWithIndex.toMap
    val found = for
      (of, same) <- rows.groupBy(_.by).toVector
      if same.sizeIs > 1
      counts = same.groupMapReduce(_.table)(_ => 1)(_ + _).toVector
      (table, number) <- counts
      (other, others) <- counts
      if places(table) <= places(other)
      equal = if table == other then number - 1 else number.min(others)
      if equal > 0
    yield Repeated(of.fund, table, other, of.line.isRight, equal)
    found
      .groupBy(_.copy(rows = 0))
      .toVector
      .map((of, same) => of.copy(rows = same.map(_.rows).sum))
      .sortBy(of => (places(of.table), places(of.other), !of.areCounted, of.fund))
