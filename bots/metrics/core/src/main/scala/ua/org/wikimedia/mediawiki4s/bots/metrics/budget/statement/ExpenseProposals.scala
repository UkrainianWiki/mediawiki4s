package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** What each column of a table may be, by the words of its heading and by its values. */
private[budget] object ExpenseProposals:

  import ExpenseColumn.*

  /** The rows from which it is told what a column looks like. */
  private val Looked = 1000

  private val MostExamples = 3

  private final class Column(
      val of: NamedColumn,
      val cells: Vector[ExpenseCell]
  ):

    /** Which of the [[PaymentColumns]] it is by its heading. */
    val describing: Option[ExpenseColumn] = ExpenseWords.describing(of.heading)

    private val isPrivate: Boolean =
      describing.isDefined || ExpenseWords.isPrivate(of.heading)

    /** What half of the cells look like; nothing is told of a private column. */
    val look: Option[ExpenseLook] = if isPrivate then None else lookOf(cells)

    val word: Option[ExpenseColumn] =
      if isPrivate then None else ExpenseWords.column(of.heading)

    val isBlank: Boolean = cells.forall(_.isBlank)

    /** Whether its values may be shown where it is not proposed: by a word for money or a year. A
      * day may be anybody's.
      */
    val isHarmless: Boolean = word.exists(of => of != Date && lookFor(of).isDefined)

    /** Whether all its values are short numbers, which may be shown whatever its heading is: a
      * person has to see that a column has the codes of accounts, such as 311, and not sums.
      */
    lazy val isPlain: Boolean =
      !isPrivate && !ExpenseWords.isOfPerson(of.heading) && !isBlank && cells.forall(cell =>
        cell.isBlank || isShortNumber(cell)
      )

  /** At most seven digits before the point, which are too few for the number of a person, a phone
    * or an account, and none that begins with a zero.
    */
  private val ShortNumber =
    """[-−+]?(?:0|[1-9][0-9]{0,6}|[1-9][0-9]{0,2} [0-9]{3}|[1-9] [0-9]{3} [0-9]{3})(?:[.,][0-9]{1,4})?""".r

  private val AboveShort = BigDecimal(10_000_000)

  private def isShortNumber(cell: ExpenseCell): Boolean =
    !cell.isUnclear && cell.date.isEmpty &&
      // What a workbook reckoned may have many digits after the point.
      (cell.number.exists(_.abs < AboveShort) ||
        ShortNumber.matches(PublishedText.shortLine(cell.text)))

  /** Where nobody told of a `head` and none is known, the columns by their letters. */
  def of(
      file: String,
      grid: ExpenseGrid,
      head: Option[HeadRow]
  ): Either[ExpenseProblem, ExpenseHeadings] =
    head match
      case Some(told) =>
        ExpenseHead.told(file, grid, told).map(offered(head, grid, _))
      case None =>
        val known = ExpenseHead.known(grid)
        val row = known.flatMap(_.row).map(HeadRow.At(_))
        Right(offered(row, grid, known.getOrElse(ExpenseHead.lettered(grid))))

  private def offered(
      row: Option[HeadRow],
      grid: ExpenseGrid,
      head: ExpenseHead
  ): ExpenseHeadings =
    val lines = grid.lines.filter(head.hasBelow)
    val columns = head.columns.map(of => Column(of, lines.map(_.cell(of.at))))
    val proposed = proposals(columns)
    ExpenseHeadings(row, grid.separator, headings(columns, proposed), notes(columns, proposed))

  /** Of every column with a word for the fund, whether or not it is proposed. Where a column is
    * proposed as the day, a row without one is left out: it may add up others.
    */
  private def notes(
      columns: Vector[Column],
      proposed: Map[Int, ExpenseColumn]
  ): Vector[ExpenseNote] =
    val money = columns
      .filter(column => (column.word ++ proposed.get(column.of.at)).exists(isMoney))
      .map(amountsOf)
    val days = columns.find(column => proposed.get(column.of.at).contains(Date)).map(_.cells)
    def isExpense(at: Int): Boolean =
      money.exists(_.hasMoney(at)) && days.forall(cells => mayBeDay(cells(at)))
    columns.filter(_.word.contains(Fund)).flatMap { column =>
      val cells = column.cells.zipWithIndex.collect {
        case (cell, at) if isExpense(at) => cell
      }
      ExpenseFunds.several(column.of.name, cells)
    }

  private def amountsOf(column: Column): AmountSeries =
    AmountSeries(column.of.name, column.cells, None)

  private def mayBeDay(cell: ExpenseCell): Boolean =
    !cell.isBlank && !ExpenseWords.hasTotal(cell.text) && !ExpenseWords.hasBalance(cell.text)

  private def headings(
      columns: Vector[Column],
      proposed: Map[Int, ExpenseColumn]
  ): Vector[ExpenseHeading] =
    columns.map { column =>
      val proposal = proposed.get(column.of.at)
      ExpenseHeading(
        column.of.name,
        proposal,
        examples(column, proposal),
        asked(column, proposal.isDefined || column.isHarmless || column.isPlain)
      )
    }

  /** What half of the cells at least look like: a table may have remarks, totals and balances. */
  private def lookOf(cells: Vector[ExpenseCell]): Option[ExpenseLook] =
    val some = cells.iterator.filterNot(_.isBlank).take(Looked).map(ExpenseLook.of).toVector
    ExpenseLook.values.find { look =>
      val same = some.count(_.contains(look))
      same > 0 && same + same >= some.size
    }

  /** By a column's place: the first that has the word and the values for it, a kind of cost for the
    * line only where nothing else is; a day or an amount without a word where one column alone
    * looks like it. An empty column is proposed only where all with its word are empty. Of several
    * with a word for amounts none is proposed: a bank tells one in the currency of the payment, and
    * one in that of the account. Money received only beside a column of payments that it is a pair
    * with, and a debit only with such a credit where the table has any: both may be the accounts of
    * a sum in another column.
    */
  private def proposals(columns: Vector[Column]): Map[Int, ExpenseColumn] =
    def withWord(role: ExpenseColumn): Vector[Column] =
      val named = columns.filter(_.word.contains(role))
      val own = named.filterNot(of => role == Line && ExpenseWords.isKindOfCost(of.of.heading))
      val same = if own.isEmpty then named else own
      val filled = same.filterNot(_.isBlank)
      // Nothing may have been paid yet, or received.
      if filled.isEmpty then same
      else filled.filter(column => lookFor(role).forall(column.look.contains))
    val byWord = ExpenseColumn.values.toVector
      .flatMap(role =>
        withWord(role).headOption
          .filterNot(_ => role == Amount && withWord(role).sizeIs > 1)
          .map(_.of.at -> role)
      )
      .toMap
    val byLook = Vector(Date, Amount)
      .filter(withWord(_).isEmpty)
      .flatMap(role =>
        columns
          .filter(column => column.look == lookFor(role) && !byWord.contains(column.of.at)) match
          case Vector(one) => Some(one.of.at -> role)
          case _           => None
      )
    val found = byWord ++ byLook
    val paid = columns.filter(column => found.get(column.of.at).contains(Amount))
    // Where none of several is proposed, a person chooses among them.
    val maybePaid = if paid.isEmpty then withWord(Amount) else paid
    val rows = datedRows(columns)
    val received = columns.filter(column => found.get(column.of.at).contains(Received))
    val unpaired =
      received.filter(of => maybePaid.nonEmpty && !maybePaid.exists(isPair(_, of, rows)))
    val credits = columns.filter(column => column.word.contains(Received) && !column.isBlank)
    val debits = paid.filter(column =>
      ExpenseWords.isDebit(column.of.heading) && credits.nonEmpty &&
        !credits.exists(isPair(column, _, rows))
    )
    (found -- (unpaired ++ debits).map(_.of.at)) ++ described(columns)

  /** The places of the rows that may have a day in a column with a word for it, all where no such
    * column has a value: the others are balances, turnovers and totals.
    */
  private def datedRows(columns: Vector[Column]): Vector[Int] =
    val days = columns.filter(column => column.word.contains(Date) && !column.isBlank)
    columns.headOption.toVector
      .flatMap(_.cells.indices)
      .filter(at => days.isEmpty || days.exists(column => mayBeDay(column.cells(at))))

  /** Whether a row has money in one of the two or in the other, as what was paid and received. Two
    * that both have it in most of the `rows` are something else, as are credits that do not read as
    * amounts.
    */
  private def isPair(paid: Column, received: Column, rows: Vector[Int]): Boolean =
    val (one, other) = (amountsOf(paid), amountsOf(received))
    val some = rows.filter(at => one.hasMoney(at) || other.hasMoney(at))
    val both = some.count(at => one.hasMoney(at) && other.hasMoney(at))
    (received.isBlank || received.look.contains(ExpenseLook.Amount)) && both + both <= some.size

  /** The first of each of the [[PaymentColumns]] that has a value, or else the first. */
  private def described(columns: Vector[Column]): Map[Int, ExpenseColumn] =
    columns
      .filter(_.describing.isDefined)
      .groupBy(_.describing)
      .toVector
      .flatMap((role, same) =>
        role.zip(same.find(!_.isBlank).orElse(same.headOption)).map((of, one) => one.of.at -> of)
      )
      .toMap

  private def isMoney(role: ExpenseColumn): Boolean =
    lookFor(role).contains(ExpenseLook.Amount)

  private def lookFor(role: ExpenseColumn): Option[ExpenseLook] = role match
    case Date                                   => Some(ExpenseLook.Date)
    case Amount | InFund | Received             => Some(ExpenseLook.Amount)
    case Currency                               => Some(ExpenseLook.Currency)
    case Year                                   => Some(ExpenseLook.Year)
    case Line | Fund                            => None
    case Payee | Purpose | TaxNumber | Document => None
    case OwnAccount | OtherAccount              => None

  /** Only of a column that is proposed or harmless, and of one that looks like something only the
    * cells that do: another may hold a name. Of any other column only where all of it is plain.
    */
  private def examples(column: Column, proposal: Option[ExpenseColumn]): Vector[String] =
    val mayShow = column.look.isDefined && (proposal.isDefined || column.isHarmless)
    val isShown = proposal.exists(of => of == Line || of == Fund) || (!mayShow && column.isPlain)
    column.cells.iterator
      .filterNot(cell => cell.text.isEmpty || (column.isPlain && cell.isBlank))
      .filter(cell => isShown || (mayShow && ExpenseLook.of(cell) == column.look))
      .map(_.shown)
      .distinct
      .take(MostExamples)
      .toVector

  /** Of every column, since a person may choose any as the day or the sum, and is then to find the
    * question here; without an example where its values are not to be shown. One of the
    * [[PaymentColumns]] but the document's is never chosen so: [[Columns.showsPeople]].
    */
  private def asked(column: Column, isShown: Boolean): Vector[ExpenseQuestion] =
    if column.describing.exists(_ != Document) then Vector.empty
    else
      val ofDates = DateSeries(column.of.name, column.cells, None, None).asked
      val amounts = AmountSeries(column.of.name, column.cells, None)
      val ofAmounts = amounts.asked ++ amounts.askedOfSigns(column.cells.indices.toVector)
      def told(asked: Vector[ExpenseQuestion], look: ExpenseLook) =
        if isShown && column.look.contains(look) then asked else asked.map(_.withoutExample)
      told(ofDates, ExpenseLook.Date) ++ told(ofAmounts, ExpenseLook.Amount)
