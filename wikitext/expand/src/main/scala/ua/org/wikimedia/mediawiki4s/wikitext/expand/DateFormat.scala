package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.time.{Month, ZonedDateTime}
import java.util.Locale

/** The names of months and days in a language: a month by its number from 1, a day by its number
  * from 0, a Sunday.
  */
private[expand] trait TimeNames:
  def month(number: Int): String

  /** As it stands after a day: `березня`. */
  def monthOf(number: Int): String
  def monthShort(number: Int): String
  def day(number: Int): String
  def dayShort(number: Int): String

/** Writes a time by a format, as `Language::sprintfDate`: a letter stands for a part of the time,
  * one or two after an `x` too, and a text in quotes for itself.
  */
private[expand] object DateFormat:

  /** `number` writes a number as the language does. */
  def written(
      format: String,
      time: ZonedDateTime,
      names: TimeNames,
      number: String => String
  ): String = DateFormat(format, time, names, number).written

  /** What a code stands for: a number may be written in Roman ones, a word may not. */
  private enum Part:
    case Word(text: String)
    case Number(text: String)

  import Part.{Number, Word}

  private def dayOfWeek(time: ZonedDateTime): Int = time.getDayOfWeek.getValue % DaysOfWeek

  private def number(value: ZonedDateTime => Long): (ZonedDateTime, TimeNames) => Part =
    (time, _) => Number(value(time).toString)

  /** One of at least `digits` digits. */
  private def padded(digits: Int)(value: ZonedDateTime => Int): (ZonedDateTime, TimeNames) => Part =
    (time, _) => Number(paddedTo(digits, value(time)))

  private def paddedTo(digits: Int, value: Int): String =
    value.toString.reverse.padTo(digits, '0').reverse

  private def word(
      value: (ZonedDateTime, TimeNames) => String
  ): (ZonedDateTime, TimeNames) => Part =
    (time, names) => Word(value(time, names))

  private def hourOfHalfDay(time: ZonedDateTime): Int =
    val hour = time.getHour % HalfDay
    if hour == 0 then HalfDay else hour

  private def halfOfDay(time: ZonedDateTime): String = if time.getHour < HalfDay then "am" else "pm"

  /** A form of `java.time`, in English. */
  private def formed(form: String): (ZonedDateTime, TimeNames) => Part =
    val formatter = DateTimeFormatter.ofPattern(form, Locale.ENGLISH)
    word((time, _) => time.format(formatter))

  private def flag(isSet: Boolean): Long = if isSet then 1 else 0

  /** The year of Thailand's calendar, which has the same months and days, and which began in April
    * from 1912 to 1940.
    */
  private def thaiYear(time: ZonedDateTime): Int =
    val isOfOldYear = FromApril.contains(time.getYear) && time.getMonthValue <= Month.MARCH.getValue
    time.getYear + ThaiYears - (if isOfOldYear then 1 else 0)

  private val ThaiYears = 543
  private val FromApril = 1912 to 1940

  private val DaysOfWeek = 7
  private val HalfDay = 12
  private val Pair = 2
  private val YearDigits = 4
  private val Century = 100

  private val ByCode: Map[String, (ZonedDateTime, TimeNames) => Part] = Map(
    // Days.
    "d" -> padded(Pair)(_.getDayOfMonth),
    "j" -> number(_.getDayOfMonth),
    "D" -> word((time, names) => names.dayShort(dayOfWeek(time))),
    "l" -> word((time, names) => names.day(dayOfWeek(time))),
    "w" -> number(dayOfWeek(_)),
    "N" -> number(_.getDayOfWeek.getValue),
    "z" -> number(_.getDayOfYear - 1),
    "W" -> padded(Pair)(_.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)),
    // Months.
    "m" -> padded(Pair)(_.getMonthValue),
    "n" -> number(_.getMonthValue),
    "F" -> word((time, names) => names.month(time.getMonthValue)),
    "xg" -> word((time, names) => names.monthOf(time.getMonthValue)),
    "M" -> word((time, names) => names.monthShort(time.getMonthValue)),
    "t" -> number(_.toLocalDate.lengthOfMonth),
    // Years.
    "Y" -> padded(YearDigits)(_.getYear),
    "y" -> padded(Pair)(_.getYear % Century),
    "L" -> number(time => flag(time.toLocalDate.isLeapYear)),
    "o" -> number(_.get(IsoFields.WEEK_BASED_YEAR)),
    "xkY" -> number(thaiYear(_)),
    // Hours.
    "a" -> word((time, _) => halfOfDay(time)),
    "A" -> word((time, _) => halfOfDay(time).toUpperCase(Locale.ROOT)),
    "g" -> number(hourOfHalfDay(_)),
    "h" -> padded(Pair)(hourOfHalfDay),
    "G" -> number(_.getHour),
    "H" -> padded(Pair)(_.getHour),
    "i" -> padded(Pair)(_.getMinute),
    "s" -> padded(Pair)(_.getSecond),
    // Zones.
    "e" -> word((time, _) => PhpZones.name(time)),
    "T" -> word((time, _) => PhpZones.shortName(time)),
    "O" -> formed("xx"),
    "P" -> formed("xxx"),
    "Z" -> number(_.getOffset.getTotalSeconds),
    "I" -> number(time => flag(time.getZone.getRules.isDaylightSavings(time.toInstant))),
    // Whole ones.
    "c" -> formed("uuuu-MM-dd'T'HH:mm:ssxxx"),
    "r" -> formed("EEE, dd MMM uuuu HH:mm:ss xx"),
    "U" -> number(_.toEpochSecond)
  )

  /** The letters after an `x` for which one more letter tells which part of another calendar. */
  private val CalendarLetters = "ijkmot"

  /** The parts of the calendars of Iran, Israel, Islam, Taiwan and Japan. */
  private val OfOtherCalendars: Set[String] =
    ("xij xiF xin xiY xiy xit xiz xjx xjj xjF xjn xjt xjY xmj xmF xmn xmY xoY xtY"
      .split(' '))
      .toSet

/** One time that is written. */
private final class DateFormat(
    format: String,
    time: ZonedDateTime,
    names: TimeNames,
    number: String => String
):

  import DateFormat.{ByCode, CalendarLetters, OfOtherCalendars, Part}

  private val out = StringBuilder()
  // scalafix:off DisableSyntax.var
  private var at = 0
  private var isNextPlain = false
  private var isPlain = false
  private var isNextRoman = false
  // scalafix:on DisableSyntax.var

  def written: String =
    while at < format.length do write(nextCode())
    out.result()

  private def next(): Char =
    at += 1
    format.charAt(at - 1)

  private def hasNext: Boolean = at < format.length

  private def nextCode(): String =
    val first = next()
    if first != 'x' || !hasNext then first.toString
    else
      val second = next()
      if CalendarLetters.contains(second) && hasNext then s"x$second${next()}" else s"x$second"

  private def write(code: String): Unit = code match
    case "xx"                             => out += 'x'
    case "xn"                             => isNextPlain = true
    case "xN"                             => isPlain = !isPlain
    case "xr"                             => isNextRoman = true
    case "\\"                             => out += (if hasNext then next() else '\\')
    case "\""                             => writeQuoted()
    case "xh"                             => throw Times.NotHere
    case other if OfOtherCalendars(other) => throw Times.NotHere
    case known if ByCode.contains(known)  => writePart(ByCode(known)(time, names))
    case other                            => out += other.last

  /** What stands before the next `"`, or that one alone when it is the last. */
  private def writeQuoted(): Unit =
    val end = format.indexOf('"', at)
    if end < 0 then out += '"'
    else
      out ++= format.substring(at, end)
      at = end + 1

  private def writePart(part: Part): Unit = part match
    case Part.Word(text)   => out ++= text
    case Part.Number(text) =>
      if isPlain || isNextPlain then
        isNextPlain = false
        out ++= text
      else if isNextRoman then
        isNextRoman = false
        out ++= Roman.written(text.toLong)
      else out ++= number(text)

/** Roman numbers as MediaWiki writes them (`Language::romanNumeral`). */
private[expand] object Roman:

  private val Largest = 10_000L

  private val Digits = Vector(
    1000L -> "M",
    900L -> "CM",
    500L -> "D",
    400L -> "CD",
    100L -> "C",
    90L -> "XC",
    50L -> "L",
    40L -> "XL",
    10L -> "X",
    9L -> "IX",
    5L -> "V",
    4L -> "IV",
    1L -> "I"
  )

  /** `number` in Roman digits, or as it is when it has none or too many. */
  def written(number: Long): String =
    if number <= 0 || number > Largest then number.toString
    else
      val (_, digits) = Digits.foldLeft(number -> ""):
        case ((rest, before), (value, digit)) =>
          (rest % value, before + digit * (rest / value).toInt)
      digits
