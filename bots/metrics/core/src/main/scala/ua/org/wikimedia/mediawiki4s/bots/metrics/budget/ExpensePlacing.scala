package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.{LocalDate, YearMonth}

import scala.annotation.tailrec

/** Does the work of [[Expenses.placed]] and [[Expenses.payments]]. */
private[budget] final class ExpensePlacing(
    tables: Vector[TableOfExpenses],
    budget: Budget,
    pairs: Vector[LinePair],
    choices: Vector[PaymentChoice],
    rates: Rates,
    today: LocalDate
):

  import ExpensePlacing.*

  def placed: PlacedExpenses =
    val parts = rows.flatMap(row => row.parts.map(row -> _))
    val numbers = rows
      .flatMap(_.paid)
      .groupMap(_.id)(_.nth.of)
      .map((id, all) => id -> all.toSet)
    PlacedExpenses(
      spent = parts
        .flatMap((_, part) => part.spent)
        .groupMap(_.line)(_.spent),
      unused = unused(parts),
      ways = ways(rows),
      until = until(rows),
      years = parts.filter((row, _) => isPast(row)).flatMap(anyYear).toSet,
      uncounted = parts.flatMap(uncounted).toSet,
      withoutRate = parts
        .filter((_, part) => part.reason.contains(UnusedReason.NoRate))
        .flatMap((row, part) => anyYear(row, part).zip(part.money))
        .groupMap((year, _) => year)((_, money) => money),
      ratesLacking = ratesLacking(parts),
      ofTables = ofTables,
      repeated = repeated(read.map(_.name), rows.flatMap(comparable)),
      gone = pairs.filterNot(pair => lineKeys(LineAt(pair.fund, pair.year, pair.key))),
      replaced = replaced.map(_.name),
      zeroInFund = rows
        .filter(row => row.isCounted && hasZeroBeside(row.row))
        .groupMapReduce(_.table)(_ => 1)(_ + _),
      maybeLostZero = read
        .filter(_.isPlainText)
        .map(table => table.name -> rows.filter(_.table == table.name).filter(mayLackZero))
        .collect { case (name, of) if of.nonEmpty => name -> of.map(_.row.at) }
        .toMap,
      payments = numbers,
      ofNoGrant = ofNoGrant(parts),
      choices = ChoicesTold(
        choices.count(one => !numbers.contains(one.payment.id)),
        choices.count(one => numbers.get(one.payment.id).exists(!_(one.payment.nth.of))),
        choices.count(_.parts.flatMap(_.line).exists(!lineKeys(_)))
      ),
      missed = choices
        .filterNot(one => numbers.get(one.payment.id).exists(_(one.payment.nth.of)))
        .flatMap(_.parts.flatMap(_.line))
        .map(line => FundAt(line.fund, line.year))
        .toSet
    )

  /** Every row of the tables as a person sees it who puts it on a line. */
  def payments: Vector[Payment] =
    val suggested = PaymentSuggestions(rows.flatMap(of => of.choice.map(of.row -> _)))
    rows.map { row =>
      val isOpen = row.choice.isEmpty && !row.isCounted && row.paid.isDefined
      Payment(
        row.table,
        row.row.at,
        row.row.date,
        row.money,
        row.paid,
        row.paid.fold(row.row.document)(_.id.document),
        row.row.words,
        row.row.written,
        row.parts.map(part => PlacedPart(part.place, part.money, part.fund.map(_.id), part.year)),
        row.choice,
        if isOpen then suggested.of(row.row).flatMap(inYearOf(row.row, _)).distinct
        else Vector.empty
      )
    }

  /** The same line in the budget year of the `row`, where it is there. */
  private def inYearOf(row: ExpenseRow, line: LineAt): Option[LineAt] =
    byId.get(line.fund).flatMap { fund =>
      val year = if fund.byYear then yearOf(row) else None
      Some(line.copy(year = year))
        .filter(of => lineKeys(of) && row.date.exists(dayOf(_, fund).isRight))
    }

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

  private lazy val (replaced, read) = tables.partition(isReplaced)

  /** The names of the tables that have no column for the line. */
  private val withoutLines: Set[String] = tables.filterNot(_.namesLines).map(_.name).toSet

  private val lineKeys: Set[LineAt] = budget.linesAt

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
    row.choice.isEmpty && row.parts
      .flatMap(_.spent)
      .exists(of => finder(Place(of.line.fund, of.line.year)).mayLackZero(row.way))

  private val written: Map[(String, LineCell), WrittenLine] =
    tables
      .flatMap(_.rows.map(row => (row.written, row.as)))
      .distinct
      .map((text, as) => (text, as) -> new WrittenLine(text, as))
      .toMap

  private val chosen: Map[NumberedPayment, PaymentChoice] =
    choices.map(one => one.payment -> one).toMap

  private lazy val rows: Vector[Looked] = read.flatMap { table =>
    val ids = table.rows.map(idOf(table, _))
    val number = ids.flatten.groupMapReduce(identity)(_ => 1)(_ + _)
    val before = ids
      .scanLeft(Map.empty[PaymentId, Int])((seen, id) =>
        id.fold(seen)(of => seen.updated(of, seen.getOrElse(of, 0) + 1))
      )
      .drop(1)
    table.rows
      .lazyZip(ids)
      .lazyZip(before)
      .map((row, id, seen) =>
        looked(table, row, id.map(of => NumberedPayment(of, Nth(seen(of), number(of)))))
      )
  }

  /** `None` for a row whose day or money is not known: nobody can choose for it. */
  private def idOf(table: TableOfExpenses, row: ExpenseRow): Option[PaymentId] =
    row.date
      .zip(moneyOf(table, row, fundOf(table, row)))
      .map((day, money) => PaymentId.of(day, money, row.document))

  /** As it was paid, else in the currency of its `fund`. */
  private def moneyOf(
      table: TableOfExpenses,
      row: ExpenseRow,
      fund: Option[Fund]
  ): Option[Money] =
    ownMoney(table, row).orElse(
      row.inFund.known.zip(fund).map((sum, of) => Money(sum, of.currency))
    )

  /** A person's choice comes before what is written. */
  private def looked(
      table: TableOfExpenses,
      row: ExpenseRow,
      paid: Option[NumberedPayment]
  ): Looked =
    val fund = fundOf(table, row)
    val year = fund.filter(_.byYear).flatMap(_ => yearOf(row))
    val way = written((row.written, row.as))
    val money = moneyOf(table, row, fund)
    val choice = paid.flatMap(chosen.get)
    val parts = choice.zip(money).fold(Vector(asWritten(table, row, fund, year, way, money))) {
      (of, whole) => of.parts.map(chosenPart(table, row, fund, whole, _))
    }
    Looked(table.name, row, fund, year, way, money, paid, choice, parts)

  private def asWritten(
      table: TableOfExpenses,
      row: ExpenseRow,
      fund: Option[Fund],
      year: Option[Int],
      way: WrittenLine,
      money: Option[Money]
  ): Part =
    val spent = for
      of <- fund.toRight(UnusedReason.NoFund)
      day <- dayIn(row, of)
      place <- placeOf(of, year)
      key <- keyOf(place, way)
      sum <- sumOf(table, row, of, day, fund)
    yield OfLine(
      LineAt(of.id, place.year, key),
      Spent(table.name, row.at, day, sum, ownMoney(table, row))
    )
    Part(fund, year, money, spent.fold(Outcome.Not(_), Outcome.On(_)))

  /** A part of a row whose money is `whole`, where a person put it. */
  private def chosenPart(
      table: TableOfExpenses,
      row: ExpenseRow,
      own: Option[Fund],
      whole: Money,
      part: PaymentPart
  ): Part =
    val money = Some(whole.copy(amount = part.amount))
    def share(sum: BigDecimal): BigDecimal =
      if part.amount == whole.amount then sum else sum * part.amount / whole.amount
    part.line.fold(Part(None, None, money, Outcome.OfNoGrant)) { line =>
      val fund = byId.get(line.fund)
      val spent = for
        of <- fund.toRight(UnusedReason.NoFund)
        day <- dayIn(row, of)
        _ <- Either.cond(lineKeys(line), (), UnusedReason.LineGone)
        sum <- sumOf(table, row, of, day, own)
      yield OfLine(
        line,
        Spent(
          table.name,
          row.at,
          day,
          share(sum),
          ownMoney(table, row).map(_.copy(amount = part.amount))
        )
      )
      Part(fund, line.year, money, spent.fold(Outcome.Not(_), Outcome.On(_)))
    }

  private def fundOf(table: TableOfExpenses, row: ExpenseRow): Option[Fund] = row.fund match
    case Told.Is(name)               => byId.get(name).orElse(byName.get(WrittenLine(name).key))
    case Told.Unknown(_)             => None
    case Told.NotChosen | Told.Empty => table.fund.flatMap(byId.get)

  private def yearOf(row: ExpenseRow): Option[Int] = row.year match
    case Told.Is(year)               => Some(year)
    case Told.Unknown(_)             => None
    case Told.NotChosen | Told.Empty => row.date.map(_.getYear)

  private def dayIn(row: ExpenseRow, fund: Fund): Either[UnusedReason, LocalDate] =
    row.date.toRight(UnusedReason.NoDate).flatMap(dayOf(_, fund))

  private def dayOf(day: LocalDate, fund: Fund): Either[UnusedReason, LocalDate] =
    for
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

  /** The row's sum in the currency of a `fund`. A 0 beside an amount is none, and told. What the
    * row has in the currency of its `own` fund is no sum of a fund with another.
    */
  private def sumOf(
      table: TableOfExpenses,
      row: ExpenseRow,
      fund: Fund,
      day: LocalDate,
      own: Option[Fund]
  ): Either[UnusedReason, BigDecimal] =
    val isInSame = own.exists(_.currency == fund.currency)
    val inFund = row.inFund.known.filter(_ => isInSame && !hasZeroBeside(row))
    def converted: Either[UnusedReason, BigDecimal] =
      for
        amount <- row.amount.toRight(UnusedReason.NoAmount)
        currency <- currencyOf(table, row).toRight(UnusedReason.NoCurrency)
        sum <- rates
          .convert(amount, currency, fund.currency, day)
          .toRight(UnusedReason.NoRate)
      yield sum
    if isInSame && isUnknown(row.inFund) then Left(UnusedReason.NoAmount)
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

  private def unused(parts: Vector[(Looked, Part)]): Vector[Unused] =
    val notCounted = parts.flatMap((row, part) => part.reason.map((_, row, part)))
    inOrder(notCounted)((reason, _, part) => (part.fund.map(_.id), part.year, reason)).map {
      case ((fund, year, reason), same) =>
        val (paid, received) = tallies(same.map((_, row, part) => (row, part)))
        Unused(fund, year, reason, paid, received)
    }

  /** What was paid, and what was received with positive sums. */
  private def tallies(parts: Vector[(Looked, Part)]): (Tally, Tally) =
    val (received, paid) = parts.partition((row, _) => row.isReceived)
    (
      Tally.of(paid.map((_, part) => part.money)),
      Tally.of(received.map((_, part) => part.money.map(of => of.copy(amount = -of.amount))))
    )

  private def ofNoGrant(parts: Vector[(Looked, Part)]): Vector[OfNoGrant] =
    val chosen = for
      (row, part) <- parts
      if part.outcome == Outcome.OfNoGrant
      day <- row.row.date
    yield (day.getYear, row, part)
    chosen
      .groupBy((year, _, _) => year)
      .toVector
      .sortBy((year, _) => year)
      .map { (year, same) =>
        val (paid, received) = tallies(same.map((_, row, part) => (row, part)))
        OfNoGrant(year, paid, received)
      }

  private def ratesLacking(parts: Vector[(Looked, Part)]): Vector[RateLacking] =
    val lacking = for
      (row, part) <- parts
      if part.reason.contains(UnusedReason.NoRate)
      fund <- part.fund
      money <- part.money
      day <- row.row.date
    yield RateLacking(fund.id, part.year, money.currency, YearMonth.from(day), 1)
    lacking
      .groupMapReduce(identity)(_.rows)(_ + _)
      .toVector
      .map((of, rows) => of.copy(rows = rows))
      .sortBy(of => (of.fund, of.year, of.currency, of.month))

  private def ofTables: Map[String, RowsPlaced] =
    val byTable = rows.groupBy(_.table)
    read
      .map(_.name)
      .map { name =>
        val own = byTable.getOrElse(name, Vector.empty)
        val days = own.filter(isPast).flatMap(_.row.date)
        name -> RowsPlaced(
          own.count(_.isCounted),
          own.count(row => !row.isReceived && row.parts.exists(_.reason.isDefined)),
          days.minOption,
          days.maxOption
        )
      }
      .toMap

  /** The ways of the rows whose line is not known, or gone. */
  private def ways(rows: Vector[Looked]): Vector[WrittenWay] =
    val asked = for
      row <- rows
      if row.choice.isEmpty && row.parts.flatMap(_.reason).exists(Asked)
      fund <- row.fund
      day <- row.row.date
    yield (Place(fund.id, row.year), row, day)
    val all = inOrder(asked) { (place, row, _) =>
      // The same number as a text is another way where it may have lost a zero.
      (place, row.way.key, row.way.day, row.parts.exists(_.reason.contains(UnusedReason.LostZero)))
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

  /** A row that has a fund, a day and money, as it is compared with others; a divided one is one
    * row, of the fund of its first part, and one that is of no grant is of the fund that it or its
    * table tells.
    */
  private def comparable(row: Looked): Option[Comparable] =
    for
      fund <- row.parts.flatMap(_.fund).headOption.orElse(row.fund)
      day <- row.row.date
      money <- row.money
      line = Either.cond(
        row.isCounted,
        row.parts.flatMap(_.spent).map(_.line),
        row.year -> row.way.key
      )
    yield Comparable(row.table, Compared(fund.id, day, money, line))

  private def isPast(row: Looked): Boolean = row.row.date.exists(!_.isAfter(today))

  /** The budget year of a part of a row; where its fund is not known, the one that it would have.
    */
  private def budgetYear(row: Looked, part: Part): Option[Int] =
    if part.fund.isEmpty then yearOf(row.row) else part.year

  /** That year, or else that of the row's day. */
  private def anyYear(row: Looked, part: Part): Option[Int] =
    budgetYear(row, part).orElse(row.row.date.map(_.getYear))

  private def uncounted(row: Looked, part: Part): Option[Uncounted] =
    val fund = part.fund.filterNot(_ => mayBeOfAny(row))
    val year = if fund.isEmpty then yearOf(row.row) else part.year
    part.reason
      .filterNot(_ => row.isReceived)
      .map(Uncounted(fund.map(_.id), year, row.row.date, _))

  /** Whether nobody chose for a row that tells neither its line nor, by itself, its fund: a person
    * may put it on a line of another fund than its table's.
    */
  private def mayBeOfAny(row: Looked): Boolean =
    val tellsFund = row.row.fund match
      case Told.Is(_) => true
      case _          => false
    row.choice.isEmpty && withoutLines(row.table) && !tellsFund

  /** A row whose budget year is not known tells nothing of any. One for which a person chose tells
    * of what its table has too: that this is known until its day.
    */
  private def until(rows: Vector[Looked]): Map[FundAt, LocalDate] =
    val days = for
      row <- rows.filter(isPast)
      day <- row.row.date.toVector
      (of, year) <- (row.fund -> row.year) +: row.parts.map(part => part.fund -> part.year)
      fund <- of
      if year.isDefined || !fund.byYear
    yield FundAt(fund.id, year) -> day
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

  /** What becomes of a row, or of a part of it. */
  private enum Outcome:
    case On(of: OfLine)
    case Not(why: UnusedReason)

    /** A person said that it was not paid from a grant. */
    case OfNoGrant

  /** A row, or a part of one that a person divided, with its fund and budget year. */
  private final case class Part(
      fund: Option[Fund],
      year: Option[Int],
      money: Option[Money],
      outcome: Outcome
  ):
    def spent: Option[OfLine] = outcome match
      case Outcome.On(of) => Some(of)
      case _              => None

    def reason: Option[UnusedReason] = outcome match
      case Outcome.Not(why) => Some(why)
      case _                => None

    def place: PaymentPlace = outcome match
      case Outcome.On(of)    => PaymentPlace.On(of.line)
      case Outcome.Not(why)  => PaymentPlace.NotCounted(why)
      case Outcome.OfNoGrant => PaymentPlace.OfNoGrant

  /** What equal rows have in common: the lines that were found, or the year and what is written. */
  private final case class Compared(
      fund: String,
      day: LocalDate,
      money: Money,
      line: Either[(Option[Int], String), Vector[LineAt]]
  )

  private final case class Comparable(table: String, by: Compared)

  /** Whether the row has a sum of 0 in the fund's currency beside an amount that is none. */
  private def hasZeroBeside(row: ExpenseRow): Boolean =
    row.inFund.known.exists(_.signum == 0) && row.amount.exists(_.signum != 0)

  /** A row with all that is known of it: the `fund` and the `year` that it or its table tells, its
    * `money` as it was paid, else in that fund's currency, and what becomes of its `parts`, one
    * alone unless a person's `choice` divides it.
    */
  private final case class Looked(
      table: String,
      row: ExpenseRow,
      fund: Option[Fund],
      year: Option[Int],
      way: WrittenLine,
      money: Option[Money],
      paid: Option[NumberedPayment],
      choice: Option[PaymentChoice],
      parts: Vector[Part]
  ):
    /** Whether any part of it is. */
    def isCounted: Boolean = parts.exists(_.spent.isDefined)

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
