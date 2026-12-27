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
      repeated = repeated(read.map(_.name), spent),
      gone = pairs.filterNot(pair => lineKeys(LineAt(pair.fund, pair.year, pair.key))),
      replaced = replaced.map(_.name)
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

  private val written: Map[String, WrittenLine] =
    tables.flatMap(_.rows.map(_.written)).distinct.map(text => text -> WrittenLine(text)).toMap

  private def looked(table: TableOfExpenses, row: ExpenseRow): Looked =
    val fund = fundOf(table, row)
    val year = fund.filter(_.byYear).flatMap(_ => yearOf(row))
    val own = ownMoney(table, row)
    val way = written(row.written)
    val spent = for
      of <- fund.toRight(UnusedReason.NoFund)
      day <- dayOf(row, of)
      place <- placeOf(of, year)
      key <- keyOf(place, way)
      sum <- sumOf(table, row, of, day)
    yield OfLine(
      LineAt(of.id, place.year, key),
      Spent(table.name, row.at, day, sum, own),
      own.getOrElse(Money(sum, of.currency))
    )
    val money = own.orElse(
      row.inFund.known.zip(fund).map((sum, of) => Money(sum, of.currency))
    )
    Looked(row, fund, year, way, money, spent)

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
        case FoundLine.At(key) => Right(key)
        case FoundLine.Gone    => Left(UnusedReason.LineGone)
        case FoundLine.Unknown => Left(UnusedReason.UnknownLine)

  /** The row's sum in the fund's currency. One of nothing beside an amount is none. */
  private def sumOf(
      table: TableOfExpenses,
      row: ExpenseRow,
      fund: Fund,
      day: LocalDate
  ): Either[UnusedReason, BigDecimal] =
    val hasAmount = row.amount.exists(_.signum != 0)
    val inFund = row.inFund.known.filterNot(_.signum == 0 && hasAmount)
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
    inOrder(asked)((place, row, _) => (place, row.way.key)).flatMap { case ((place, _), same) =>
      same.headOption.map { (_, first, _) =>
        val days = same.map((_, _, day) => day)
        WrittenWay(
          place.fund,
          place.year,
          first.row.written,
          Tally.of(same.map((_, row, _) => row.money)),
          days.min,
          days.max,
          finder(place).likely(first.way)
        )
      }
    }

  private def until(rows: Vector[Looked]): Map[String, LocalDate] =
    rows
      .flatMap(row => row.fund.map(_.id).zip(row.row.date.filterNot(_.isAfter(today))))
      .groupMapReduce((fund, _) => fund)((_, day) => day)((one, other) =>
        if one.isAfter(other) then one else other
      )

private[budget] object ExpensePlacing:

  private val Asked = Set(UnusedReason.UnknownLine, UnusedReason.LineGone)

  private val NoLines = LineFinder(Vector.empty, Map.empty)

  /** The lines of a fund, or of one of its years. */
  private final case class Place(fund: String, year: Option[Int])

  /** An expense of a `line`, with the money by which it is compared with others. */
  private final case class OfLine(line: LineAt, spent: Spent, money: Money)

  /** A row with all that is known of it: its `money` as it was paid, else in the fund's currency,
    * and what is `spent`, or why nothing is.
    */
  private final case class Looked(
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
  private def repeated(tables: Vector[String], spent: Vector[OfLine]): Vector[Repeated] =
    val places = tables.zipWithIndex.toMap
    val found = for
      (of, same) <- spent.groupBy(one => (one.line, one.spent.date, one.money)).toVector
      if same.sizeIs > 1
      (line, _, _) = of
      counts = same.groupMapReduce(_.spent.table)(_ => 1)(_ + _).toVector
      (table, rows) <- counts
      (other, others) <- counts
      if places(table) <= places(other)
      equal = if table == other then rows - 1 else rows.min(others)
      if equal > 0
    yield Repeated(line.fund, table, other, equal)
    found
      .groupMapReduce(of => (of.fund, of.table, of.other))(_.rows)(_ + _)
      .toVector
      .map { case ((fund, table, other), rows) => Repeated(fund, table, other, rows) }
      .sortBy(of => (places(of.table), places(of.other), of.fund))
