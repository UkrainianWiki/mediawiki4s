package ua.org.wikimedia.mediawiki4s.item

import scala.annotation.tailrec

/** A date as Wikibase writes it.
  *
  * The year is the written one, in the value's own calendar and with the historical numbering: 1
  * BCE is -1. Nothing is converted. Wikidata's query service does convert: it writes 1 BCE as 0,
  * and moves a Julian date to the Gregorian calendar, where the last days of a year may be in the
  * next one ([[https://www.mediawiki.org/wiki/Wikibase/Indexing/RDF_Dump_Format RDF dump format]]).
  *
  * A date coarser than a year keeps its written year, which says no more than that the date is near
  * it: `+1900` with the precision of a century is written for the 19th and for the 20th century.
  *
  * @param year
  *   0 when it is written so, which Wikibase should not do
  * @param month
  *   as written, 0 where it is "unknown or insignificant"
  *   ([[https://doc.wikimedia.org/Wikibase/master/php/docs_topics_json.html Wikibase's JSON]]).
  *   Whether it means anything is [[monthKnown]]; the same goes for `day` and [[dayKnown]]
  * @param precision
  *   one of [[TimePrecision]]
  */
final case class TimeValue(year: Long, month: Int, day: Int, precision: Int, calendar: Calendar):

  def yearKnown: Boolean = precision >= TimePrecision.Year
  def monthKnown: Boolean = precision >= TimePrecision.Month && month > 0
  def dayKnown: Boolean = precision >= TimePrecision.Day && day > 0

  /** Whether both say the same: month and day count only as far as the precision reaches. */
  def sameDate(other: TimeValue): Boolean =
    year == other.year && precision == other.precision && calendar == other.calendar &&
      (precision < TimePrecision.Month || month == other.month) &&
      (precision < TimePrecision.Day || day == other.day)

object TimeValue:

  /** The most that Wikibase writes: 16 digits. */
  val LongestYear: Long = 9999999999999999L

  /** The date that the fields `time` (`+1956-11-25T00:00:00Z`), `precision` and `calendarmodel` of
    * a value give, `None` when they are no date or its calendar is none of [[Calendar]]. The time
    * of day, which Wikibase does not use, is not kept.
    */
  def parse(time: String, precision: Int, calendarModel: String): Option[TimeValue] =
    val dash = time.indexOf('-', 1)
    for
      calendar <- Calendar.of(calendarModel)
      if precision >= TimePrecision.BillionYears && precision <= TimePrecision.Day
      if dash > 1 && dash - 1 <= YearDigits && isRest(time, dash)
      sign <- signOf(time.charAt(0))
      year <- number(time, 1, dash)
      month <- number(time, dash + MonthAt, dash + MonthAt + Digits)
      day <- number(time, dash + DayAt, dash + DayAt + Digits)
      if month <= Months && day <= Days && (month > 0 || day == 0)
    yield TimeValue(sign * year, month.toInt, day.toInt, precision, calendar)

  private def signOf(char: Char): Option[Long] = char match
    case '+' => Some(1L)
    case '-' => Some(-1L)
    case _   => None

  /** Whether what begins at `from` is written as [[Rest]], with any digits for its zeros. */
  private def isRest(time: String, from: Int): Boolean =
    time.length - from == Rest.length && Rest.indices.forall: at =>
      val char = time.charAt(from + at)
      if Rest.charAt(at) == '0' then isDigit(char) else char == Rest.charAt(at)

  private def number(text: String, from: Int, until: Int): Option[Long] =
    @tailrec
    def go(at: Int, before: Long): Option[Long] =
      if at == until then Some(before)
      else if !isDigit(text.charAt(at)) then None
      else go(at + 1, before * Decimal + (text.charAt(at) - '0'))
    go(from, 0)

  private def isDigit(char: Char): Boolean = char >= '0' && char <= '9'

  private val Rest = "-00-00T00:00:00Z"
  private val MonthAt = 1
  private val DayAt = 4

  /** Of a month or a day. */
  private val Digits = 2
  private val YearDigits = 16
  private val Months = 12
  private val Days = 31
  private val Decimal = 10

/** The calendars that Wikibase supports.
  *
  * @param model
  *   how a value names it
  */
enum Calendar(val model: String):
  case Gregorian extends Calendar("http://www.wikidata.org/entity/Q1985727")
  case Julian extends Calendar("http://www.wikidata.org/entity/Q1985786")

object Calendar:

  def of(model: String): Option[Calendar] =
    if model == Gregorian.model then Some(Gregorian)
    else if model == Julian.model then Some(Julian)
    else None

/** How exact a [[TimeValue]] is, from the coarsest to the finest, by Wikibase's numbers. */
object TimePrecision:
  val BillionYears: Int = 0
  val HundredMillionYears: Int = 1
  val TenMillionYears: Int = 2
  val MillionYears: Int = 3
  val HundredThousandYears: Int = 4
  val TenThousandYears: Int = 5
  val Millennium: Int = 6
  val Century: Int = 7
  val Decade: Int = 8
  val Year: Int = 9
  val Month: Int = 10
  val Day: Int = 11
