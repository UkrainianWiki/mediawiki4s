package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** Where the chosen columns stand. */
private[budget] final case class ExpensePlaces(
    date: Int,
    amount: Int,
    line: Int,
    currency: Option[Int],
    inFund: Option[Int],
    fund: Option[Int],
    year: Option[Int]
)

private[budget] object ExpensePlaces:

  def of(file: String, head: ExpenseHead, columns: Columns): Either[ExpenseProblem, ExpensePlaces] =
    def optional(name: Option[String]): Either[ExpenseProblem, Option[Int]] =
      name.fold(Right(None))(head.find(file, _).map(Some(_)))
    for
      date <- head.find(file, columns.date)
      amount <- head.find(file, columns.amount)
      line <- head.find(file, columns.line)
      currency <- optional(columns.currency)
      inFund <- optional(columns.inFund)
      fund <- optional(columns.fund)
      year <- optional(columns.year)
    yield ExpensePlaces(date, amount, line, currency, inFund, fund, year)

/** Reads the rows of a table by its chosen columns alone. */
private[budget] object ExpenseRows:

  def read(
      file: String,
      grid: ExpenseGrid,
      columns: Columns
  ): Either[ExpenseProblem, ExpensesRead] =
    val head = ExpenseHead.having(grid, names(columns))
    ExpensePlaces.of(file, head, columns).flatMap { places =>
      val needed = Vector(places.date, places.amount, places.line) ++ places.inFund
      val lines = grid.lines
        .drop(head.line + 1)
        .filterNot(line => needed.forall(line.cell(_).isEmpty))
      ExpenseRows(lines, places, columns).read(file, grid.notes)
    }

  private def names(columns: Columns): Vector[String] =
    Vector(columns.date, columns.amount, columns.line) ++
      columns.currency ++ columns.inFund ++ columns.fund ++ columns.year

  /** What is asked of a column of dates. */
  def askedOfDates(
      heading: String,
      cells: Vector[ExpenseCell],
      dates: ColumnReading[?, ?]
  ): Vector[ExpenseQuestion] =
    dates.asked.map(at => ExpenseQuestion.DayOrMonth(heading, cells(at).shown)).toVector

  def askedOfAmounts(
      heading: String,
      cells: Vector[ExpenseCell],
      amounts: ColumnReading[?, ?]
  ): Vector[ExpenseQuestion] =
    amounts.asked.map(at => ExpenseQuestion.Thousands(heading, cells(at).shown)).toVector

  /** What is asked where no amount is above zero and some are below, by the signs that they have
    * whatever their marks mean.
    */
  def askedOfSigns(
      heading: String,
      cells: Vector[ExpenseCell],
      signs: Vector[Option[Int]]
  ): Option[ExpenseQuestion] =
    Option
      .when(signs.flatten.forall(_ <= 0))(signs.indexWhere(_.exists(_ < 0)))
      .filter(_ >= 0)
      .map(at => ExpenseQuestion.AllNegative(heading, cells(at).shown))

/** The `lines` below the headings that have something in the columns that are needed. */
private[budget] final class ExpenseRows(
    lines: Vector[ExpenseLine],
    places: ExpensePlaces,
    columns: Columns
):

  private def cells(column: Int): Vector[ExpenseCell] = lines.map(_.cell(column))

  private val dateCells = cells(places.date)
  private val amountCells = cells(places.amount)

  private val currencies: Vector[Option[String]] =
    places.currency.fold(lines.map(_ => None))(cells(_).map(filled(_).map(currency)))

  private val dates = ColumnReading(dateCells.map(ExpenseDates.read), columns.dates)
  private val amounts = ColumnReading(
    amountCells.zip(currencies).map((cell, currency) => ExpenseAmounts.read(cell, currency)),
    columns.decimal
  )
  // Its currency is the fund's, not the row's.
  private val inFund = places.inFund.map(at =>
    ColumnReading(cells(at).map(ExpenseAmounts.read(_, None)), columns.decimal)
  )

  def read(file: String, notes: Vector[ExpenseNote]): Either[ExpenseProblem, ExpensesRead] =
    val asked = ExpenseRows.askedOfDates(columns.date, dateCells, dates) ++
      ExpenseRows.askedOfAmounts(columns.amount, amountCells, amounts) ++
      askedInFund
    Either.cond(asked.isEmpty, result(notes), ExpenseProblem.Unanswered(file, asked))

  private def askedInFund: Vector[ExpenseQuestion] =
    for
      heading <- columns.inFund.toVector
      at <- places.inFund.toVector
      amounts <- inFund.toVector
      question <- ExpenseRows.askedOfAmounts(heading, cells(at), amounts)
    yield question

  private def result(notes: Vector[ExpenseNote]): ExpensesRead =
    val found = ExpenseTotals.of(lines.indices.map(rowAt).toVector, inPlaceOfDay)
    val kept = found.places
    ExpensesRead(
      rows = found.rows,
      totals = found.totals,
      asked = ExpenseRows
        .askedOfSigns(
          columns.amount,
          kept.map(amountCells),
          kept.map(amounts.values(_).map(_.signum))
        )
        .toVector,
      notes = notes ++ otherForms ++ notRead(kept)
    )

  private def rowAt(at: Int): ExpenseRow =
    val line = lines(at)
    ExpenseRow(
      at = line.at,
      date = dates.values(at),
      amount = amounts.values(at),
      currency = currencies(at),
      inFund = inFund.flatMap(_.values(at)),
      fund = places.fund.flatMap(column => filled(line.cell(column))),
      written = filled(line.cell(places.line)).getOrElse(""),
      year = places.year.flatMap(column => ExpenseYear.of(line.cell(column).text))
    )

  /** Nothing, or a word for a total; anything else may be a day. */
  private def inPlaceOfDay(at: Int): Option[String] =
    Some(dateCells(at))
      .filter(cell => dates.values(at).isEmpty && !cell.isUnclear)
      .map(_.text)
      .filter(text => PublishedText.isBlank(text) || ExpenseWords.hasTotal(text))

  private def otherForms: Vector[ExpenseNote] =
    val named =
      Vector(columns.date -> dates, columns.amount -> amounts) ++ columns.inFund.zip(inFund)
    named.collect {
      case (heading, column) if column.hasOtherForms => ExpenseNote.OtherForms(heading)
    }

  private def notRead(kept: Vector[Int]): Vector[ExpenseNote] =
    def told(heading: String, isUnread: Int => Boolean): Option[ExpenseNote] =
      Option(kept.filter(isUnread).map(lines(_).at))
        .filter(_.nonEmpty)
        .map(ExpenseNote.NotRead(heading, _))
    val years = columns.year.zip(places.year).flatMap { (heading, column) =>
      told(
        heading,
        at =>
          val cell = lines(at).cell(column)
          cell.isUnclear || (filled(cell).isDefined && ExpenseYear.of(cell.text).isEmpty)
      )
    }
    told(columns.date, dates.isUnread).toVector ++ told(columns.amount, amounts.isUnread) ++
      columns.inFund.zip(inFund).flatMap((heading, column) => told(heading, column.isUnread)) ++
      years

  private def filled(cell: ExpenseCell): Option[String] =
    Some(cell.text).filterNot(PublishedText.isBlank)

  /** A code in capitals; anything else as it is written. */
  private def currency(text: String): String =
    val code = text.toUpperCase(Locale.ROOT)
    if BudgetMoney.isKnown(code) then code else text
