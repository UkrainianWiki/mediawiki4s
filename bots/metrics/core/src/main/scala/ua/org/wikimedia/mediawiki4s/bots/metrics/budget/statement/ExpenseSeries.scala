package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.time.LocalDate

/** The dates of a column with these `cells`, and what is to be asked of them. */
private[budget] final class DateSeries(
    heading: String,
    cells: Vector[ExpenseCell],
    order: Option[DateOrder],
    trueDates: Option[TrueDates]
):

  private val readings =
    cells.map(ExpenseDates.read(_, isTurned = trueDates.contains(TrueDates.Turned)))
  private val read = ColumnReading(readings, order)

  val values: Vector[Option[LocalDate]] = read.values

  def isUnread(at: Int): Boolean = read.isUnread(at)
  def hasOtherForms: Boolean = read.hasOtherForms

  def asked: Vector[ExpenseQuestion] =
    read.asked.map(at => ExpenseQuestion.DayOrMonth(heading, cells(at).shown)).toVector ++ turned

  /** Where dates that may have been turned stand beside texts that such a program leaves. */
  private def turned: Option[ExpenseQuestion] =
    val text = cells.zip(readings).collectFirst {
      case (cell, CellReading.Sure(_, Some(_))) if cell.date.isEmpty => cell.shown
    }
    for
      day <- cells.flatMap(_.date).find(day => ExpenseDates.turned(day) != day)
      left <- text
      if trueDates.isEmpty
    yield ExpenseQuestion.TurnedDates(heading, day.toString, left)

/** The amounts of a column, as they are written. */
private[budget] final class AmountSeries(
    val heading: String,
    cells: Vector[ExpenseCell],
    decimal: Option[Char]
):

  private val written: Vector[AmountCell] = cells.map(ExpenseAmounts.read)
  private val read = ColumnReading(written.map(_.reading), decimal)

  val values: Vector[Option[BigDecimal]] = read.values

  /** Less than, equal to or more than zero, also where the amount could be read in two ways. */
  private val signs: Vector[Option[Int]] =
    written.map(cell => ExpenseAmounts.sign(cell.reading))

  def cell(at: Int): ExpenseCell = cells(at)

  /** Whether an amount other than zero stands there. */
  def hasMoney(at: Int): Boolean = signs(at).exists(_ != 0)

  def marks(at: Int): Vector[String] = written(at).marks
  def allMarks: Vector[String] = written.flatMap(_.marks).distinct

  def isUnread(at: Int): Boolean = read.isUnread(at)
  def hasOtherForms: Boolean = read.hasOtherForms

  def asked: Vector[ExpenseQuestion] =
    read.asked.map(at => ExpenseQuestion.Thousands(heading, cells(at).shown)).toVector

  /** Whether more than half of the amounts at these places are negative, zeros left out. */
  def isMostlyNegative(places: Vector[Int]): Boolean =
    val some = places.flatMap(signs).filter(_ != 0)
    val negative = some.count(_ < 0)
    negative + negative > some.size

  /** Where one of the amounts at these places is negative. */
  def askedOfSigns(places: Vector[Int]): Option[ExpenseQuestion] =
    places
      .find(signs(_).exists(_ < 0))
      .map(at => ExpenseQuestion.Negative(heading, cells(at).shown))
