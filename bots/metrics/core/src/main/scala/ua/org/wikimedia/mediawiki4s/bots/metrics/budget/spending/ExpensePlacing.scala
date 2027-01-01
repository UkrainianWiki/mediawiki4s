package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.{LocalDate, YearMonth}

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  ExpenseMoney,
  ExpenseRow,
  LineCell,
  PaymentWords,
  Told
}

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
      covered = covered(rows),
      years = parts.filter((row, _) => isPast(row)).flatMap(anyYear).toSet,
      uncounted = parts.flatMap(uncounted).toSet,
      withoutRate = parts
        .filter((_, part) => part.reason.contains(UnusedReason.NoRate))
        .flatMap((row, part) => anyYear(row, part).zip(part.money))
        .groupMap((year, _) => year)((_, money) => money),
      ratesLacking = ratesLacking(parts),
      ofTables = ofTables,
      repeated = repeated,
      maybeTwice = maybeTwice,
      joined = joined,
      gone = pairs.filterNot(pair => lineKeys(LineAt(pair.fund, pair.year, pair.key))),
      replaced = replaced.map(_.name),
      zeroInFund = rows
        .filter(isWithoutOwnSum)
        .flatMap(_.rows)
        .filter(of => hasZeroBeside(of.row))
        .groupMapReduce(_.table.name)(_ => 1)(_ + _),
      maybeLostZero = rows
        .filter(_.isOnWrittenLine)
        .flatMap(_.rows)
        .filter(of => of.table.isPlainText && mayLackZero(of))
        .groupMap(_.table.name)(_.row.at),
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

  /** Every payment of the tables as a person sees it who puts it on a line, or gives it one of the
    * `categories`.
    */
  def payments(categories: Vector[Category]): Vector[Payment] =
    val suggested =
      PaymentSuggestions(rows.flatMap(of => of.choice.map(of.words -> _)), categories)
    rows.map { row =>
      val isOpen = row.paid.isDefined &&
        row.parts.exists(part => part.isAsWritten && part.spent.isEmpty)
      Payment(
        row.table,
        row.row.at,
        row.row.date,
        row.money,
        row.paid,
        row.paid.fold(row.row.document)(_.id.document),
        row.words,
        row.row.written,
        row.rows.drop(1).map(of => PaymentRow(of.table.name, of.row.at, of.row.written)),
        maybeIn.getOrElse(row.rows.head.at, Vector.empty),
        row.parts.map(part =>
          PlacedPart(
            part.place,
            part.named,
            part.category,
            part.money,
            part.fund.map(_.id),
            part.year
          )
        ),
        row.choice,
        if isOpen then suggested.lines(row.words).flatMap(inYearOf(row.row, _)).distinct
        else Vector.empty,
        if row.paid.isDefined && row.parts.exists(_.lacksCategory) then
          suggested.categories(row.words)
        else Vector.empty,
        lacking(row.rows.head)
      )
    }

  /** What is to be told of a row before a person can choose for it. */
  private def lacking(of: ReadRow): Vector[PaymentLack] =
    val hasMoney = of.money.isDefined
    Vector(
      Option.when(of.row.date.isEmpty)(PaymentLack.Day),
      Option.when(!hasMoney && of.row.amount.isEmpty)(PaymentLack.Amount),
      Option.when(!hasMoney && currencyOf(of.table, of.row).isEmpty)(PaymentLack.Currency)
    ).flatten

  /** The same line in the budget year of the `row`, where it is there. */
  private def inYearOf(row: ExpenseRow, line: LineAt): Option[LineAt] =
    byId.get(line.fund).flatMap { fund =>
      val year = if fund.byYear then yearOf(row) else None
      Some(line.copy(year = year))
        .filter(of => lineKeys(of) && row.date.exists(dayOf(_, fund).isRight))
    }

  private val replacing = Replacing.of(tables)

  private lazy val (replaced, read) = tables.partition(table => replacing.isReplaced(table.name))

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

  /** Whether the row is on a line though a spreadsheet may have made its number of that of another.
    */
  private def mayLackZero(row: ReadRow): Boolean =
    row.line.exists((line, _) => finder(Place(line.fund, line.year)).mayLackZero(row.way))

  private val written: Map[(String, LineCell), WrittenLine] =
    tables
      .flatMap(_.rows.map(row => (row.written, row.as)))
      .distinct
      .map((text, as) => (text, as) -> new WrittenLine(text, as))
      .toMap

  private val chosen: Map[NumberedPayment, PaymentChoice] =
    choices.map(one => one.payment -> one).toMap

  /** The payments of all tables, each once. */
  private lazy val rows: Vector[Looked] =
    val all = for
      (table, tableAt) <- read.zipWithIndex
      row <- table.rows
    yield (table, tableAt, row)
    EqualPayments
      .of(all.zipWithIndex.map { case ((table, tableAt, row), at) =>
        readRow(table, tableAt, at, row)
      })
      .map(looked)

  private def readRow(table: TableOfExpenses, tableAt: Int, at: Int, row: ExpenseRow): ReadRow =
    val fund = fundOf(table, row)
    val year = fund.filter(_.byYear).flatMap(_ => yearOf(row))
    val way = written((row.written, row.as))
    val line = for
      of <- fund.toRight(UnusedReason.NoFund)
      day <- dayIn(row, of)
      place <- placeOf(of, year)
      key <- keyOf(place, way)
    yield LineAt(of.id, place.year, key) -> day
    ReadRow(table, tableAt, at, row, fund, year, way, moneyOf(table, row, fund), line)

  /** As it was paid, else in the currency of its `fund`, where a 0 beside an amount is none: by it
    * a payment and a refund would be equal.
    */
  private def moneyOf(
      table: TableOfExpenses,
      row: ExpenseRow,
      fund: Option[Fund]
  ): Option[Money] =
    ownMoney(table, row).orElse(
      row.inFund.known
        .filterNot(_ => hasZeroBeside(row))
        .zip(fund)
        .map((sum, of) => Money(sum, of.currency))
    )

  /** A person's choice comes before what is written. */
  private def looked(of: RowsOfOne): Looked =
    val choice = of.paid.flatMap(chosen.get)
    val whole = of.rows.head.money
    val parts = choice.fold(Vector(asWritten(of.rows, whole, None)))(
      _.parts.map { part =>
        val money = whole.map(_.copy(amount = part.amount))
        part.on match
          case PutOn.Line(line) => onLine(of.rows, line, money, part.category)
          case PutOn.AsWritten  => asWritten(of.rows, money, part.category)
          case PutOn.NoGrant    =>
            Part(None, None, None, money, part.category, Outcome.OfNoGrant, isAsWritten = false)
      }
    )
    Looked(of.rows, of.paid, choice, parts)

  /** A part, whose `money` it is, where the tables have it. One of them may name its line alone,
    * and one line that is not known is asked about; where they name two, it is on neither. Its fund
    * and year are not known where they have it in two.
    */
  private def asWritten(
      rows: Vector[ReadRow],
      money: Option[Money],
      category: Option[CategoryKey]
  ): Part =
    val naming = this.naming(rows)
    val row = telling(rows)
    val lines = naming.flatMap(_.line.toOption).distinctBy((line, _) => line)
    val differ = row.line.isRight && lines.sizeIs > 1
    val spent =
      if differ then Left(UnusedReason.LinesDiffer)
      else row.line.flatMap((line, day) => spentOn(rows, line, day, money, category))
    def isOfAll[A](of: ReadRow => A) = naming.map(of).distinct.sizeIs == 1
    Part(
      row.fund.filter(_ => isOfAll(_.fund)),
      row.year.filter(_ => isOfAll(row => row.fund -> row.year)),
      if lines.sizeIs > 1 then None else namedBy(row),
      money,
      category,
      spent.fold(Outcome.Not(_), Outcome.On(_)),
      isAsWritten = true
    )

  /** The line that a row names, whatever else it lacks to be on it. */
  private def namedBy(row: ReadRow): Option[LineAt] =
    row.line.toOption.map((line, _) => line).orElse {
      for
        fund <- row.fund
        place <- placeOf(fund, row.year).toOption
        key <- keyOf(place, row.way).toOption
      yield LineAt(fund.id, place.year, key)
    }

  /** The rows that tell where a payment is: those that name a line, or all where none does. */
  private def naming(rows: Vector[ReadRow]): Vector[ReadRow] =
    Some(rows.filterNot(_.way.isNothing)).filter(_.nonEmpty).getOrElse(rows)

  /** The one of them by which it is told why a payment is on no line, whatever the order of the
    * tables; one that is on a line only where all are.
    */
  private def telling(rows: Vector[ReadRow]): ReadRow = naming(rows).minBy(row =>
    (
      row.line.fold(ToPutRight.indexOf, _ => ToPutRight.size),
      row.fund.fold("")(_.id),
      row.year,
      row.way.key
    )
  )

  /** A part, whose `money` it is, on the `line` where a person put it. */
  private def onLine(
      rows: Vector[ReadRow],
      line: LineAt,
      money: Option[Money],
      category: Option[CategoryKey]
  ): Part =
    val fund = byId.get(line.fund)
    val spent = for
      of <- fund.toRight(UnusedReason.NoFund)
      day <- dayIn(rows.head.row, of)
      _ <- Either.cond(lineKeys(line), (), UnusedReason.LineGone)
      spent <- spentOn(rows, line, day, money, category)
    yield spent
    Part(
      fund,
      line.year,
      Some(line).filter(lineKeys),
      money,
      category,
      spent.fold(Outcome.Not(_), Outcome.On(_)),
      isAsWritten = false
    )

  private def spentOn(
      rows: Vector[ReadRow],
      line: LineAt,
      day: LocalDate,
      money: Option[Money],
      category: Option[CategoryKey]
  ): Either[UnusedReason, OfLine] =
    val first = rows.head
    val whole = first.money.map(_.amount)
    val part = money.map(_.amount)
    def share(sum: BigDecimal): BigDecimal =
      whole.zip(part).filter(_ != _).fold(sum)((all, of) => sum * of / all)
    for
      fund <- byId.get(line.fund).toRight(UnusedReason.NoFund)
      sum <- sumOf(rows, fund, day)
    yield OfLine(
      line,
      Spent(
        first.table.name,
        first.row.at,
        day,
        share(sum),
        rows
          .flatMap(of => ownMoney(of.table, of.row))
          .headOption
          .map(own => own.copy(amount = part.getOrElse(own.amount))),
        category
      )
    )

  /** The sum of one payment in the currency of a `fund`: that which its tables have, whichever
    * does, else by a rate. Where they have two, nobody knows which it is. Where none has one that
    * can be used, a rate is what is lacking if either lacks nothing else: the first [[ToPutRight]].
    */
  private def sumOf(
      rows: Vector[ReadRow],
      fund: Fund,
      day: LocalDate
  ): Either[UnusedReason, BigDecimal] =
    val own = rows.flatMap(sumIn(_, fund))
    if own.nonEmpty then sameSum(own).toRight(UnusedReason.SumsDiffer)
    else
      val sums = rows.map(converted(_, fund, day))
      sums.minBy(_.fold(ToPutRight.indexOf, _ => -1))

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

  /** What the row has in the currency of a `fund`. A 0 beside an amount is none, and told. What it
    * has in the currency of its own fund is no sum of a fund with another, and where it does not
    * tell its currency for certain, nothing of it is.
    */
  private def sumIn(of: ReadRow, fund: Fund): Option[BigDecimal] =
    of.row.inFund.known.filter(_ =>
      isInSame(of, fund) && !hasZeroBeside(of.row) && !lacksCurrency(of)
    )

  /** Whether something is there that does not tell which money it is. */
  private def lacksCurrency(of: ReadRow): Boolean =
    isUnknown(of.row.currency) && currencyOf(of.table, of.row).isEmpty

  private def isInSame(of: ReadRow, fund: Fund): Boolean =
    of.fund.exists(_.currency == fund.currency)

  /** By the rate of the `day`. */
  private def converted(
      of: ReadRow,
      fund: Fund,
      day: LocalDate
  ): Either[UnusedReason, BigDecimal] =
    if isInSame(of, fund) && isUnknown(of.row.inFund) then Left(UnusedReason.NoAmount)
    else
      for
        _ <- Either.cond(!lacksCurrency(of), (), UnusedReason.NoCurrency)
        amount <- of.row.amount.toRight(UnusedReason.NoAmount)
        from <- currencyOf(of.table, of.row).toRight(UnusedReason.NoCurrency)
        sum <- rates.convert(amount, from, fund.currency, day).toRight(UnusedReason.NoRate)
      yield sum

  /** Whether a payment is on some line without a sum in the currency of the line's fund. */
  private def isWithoutOwnSum(payment: Looked): Boolean =
    payment.parts
      .flatMap(_.spent)
      .flatMap(of => byId.get(of.line.fund))
      .exists(fund => payment.rows.flatMap(sumIn(_, fund)).isEmpty)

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

  /** A payment of two tables is a row of each. */
  private def ofTables: Map[String, RowsPlaced] =
    read.zipWithIndex.map { (table, tableAt) =>
      val own = rows.filter(_.isIn(tableAt))
      val days = own.filter(isPast).flatMap(_.row.date)
      table.name -> RowsPlaced(
        own.count(_.isCounted),
        own.count(row => !row.isReceived && row.parts.exists(_.reason.isDefined)),
        days.minOption,
        days.maxOption
      )
    }.toMap

  /** The ways of the rows whose line is not known, or gone. */
  private def ways(rows: Vector[Looked]): Vector[WrittenWay] =
    val asked = for
      payment <- rows
      if payment.parts.exists(part => part.isAsWritten && part.reason.exists(Asked))
      row <- payment.rows
        .filter(_.line.left.exists(Asked))
        .distinctBy(of => (of.fund, of.year, wayOf(of)))
      fund <- row.fund
      day <- row.row.date
    yield (Place(fund.id, row.year), row, day)
    val all = inOrder(asked)((place, row, _) => (place, wayOf(row)))
    val looked = all.zipWithIndex
      .sortBy { case ((_, same), _) => -same.size }
      .take(MostLookedFor)
      .map((_, at) => at)
      .toSet
    all.zipWithIndex.flatMap { case (((place, _), same), at) =>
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

  /** The same number as a text is another way where it may have lost a zero. */
  private def wayOf(row: ReadRow): (String, Option[LocalDate], Boolean) =
    (row.way.key, row.way.day, row.line.left.exists(_ == UnusedReason.LostZero))

  /** A row that has a fund, a day and money, as it is compared with others; a divided one is one
    * row, of the fund of its first part, and one that is of no grant is of the fund that it or its
    * table tells.
    */
  private def comparable(payment: Looked): Option[Compared] =
    val telling = this.telling(payment.rows)
    for
      fund <- payment.parts
        .flatMap(_.fund)
        .headOption
        .orElse(telling.fund)
        .orElse(payment.rows.flatMap(_.fund).minByOption(_.id))
      day <- payment.row.date
      money <- payment.money
      line = Either.cond(
        payment.isCounted,
        payment.parts.flatMap(_.spent).map(_.line).distinct,
        telling.year -> telling.way.key
      )
    yield Compared(fund.id, day, money, line)

  /** The payments by what equal ones have in common. */
  private lazy val equal: Vector[(Compared, Vector[Looked])] = rows
    .flatMap(row => comparable(row).map(_ -> row))
    .groupMap((of, _) => of)((_, row) => row)
    .toVector

  private def tablesOf(same: Vector[Looked]): Vector[Int] =
    same.flatMap(_.rows.map(_.tableAt)).distinct.sorted

  /** How many payments may be counted again, by the funds and years of their lines: of each table
    * those that one before it may have.
    */
  private def maybeTwice: Map[FundAt, Int] =
    val found = for
      (of, same) <- equal
      lines <- of.line.toOption.toVector
      tables = tablesOf(same)
      again = tables
        .map(table =>
          tables.takeWhile(_ < table).map(maybeOne(same, _, table)).maxOption.getOrElse(0)
        )
        .sum
      if again > 0
      fund <- lines.map(line => FundAt(line.fund, line.year)).distinct
    yield fund -> again
    found.groupMapReduce((fund, _) => fund)((_, again) => again)(_ + _)

  /** The names of the other tables that may have a payment too, by the place of its first row. */
  private lazy val maybeIn: Map[Int, Vector[String]] =
    val found = for
      (_, same) <- equal
      tables = tablesOf(same)
      payment <- same
      others = tables.filter(other =>
        !payment.isIn(other) &&
          payment.rows.exists(row => maybeOne(same, row.tableAt, other) > 0)
      )
      if others.nonEmpty
    yield payment.rows.head.at -> others.map(read(_).name)
    found.toMap

  /** The payments that are equal in two of the tables, or stand again in one. Those that are known
    * to be one are none of them, and nor are two that have all by which they would be known so.
    */
  private def repeated: Vector[Repeated] =
    val found = for
      (of, same) <- equal
      tables = tablesOf(same)
      table <- tables
      other <- tables
      if table <= other
      rows = if table == other then same.count(_.isIn(table)) - 1 else maybeOne(same, table, other)
      if rows > 0
    yield (table, other) -> Repeated(
      of.fund,
      read(table).name,
      read(other).name,
      of.line.isRight,
      rows
    )
    found
      .groupBy((places, of) => (places, of.copy(rows = 0)))
      .toVector
      .map { case ((places, of), same) =>
        places -> of.copy(rows = same.map((_, one) => one.rows).sum)
      }
      .sortBy { case ((table, other), of) => (table, other, !of.areCounted, of.fund) }
      .map((_, of) => of)

  /** How many of these `equal` payments may stand in both of two tables, which is not known. */
  private def maybeOne(equal: Vector[Looked], table: Int, other: Int): Int =
    def only(in: Int, notIn: Int) = equal.filter(of => of.isIn(in) && !of.isIn(notIn))
    val (own, others) = (only(table, other), only(other, table))
    val open = (own ++ others).count(_.rows.exists(_.same.isEmpty))
    Vector(own.size, others.size, open).min

  private def joined: Vector[Joined] =
    val pairs = for
      payment <- rows
      row <- payment.rows
      other <- payment.rows
      if row.tableAt < other.tableAt
    yield (row.tableAt, other.tableAt)
    pairs
      .groupMapReduce(identity)(_ => 1)(_ + _)
      .toVector
      .sortBy((places, _) => places)
      .map { case ((table, other), payments) =>
        Joined(read(table).name, read(other).name, payments)
      }

  private def isPast(row: Looked): Boolean = row.row.date.exists(!_.isAfter(today))

  /** The budget year of a part of a row; where its fund is not known, the one that it would have.
    */
  private def budgetYear(row: Looked, part: Part): Option[Int] =
    if part.fund.isEmpty then yearOfItself(row, part) else part.year

  /** The year that a payment tells whatever its fund is, `None` where its rows tell two. */
  private def yearOfItself(row: Looked, part: Part): Option[Int] =
    val telling = if part.isAsWritten then naming(row.rows) else row.rows
    telling.map(of => yearOf(of.row)).distinct match
      case Vector(one) => one
      case _           => None

  /** That year, or else that of the row's day. */
  private def anyYear(row: Looked, part: Part): Option[Int] =
    budgetYear(row, part).orElse(row.row.date.map(_.getYear))

  private def uncounted(row: Looked, part: Part): Option[Uncounted] =
    val fund = part.fund.filterNot(_ => mayBeOfAny(row, part))
    val year = if fund.isEmpty then yearOfItself(row, part) else part.year
    part.reason
      .filterNot(_ => row.isReceived)
      .map(Uncounted(fund.map(_.id), year, row.row.date, _))

  /** Whether nobody chose a line for a payment that tells neither that nor, by itself, its fund: a
    * person may put it on a line of another fund than its table's.
    */
  private def mayBeOfAny(payment: Looked, part: Part): Boolean =
    def tellsFund(row: ReadRow) = row.table.namesLines || (row.row.fund match
      case Told.Is(_) => true
      case _          => false)
    part.isAsWritten && !payment.rows.exists(tellsFund)

  /** A row whose budget year is not known tells nothing of a fund that is looked at by year. A
    * payment is of each table that has it, and one that a person put on a line is, in a table whose
    * row is of that line's fund, that fund's own. Its year is that in which it counts, which
    * another table or a person may tell: a row alone may have only the year of its day. Where its
    * tables tell two, it tells of neither.
    */
  private def covered(rows: Vector[Looked]): Vector[Covered] =
    val paid = for
      payment <- rows.filter(isPast)
      day <- payment.row.date.toVector
      row <- payment.rows
      known = payment.parts.filter(part => part.fund == row.fund && part.year.isDefined)
      isOfTwo = payment.parts.exists(part =>
        part.isAsWritten && part.fund == row.fund && yearOfItself(payment, part).isEmpty
      )
      own =
        if known.nonEmpty then known.map(_.year) else Vector(row.year.filterNot(_ => isOfTwo))
      (of, told) <- own.map(row.fund -> _) ++
        payment.parts.filterNot(_.isAsWritten).map(part => part.fund -> part.year)
      fund <- of
      year <- if fund.byYear then told else Some(day.getYear)
    yield (row.tableAt, row.fund.contains(fund), PaidIn(fund.id, year), day)
    def latest(tableAt: Int, own: Boolean): Map[PaidIn, LocalDate] = paid
      .collect { case (`tableAt`, `own`, of, day) => of -> day }
      .groupMapReduce((of, _) => of)((_, day) => day)(Ordering[LocalDate].max)
    read.zipWithIndex.flatMap { (table, tableAt) =>
      val days = table.rows.flatMap(_.date).filterNot(_.isAfter(today))
      days.minOption
        .zip(days.maxOption)
        .map((first, last) =>
          Covered(
            table.name,
            first,
            last,
            latest(tableAt, own = true),
            latest(tableAt, own = false)
          )
        )
    }

private[budget] object ExpensePlacing:

  private val Asked = Set(UnusedReason.LostZero, UnusedReason.UnknownLine, UnusedReason.LineGone)

  /** Why a payment is not counted, in the order in which it is told where its tables give several
    * reasons: first what a person can put right on the page, then in a table, and at last what
    * nobody can.
    */
  private val ToPutRight = Vector(
    UnusedReason.UnknownLine,
    UnusedReason.LostZero,
    UnusedReason.LineGone,
    UnusedReason.NoLine,
    UnusedReason.NoFund,
    UnusedReason.NoYear,
    UnusedReason.LinesDiffer,
    UnusedReason.SumsDiffer,
    UnusedReason.NoRate,
    UnusedReason.NoCurrency,
    UnusedReason.NoAmount,
    UnusedReason.NoDate,
    UnusedReason.OutsideFund,
    UnusedReason.InFuture
  )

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

  /** A payment, or a part of one that a person divided, with its fund and budget year, and the line
    * that is `named` for it. It `isAsWritten` where nobody chose its line.
    */
  private final case class Part(
      fund: Option[Fund],
      year: Option[Int],
      named: Option[LineAt],
      money: Option[Money],
      category: Option[CategoryKey],
      outcome: Outcome,
      isAsWritten: Boolean
  ):
    def lacksCategory: Boolean = category.isEmpty && outcome != Outcome.OfNoGrant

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

  /** Below it two sums of one payment differ by rounding alone. */
  private val Cent = BigDecimal("0.01")

  /** The one that `sums` of a payment are, whatever their order: that with most digits after the
    * point, which was rounded least, and of two such the greater. `None` where they differ.
    */
  private def sameSum(sums: Vector[BigDecimal]): Option[BigDecimal] =
    def digits(sum: BigDecimal): Int = sum.bigDecimal.stripTrailingZeros.scale.max(0)
    Option.when(sums.max - sums.min < Cent)(sums.maxBy(sum => (digits(sum), sum)))

  /** Whether the row has a sum of 0 in the fund's currency beside an amount that is none. */
  private def hasZeroBeside(row: ExpenseRow): Boolean =
    row.inFund.known.exists(_.signum == 0) && row.amount.exists(_.signum != 0)

  /** A payment with all that is known of it: what becomes of its `parts`, one alone unless a
    * person's `choice` divides it. What does not differ in its `rows` is told by the first.
    */
  private final case class Looked(
      rows: Vector[ReadRow],
      paid: Option[NumberedPayment],
      choice: Option[PaymentChoice],
      parts: Vector[Part]
  ):
    def table: String = rows.head.table.name

    def isIn(tableAt: Int): Boolean = rows.exists(_.tableAt == tableAt)

    def row: ExpenseRow = rows.head.row

    def money: Option[Money] = rows.head.money

    /** Those that the rows have. */
    def words: PaymentWords =
      def first(of: PaymentWords => String): String =
        rows.map(row => of(row.row.words)).find(_.nonEmpty).getOrElse("")
      PaymentWords(first(_.payee), first(_.purpose), first(_.taxNumber))

    /** Whether it is on the line that its table names. */
    def isOnWrittenLine: Boolean = parts.exists(part => part.isAsWritten && part.spent.isDefined)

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
