package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

/** A chosen column: its name and where it stands. */
private[budget] final case class ChosenColumn(name: String, at: Int)

/** Where the [[PaymentColumns]] stand. */
private[budget] final case class DescribedPlaces(
    payee: Option[ChosenColumn],
    purpose: Option[ChosenColumn],
    taxNumber: Option[ChosenColumn],
    document: Option[ChosenColumn],
    ownAccount: Option[ChosenColumn],
    otherAccount: Option[ChosenColumn]
)

/** The columns that a person chose, found in a table; `otherFunds` are those that have the fund by
  * their headings, where none is chosen for it.
  */
private[budget] final case class ExpensePlaces(
    date: ChosenColumn,
    amount: ChosenColumn,
    line: Option[ChosenColumn],
    received: Option[ChosenColumn],
    currency: Option[ChosenColumn],
    inFund: Option[ChosenColumn],
    fund: Option[ChosenColumn],
    year: Option[ChosenColumn],
    described: DescribedPlaces,
    otherFunds: Vector[ChosenColumn]
):

  val money: Vector[ChosenColumn] = amount +: (received ++ inFund).toVector

  /** Those without which a row says nothing of an expense. */
  val needed: Vector[ChosenColumn] = (date +: line.toVector) ++ money

private[budget] object ExpensePlaces:

  def of(file: String, head: ExpenseHead, columns: Columns): Either[ExpenseProblem, ExpensePlaces] =
    def one(name: String): Either[ExpenseProblem, ChosenColumn] =
      head.find(file, name).map(ChosenColumn(name, _))
    def optional(name: Option[String]): Either[ExpenseProblem, Option[ChosenColumn]] =
      name.fold(Right(None))(one(_).map(Some(_)))
    for
      date <- one(columns.date)
      amount <- one(columns.amount)
      line <- optional(columns.line)
      received <- optional(ExpenseRows.received(columns))
      currency <- optional(columns.currency)
      inFund <- optional(columns.inFund)
      fund <- optional(columns.fund)
      year <- optional(columns.year)
      payee <- optional(columns.described.payee)
      purpose <- optional(columns.described.purpose)
      taxNumber <- optional(columns.described.taxNumber)
      document <- optional(columns.described.document)
      ownAccount <- optional(columns.described.ownAccount)
      otherAccount <- optional(columns.described.otherAccount)
      otherFunds = head.columns
        .filter(of => ExpenseWords.column(of.heading).contains(ExpenseColumn.Fund))
        .map(of => ChosenColumn(of.name, of.at))
        .filter(_ => fund.isEmpty)
    yield ExpensePlaces(
      date,
      amount,
      line,
      received,
      currency,
      inFund,
      fund,
      year,
      DescribedPlaces(payee, purpose, taxNumber, document, ownAccount, otherAccount),
      otherFunds
    )

/** Reads the rows of a table by its chosen columns alone. */
private[budget] object ExpenseRows:

  /** Those of a workbook's number that are certain. */
  private val ExactDigits = 15

  def read(
      file: String,
      grid: ExpenseGrid,
      columns: Columns
  ): Either[ExpenseProblem, ExpensesRead] =
    for
      (head, places) <- found(file, grid, columns)
      (below, above) = grid.lines.partition(head.hasBelow)
      (lines, others) = below.partition(line =>
        places.needed.exists(column => line.cell(column.at).isOwn)
      )
      // Of a row that has nothing but merged cells the one above tells all.
      aside = others.filterNot(line => places.money.exists(of => line.cell(of.at).isCovered))
      read <- ExpenseRows(lines, places, columns)
        .read(file, above.filterNot(line => head.row.contains(line.at)) ++ aside)
    yield read.copy(notes =
      grid.notes ++ read.notes ++ amountsAbove(below, places) ++
        Option.when(read.rows.isEmpty)(ExpenseNote.NoPayments) ++
        received(read.rows)
    )

  /** The headings, and where each of the chosen `columns` stands: a problem where one does not. */
  def found(
      file: String,
      grid: ExpenseGrid,
      columns: Columns
  ): Either[ExpenseProblem, (ExpenseHead, ExpensePlaces)] =
    for
      head <- columns.head.fold(
        ExpenseHead.having(grid, names(columns)).toRight(ExpenseProblem.WhichRow(file))
      )(ExpenseHead.told(file, grid, _))
      places <- ExpensePlaces.of(file, head, columns)
    yield (head, places)

  /** What a wrong answer on the minus would look like. */
  private def received(rows: Vector[ExpenseRow]): Option[ExpenseNote] =
    val signs = rows
      .flatMap(row => row.amount.filter(_.signum != 0).orElse(row.inFund.known))
      .map(_.signum)
      .filter(_ != 0)
    val (received, paid) = signs.partition(_ < 0)
    Option.when(received.sizeIs > paid.size)(
      if paid.isEmpty then ExpenseNote.OnlyReceived else ExpenseNote.MostlyReceived
    )

  private def amountsAbove(
      lines: Vector[ExpenseLine],
      places: ExpensePlaces
  ): Vector[ExpenseNote] =
    places.money.flatMap { column =>
      val covered = lines.filter(_.cell(column.at).isCovered).map(_.at)
      Option.when(covered.nonEmpty)(ExpenseNote.AmountAbove(column.name, covered))
    }

  def received(columns: Columns): Option[String] = columns.payments.collect {
    case Payments.OwnColumn(Some(received)) => received
  }

  def names(columns: Columns): Vector[String] =
    val described = columns.described
    Vector(columns.date, columns.amount) ++ columns.line ++ received(columns) ++
      columns.currency ++ columns.inFund ++ columns.fund ++ columns.year ++ described.payee ++
      described.purpose ++ described.taxNumber ++ described.document ++
      described.ownAccount ++ described.otherAccount

/** Which sign stands for a payment in a column of its own, and for money `received` in another. */
private[budget] final case class ColumnSigns(paid: Int, received: Int)

private[budget] object ColumnSigns:
  val AsWritten: ColumnSigns = ColumnSigns(1, 1)

/** The `lines` below the headings that have something in the columns that are needed. */
private[budget] final class ExpenseRows(
    lines: Vector[ExpenseLine],
    places: ExpensePlaces,
    columns: Columns
):

  private val all: Vector[Int] = lines.indices.toVector

  private def cells(column: ChosenColumn): Vector[ExpenseCell] = lines.map(_.cell(column.at))

  private def series(column: ChosenColumn): AmountSeries =
    AmountSeries(column.name, cells(column), columns.decimal)

  private val dates =
    DateSeries(places.date.name, cells(places.date), columns.dates, columns.trueDates)
  private val amounts = series(places.amount)
  private val received = places.received.map(series)
  private val inFund = places.inFund.map(series)

  /** The numbers of the rows that are `aside` are told with those found here. */
  def read(file: String, aside: Vector[ExpenseLine]): Either[ExpenseProblem, ExpensesRead] =
    val found = ExpenseTotals.of(all.map(maybeAt(_, signs)))
    val asked = dates.asked ++ amounts.asked ++ received.toVector.flatMap(_.asked) ++
      inFund.toVector.flatMap(_.asked) ++ askedOfPayments(found.places)
    val sign = signInFund(found.places)
    val rows = found.rows.zip(found.places).map { (row, at) =>
      if hasBoth(at) then row.copy(amount = None, inFund = ofBoth(row.inFund))
      else row.copy(inFund = signed(row.inFund, row.amount, sign))
    }
    val withAmount = all.filter(paid(_).isDefined).map(lines(_).at).toSet
    val totals = found.totals.map { total =>
      // One of the fund's currency alone has the sign of that column, or no sum where none is known.
      if withAmount(total.at) || total.sum.exists(_.signum == 0) then total
      else total.copy(sum = total.sum.zip(sign).map(_ * _))
    }
    Either.cond(
      asked.isEmpty,
      ExpensesRead(rows, totals, notes(found, rows, aside.map(_.at), sign)),
      ExpenseProblem.Unanswered(file, asked)
    )

  /** Once for a table; by the fund's currency only for the rows that have no other amount. */
  private def askedOfPayments(rows: Vector[Int]): Option[ExpenseQuestion] =
    def ofFund: Option[ExpenseQuestion] =
      inFund.flatMap(_.askedOfSigns(rows.filter(amounts.values(_).forall(_.signum == 0))))
    if columns.payments.isEmpty then amounts.askedOfSigns(rows).orElse(ofFund) else None

  /** A sum in the fund's currency that is of a payment and of money received together, or of one of
    * them, which nothing tells.
    */
  private def ofBoth(inFund: Told[BigDecimal]): Told[BigDecimal] = inFund match
    case Told.Is(sum) => Told.Unknown(sum.abs.toString)
    case other        => other

  /** The signs by the expenses alone: a total that no word tells is known by its sum, for which the
    * signs of the others are needed first.
    */
  private lazy val signs: ColumnSigns = columns.payments match
    case Some(Payments.OwnColumn(_)) =>
      val maybes = all.map(at => at -> maybeAt(at, ColumnSigns.AsWritten))
      val first =
        signsBy(maybes.collect { case (at, of) if !of.isAside && !of.isCalledTotal => at })
      signsBy(ExpenseTotals.of(all.map(maybeAt(_, first))).places)
    case _ => ColumnSigns.AsWritten

  private def signsBy(rows: Vector[Int]): ColumnSigns =
    def of(column: AmountSeries): Int = if column.isMostlyNegative(rows) then -1 else 1
    ColumnSigns(of(amounts), received.fold(1)(of))

  private def receivedAt(at: Int, by: ColumnSigns): Option[BigDecimal] =
    received.flatMap(_.values(at)).map(_ * by.received)

  private def receivedAt(at: Int): Option[BigDecimal] = receivedAt(at, signs)

  /** Whether the row tells of both a payment and money received. */
  private def hasBoth(at: Int): Boolean =
    amounts.values(at).exists(_.signum != 0) && receivedAt(at).exists(_.signum != 0)

  /** What was paid, less what was received. */
  private def paid(at: Int): Option[BigDecimal] = paid(at, signs)

  private def paid(at: Int, by: ColumnSigns): Option[BigDecimal] =
    val amount = amounts.values(at)
    columns.payments match
      case None | Some(Payments.Positive) => amount
      case Some(Payments.Negative)        => amount.map(-_)
      case Some(Payments.OwnColumn(_))    =>
        val own = amount.map(_ * by.paid)
        receivedAt(at, by)
          .filterNot(_ => amounts.isUnread(at))
          .fold(own)(back => Some(own.getOrElse(BigDecimal(0)) - back))

  /** The sign that a payment has in the column of the fund's currency, `None` where nothing tells
    * it. The `rows` that have another amount too tell it when they agree. Without such rows it is
    * as a person said of the payments, where that column is the only one with money; and where
    * there is no negative sum at all, nor any received, there is but one way to write a payment.
    */
  private def signInFund(rows: Vector[Int]): Option[Int] =
    def signsOf(of: Int => Option[BigDecimal]): Vector[Int] =
      rows.flatMap(of(_)).map(_.signum).filter(_ != 0)
    val told = for
      at <- rows
      sum <- inFund.flatMap(_.values(at))
      amount <- paid(at)
      sign = sum.signum * amount.signum
      if sign != 0
    yield sign
    val ofAmounts = signsOf(amounts.values(_))
    val isAlone = ofAmounts.isEmpty && signsOf(receivedAt).isEmpty
    val hasNegative = (ofAmounts ++ signsOf(at => inFund.flatMap(_.values(at)))).exists(_ < 0)
    (told.distinct, columns.payments) match
      case (Vector(sign), _)                       => Some(sign)
      case (Vector(), Some(Payments.Negative))     => Option.when(isAlone)(-1)
      case (Vector(), Some(Payments.OwnColumn(_))) =>
        Option.when(!hasNegative && signsOf(receivedAt).isEmpty)(1)
      case (Vector(), _) => Option.when(isAlone || !hasNegative)(1)
      case _             => None

  /** Whether the row has a sum in the fund's currency alone, of which nothing tells the sign. */
  private def isUnsigned(at: Int, sign: Option[Int]): Boolean =
    sign.isEmpty && !hasBoth(at) && paid(at).forall(_.signum == 0) &&
      inFund.exists(_.values(at).exists(_.signum != 0))

  private def maybeAt(at: Int, by: ColumnSigns): MaybeExpense =
    val line = lines(at)
    val amount = paid(at, by)
    val written = lineCell(line)
    MaybeExpense(
      ExpenseRow(
        at = line.at,
        date = dates.values(at),
        amount = amount,
        currency = ExpenseMoney.of(
          places.currency.map(column => line.cell(column.at)),
          (amounts.marks(at) ++ received.toVector.flatMap(_.marks(at))).distinct
        ),
        inFund = inFund.fold(Told.NotChosen)(inFundAt(_, at)),
        fund = told(line, places.fund)(cell => Some(cell.text)),
        written = if written.isBlank then "" else ExpenseLineCell.written(written),
        as = ExpenseLineCell.of(written),
        year = told(line, places.year)(cell => ExpenseYear.of(cell.text)),
        document = text(line, places.described.document),
        accounts = PaymentAccounts(
          account(line, places.described.ownAccount),
          account(line, places.described.otherAccount)
        ),
        words = PaymentWords(
          text(line, places.described.payee),
          text(line, places.described.purpose),
          text(line, places.described.taxNumber)
        )
      ),
      inPlaceOfDay(at),
      isLineless = written.isBlank,
      isAside = isAside(at)
    )

  /** The cell that names the budget line, an empty one where no column does. */
  private def lineCell(line: ExpenseLine): ExpenseCell =
    places.line.fold(ExpenseCell.Empty)(of => line.cell(of.at))

  private def text(line: ExpenseLine, column: Option[ChosenColumn]): String =
    column
      .map(of => line.cell(of.at))
      .filterNot(cell => cell.isBlank || cell.isUnclear)
      .fold("")(cell => cell.date.fold(cell.text)(_.toString))

  /** A spreadsheet keeps fewer digits of a number than a long account has. */
  private def account(line: ExpenseLine, column: Option[ChosenColumn]): String =
    val cell = column.map(of => line.cell(of.at)).filterNot(_.isUnclear)
    val isCut = cell.flatMap(_.number).exists(_.precision > ExpenseRows.ExactDigits)
    if isCut then "" else cell.fold("")(of => PaymentAccounts.account(of.text))

  private def told[A](line: ExpenseLine, column: Option[ChosenColumn])(
      read: ExpenseCell => Option[A]
  ): Told[A] =
    column.map(of => line.cell(of.at)) match
      case None                         => Told.NotChosen
      case Some(cell) if cell.isUnclear => Told.Unknown("")
      case Some(cell) if cell.isBlank   => Told.Empty
      case Some(cell)                   => read(cell).fold(Told.Unknown(cell.shown))(Told.Is(_))

  /** As it is written. */
  private def inFundAt(column: AmountSeries, at: Int): Told[BigDecimal] =
    val cell = column.cell(at)
    column.values(at) match
      case Some(sum)                                => Told.Is(sum)
      case None if cell.isCovered || cell.isUnclear => Told.Unknown("")
      case None if cell.isBlank                     => Told.Empty
      case None                                     => Told.Unknown(cell.shown)

  /** With the sign of the row's own `amount`, whichever way the two are written; without one, by
    * the `sign` that a payment has in the column.
    */
  private def signed(
      inFund: Told[BigDecimal],
      amount: Option[BigDecimal],
      sign: Option[Int]
  ): Told[BigDecimal] = inFund match
    case Told.Is(sum) if sum.signum != 0 =>
      amount
        .map(_.signum)
        .filter(_ != 0)
        .map(sum.abs * _)
        .orElse(sign.map(sum * _))
        .fold(Told.Unknown(sum.abs.toString))(Told.Is(_))
    case other => other

  /** The cell of a row without a day, unless it has a formula without a value. */
  private def undated(at: Int): Option[ExpenseCell] =
    Some(lines(at).cell(places.date.at))
      .filter(cell => dates.values(at).isEmpty && !cell.isUnclear)

  /** Nothing, or a word for a total; anything else may be a day. */
  private def inPlaceOfDay(at: Int): Option[String] =
    undated(at).filter(cell => cell.isBlank || ExpenseWords.hasTotal(cell.text)).map(_.text)

  /** Whether the row has neither a day nor a line nor any money, or tells a balance or a turnover:
    * in place of its day, or anywhere where it has no line.
    */
  private def isAside(at: Int): Boolean =
    undated(at).exists { cell =>
      val line = lines(at)
      val written = lineCell(line)
      val isEmpty = written.isEmpty && places.money.forall(of => line.cell(of.at).isEmpty)
      def isBalance = cell.isBlank && (written.isBlank || ExpenseWords.hasBalance(written.text)) &&
        line.cells.values.exists(of => ExpenseWords.hasBalance(of.text))
      isEmpty || ExpenseWords.hasBalance(cell.text) || isBalance
    }

  private def notes(
      found: ExpenseTotals,
      rows: Vector[ExpenseRow],
      aside: Vector[Int],
      sign: Option[Int]
  ): Vector[ExpenseNote] =
    val apart = (aside ++ found.aside).sorted
    val unknown = rows.filter(row => isUnknown(row.currency)).map(_.at)
    otherForms ++ notRead(found.places, rows) ++
      inFund.flatMap(column => unknownSigns(column.heading, found.places, sign)) ++
      Option.when(unknown.nonEmpty)(ExpenseNote.UnknownCurrency(unknown)) ++
      inFund
        .filter(_.allMarks.nonEmpty)
        .map(column => ExpenseNote.MarksInFund(column.heading, column.allMarks)) ++
      Option.when(apart.nonEmpty)(ExpenseNote.Aside(apart)) ++
      severalFunds(found.places)

  private def severalFunds(kept: Vector[Int]): Vector[ExpenseNote] =
    val money = amounts +: (received ++ inFund).toVector
    val rows = kept.filter(at => money.exists(_.hasMoney(at)))
    places.otherFunds.flatMap(column =>
      ExpenseFunds.several(column.name, rows.map(lines(_).cell(column.at)))
    )

  private def isUnknown(told: Told[?]): Boolean = told match
    case Told.Unknown(_) => true
    case _               => false

  private def otherForms: Vector[ExpenseNote] =
    val ofAmounts = (amounts +: (received ++ inFund).toVector).filter(_.hasOtherForms)
    (Option.when(dates.hasOtherForms)(places.date.name).toVector ++ ofAmounts.map(_.heading))
      .map(ExpenseNote.OtherForms(_))

  private def unknownSigns(
      heading: String,
      kept: Vector[Int],
      sign: Option[Int]
  ): Option[ExpenseNote] =
    val rows = kept.filter(isUnsigned(_, sign))
    Option.when(rows.nonEmpty)(ExpenseNote.UnknownSign(heading, rows.map(lines(_).at)))

  private def notRead(kept: Vector[Int], rows: Vector[ExpenseRow]): Vector[ExpenseNote] =
    def at(heading: String, isUnread: Int => Boolean): Option[ExpenseNote] =
      told(heading, kept.filter(isUnread).map(lines(_).at))
    def told(heading: String, rows: Vector[Int]): Option[ExpenseNote] =
      Option.when(rows.nonEmpty)(ExpenseNote.NotRead(heading, rows))
    def unknown(column: Option[ChosenColumn], of: ExpenseRow => Told[?]): Option[ExpenseNote] =
      column.flatMap(one => told(one.name, rows.filter(row => isUnknown(of(row))).map(_.at)))
    at(places.date.name, dates.isUnread).toVector ++
      at(places.amount.name, row => amounts.isUnread(row) || hasBoth(row)) ++
      received.flatMap(column => at(column.heading, column.isUnread)) ++
      places.line.flatMap(of => at(of.name, lines(_).cell(of.at).isUnclear)) ++
      inFund.flatMap(column => at(column.heading, column.isUnread)) ++
      unknown(places.fund, _.fund) ++ unknown(places.year, _.year)
