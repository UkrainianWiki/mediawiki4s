package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.time.LocalDate

import scala.math.BigDecimal.RoundingMode
import scala.util.Try

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.CellAmount
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** What a cell can be read as, `F` being the forms that a value may be written in. */
private[budget] enum CellReading[A, F]:
  case Blank()
  case Unread()

  /** Only one value; `form` where it tells how the others of its column are written. */
  case Sure(value: A, form: Option[F])

  /** One value or another, by the form. */
  case Open(by: F => A)

/** The values of a column, whose sure ones tell how the others are written unless a person has
  * `chosen`.
  */
private[budget] final class ColumnReading[A, F](
    readings: Vector[CellReading[A, F]],
    chosen: Option[F]
):

  import CellReading.*

  private val forms: Set[F] = readings.collect { case Sure(_, Some(form)) => form }.toSet

  private val form: Option[F] = chosen.orElse(forms.headOption.filter(_ => forms.sizeIs == 1))

  private val firstOpen: Option[Int] = readings.zipWithIndex.collectFirst { case (Open(_), at) =>
    at
  }

  /** The place of the first value that nobody has told how to read. */
  val asked: Option[Int] = firstOpen.filter(_ => form.isEmpty)

  /** Whether the open values were read by another form than some that are sure. */
  val hasOtherForms: Boolean = firstOpen.isDefined && form.exists(of => forms.exists(_ != of))

  val values: Vector[Option[A]] = readings.map {
    case Sure(value, _)     => Some(value)
    case Open(by)           => form.map(by)
    case Blank() | Unread() => None
  }

  /** Whether the cell at this place has something that is no value. */
  def isUnread(at: Int): Boolean = readings(at) match
    case Unread() => true
    case _        => false

private[budget] object ExpenseDates:

  import CellReading.*

  /** The time of a day with its zone; anything else after it may name somebody. */
  private val Time = ("""[T ,]+[0-9]{1,2}:[0-9]{2}(?::[0-9]{2}(?:[.,][0-9]{1,9})?)?""" +
    """(?: ?[AaPp]\.?[Mm]\.?)?""" +
    """(?: ?(?:Z|(?:UTC|GMT)?[+-][0-9]{1,2}(?::?[0-9]{2})?|UTC|GMT|EES?T))?$""").r
  private val YearFirst = """([0-9]{4})([-/.])([0-9]{1,2})\2([0-9]{1,2})""".r
  private val WithPoints = """([0-9]{1,2})\.([0-9]{1,2})\.([0-9]{4}|[0-9]{2})""".r
  private val EitherWay = """([0-9]{1,2})([-/])([0-9]{1,2})\2([0-9]{4}|[0-9]{2})""".r

  private val ThisCentury = 2000
  private val ShortYear = 2

  /** The date of a `cell`; one that a workbook has as a date is `turned` where day and month may
    * have been changed.
    */
  def read(cell: ExpenseCell, isTurned: Boolean): CellReading[LocalDate, DateOrder] =
    val text = Time.replaceFirstIn(PublishedText.shortLine(cell.text), "")
    if cell.isUnclear then Unread()
    else if cell.date.isDefined then
      sure(cell.date.map(day => if isTurned then turned(day) else day))
    else if cell.isBlank then Blank()
    else
      text match
        case YearFirst(year, _, month, day) => sure(date(year, month, day))
        case WithPoints(day, month, year)   => sure(date(year, month, day))
        case EitherWay(one, _, other, year) =>
          (date(year, other, one), date(year, one, other)) match
            case (Some(dayFirst), Some(monthFirst)) if dayFirst != monthFirst =>
              Open {
                case DateOrder.DayFirst   => dayFirst
                case DateOrder.MonthFirst => monthFirst
              }
            case (Some(same), Some(_)) => Sure(same, None)
            case (Some(day), None)     => Sure(day, Some(DateOrder.DayFirst))
            case (None, Some(day))     => Sure(day, Some(DateOrder.MonthFirst))
            case _                     => Unread()
        case _ => Unread()

  /** With day and month changed, or the same where that is no day. */
  def turned(day: LocalDate): LocalDate =
    Try(LocalDate.of(day.getYear, day.getDayOfMonth, day.getMonthValue)).getOrElse(day)

  private def sure(date: Option[LocalDate]): CellReading[LocalDate, DateOrder] =
    date.fold(Unread())(Sure(_, None))

  private def date(year: String, month: String, day: String): Option[LocalDate] =
    val whole = if year.length == ShortYear then ThisCentury + year.toInt else year.toInt
    Try(LocalDate.of(whole, month.toInt, day.toInt)).toOption

/** What a cell says of an amount, with the marks of money that stood beside it. */
private[budget] final case class AmountCell(
    reading: CellReading[BigDecimal, Char],
    marks: Vector[String]
)

/** Amounts as [[CellAmount]] reads them, and those in brackets, which are negative. The form is the
  * mark before the decimals.
  */
private[budget] object ExpenseAmounts:

  import CellReading.*

  private val Point = '.'
  private val Comma = ','

  private val InBrackets = """\((.+)\)""".r
  private val EitherWay = """-?[1-9][0-9]{0,2}[.,][0-9]{3}""".r

  /** A cell that is merged with one above is blank: that one has the amount. */
  def read(cell: ExpenseCell): AmountCell =
    if cell.isUnclear || cell.date.isDefined then unmarked(Unread())
    else if cell.isCovered || cell.isBlank then unmarked(Blank())
    else if cell.number.isDefined then
      AmountCell(cell.number.fold(Unread())(Sure(_, None)), cell.marks)
    else
      val outside = ExpenseMoney.split(cell.shown.replace('−', '-'))
      outside.text match
        case InBrackets(text) =>
          val inside = ExpenseMoney.split(text)
          val reading = written(inside.text) match
            case Sure(amount, form) if amount.signum >= 0 => Sure(-amount, form)
            case Open(by) if !inside.text.contains('-')   => Open(by.andThen(-_))
            case _                                        => Unread()
          AmountCell(reading, (outside.marks ++ inside.marks).distinct)
        case text => AmountCell(written(text), outside.marks.distinct)

  private def unmarked(reading: CellReading[BigDecimal, Char]): AmountCell =
    AmountCell(reading, Vector.empty)

  /** The sign of an amount, the same however its marks are read. */
  def sign(reading: CellReading[BigDecimal, Char]): Option[Int] = reading match
    case Sure(amount, _)    => Some(amount.signum)
    case Open(by)           => Some(by(Point).signum)
    case Blank() | Unread() => None

  private def written(text: String): CellReading[BigDecimal, Char] = text match
    case EitherWay() =>
      val asDecimal = BigDecimal(text.replace(Comma, Point))
      val asWhole = BigDecimal(text.filterNot(mark => mark == Comma || mark == Point))
      Open(mark => if text.contains(mark) then asDecimal else asWhole)
    case _ => CellAmount.read(text, None).fold(Unread())(Sure(_, decimalMark(text)))

  /** The last of two marks, or the only one; one that is there several times is of the thousands.
    */
  private def decimalMark(text: String): Option[Char] =
    val marks = text.filter(mark => mark == Comma || mark == Point)
    marks.lastOption.map { last =>
      if marks.count(_ == last) == 1 then last else if last == Comma then Point else Comma
    }

/** What a cell looks like, whatever its column is called. */
private[budget] enum ExpenseLook:
  case Date, Year, Currency, Amount

private[budget] object ExpenseLook:

  /** So many digits without a mark, or any that begin with a zero, are the number of a person, a
    * document or an account, however they are parted.
    */
  private val Code = """[0-9]{8,}|0[0-9]+""".r

  private val YearsOfNow = 2000 to 2099

  /** `None` for a cell that is empty or anything else, a name perhaps. */
  def of(cell: ExpenseCell): Option[ExpenseLook] =
    val text = PublishedText.shortLine(cell.text)
    if cell.isBlank || cell.isUnclear || Code.matches(text.replace(" ", "")) then None
    else if isValue(ExpenseDates.read(cell, isTurned = false)) then Some(Date)
    else if ExpenseYear.of(text).exists(YearsOfNow.contains) then Some(Year)
    else if ExpenseMoney.isMark(text) then Some(Currency)
    else Option.when(isValue(ExpenseAmounts.read(cell).reading))(Amount)

  private def isValue[A, F](reading: CellReading[A, F]): Boolean = reading match
    case CellReading.Sure(_, _) | CellReading.Open(_) => true
    case CellReading.Blank() | CellReading.Unread()   => false

private[budget] object ExpenseYear:

  def of(text: String): Option[Int] = text match
    case InputFile.FourDigits(year) => Some(year.toInt)
    case _                          => None

/** What a cell has for a budget line. */
private[budget] object ExpenseLineCell:

  /** A workbook may keep 2.1 as `2.1000000000000001`. */
  private val MostDecimals = 10

  def of(cell: ExpenseCell): LineCell =
    cell.date
      .map(LineCell.Day(_))
      .orElse(cell.number.map(_ => LineCell.Number))
      .getOrElse(LineCell.Text)

  /** The text, a number as a person sees it, and a date as `2026-03-01`. */
  def written(cell: ExpenseCell): String =
    cell.date
      .map(_.toString)
      .orElse(cell.number.map(plain))
      .getOrElse(cell.text)

  private def plain(number: BigDecimal): String =
    number
      .setScale(MostDecimals, RoundingMode.HALF_UP)
      .bigDecimal
      .stripTrailingZeros
      .toPlainString
