package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import java.time.temporal.IsoFields.{WEEK_BASED_YEAR, WEEK_OF_WEEK_BASED_YEAR}
import java.time.{Instant, LocalDate}

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Buffer, LuaTable, Machine, Meter}

/** What LuaSandbox leaves of `loslib.c`, on a computer whose clock has the time zone UTC. */
private[lib] object OsLibrary:
  // The numbers of arguments
  // scalafix:off NoMagicNumber

  def open(machine: Machine, now: () => Instant): Unit =
    def seconds = now().getEpochSecond
    Libraries.table(machine, "os")(
      "date" -> (date(_, seconds)),
      "difftime" -> (arguments =>
        val from = arguments.number(1)
        val to = arguments.number(2, 0)
        Array(Num(Arithmetic.toLong(from).toDouble - Arithmetic.toLong(to).toDouble))
      ),
      "time" -> (arguments =>
        val time = if arguments.isNilOrNone(1) then Some(seconds) else timeOf(arguments)
        Array(time.fold(Nil)(value => Num(value.toDouble)))
      ),
      // The work done, and not the time, so that a page is the same each time
      "clock" -> (_ => Array(Num(machine.meter.seconds)))
    ): Unit

  private def date(arguments: Arguments, now: => Long): Array[Value] =
    val format =
      if arguments.isNilOrNone(1) then "%c"
      else
        val asked = arguments.text(1)
        arguments.machine.meter.steps(asked.length / Meter.BytesEach)
        asked.untilZero.raw
    val time = if arguments.isNilOrNone(2) then now else Arithmetic.toLong(arguments.number(2))
    val wanted = format.stripPrefix("!")
    val zone = if wanted == format then "UTC" else "GMT"
    val result = CTime.of(time) match
      case None                          => Nil
      case Some(parts) if wanted == "*t" => table(arguments.machine, parts)
      case Some(parts)                   =>
        val written = Buffer(arguments.machine)
        DateFormat.write(wanted, parts, zone, written)
        written.text
    Array(result)

  private def table(machine: Machine, time: CTime): LuaTable =
    val table = LuaTable(machine.meter, 0, 9)
    Vector(
      "sec" -> time.second.toLong,
      "min" -> time.minute.toLong,
      "hour" -> time.hour.toLong,
      "day" -> time.day.toLong,
      "month" -> time.month.toLong,
      "year" -> time.year,
      "wday" -> (time.weekday + 1).toLong,
      "yday" -> time.dayOfYear.toLong
    ).foreach((key, value) => table.set(LuaString.of(key), Num(value.toDouble)))
    table.set(LuaString.of("isdst"), Bool.False)
    table

  private val Hour = 3600

  private def timeOf(arguments: Arguments): Option[Long] =
    val table = arguments.table(1)
    arguments.machine.meter.steps(Meter.StepsOfTime)
    def value(key: String) = arguments.machine.index(table, LuaString.of(key))
    def field(key: String, otherwise: Option[Int]): Int =
      arguments.machine
        .number(value(key))
        .map(Arithmetic.toInt)
        .orElse(otherwise)
        .getOrElse(arguments.fail(s"field '$key' missing in date table"))
    val (second, minute) = (field("sec", Some(0)), field("min", Some(0)))
    val hour = field("hour", Some(12))
    val (day, month) = (field("day", None), field("month", None))
    // C has the year less 1900 in 32 bits, also where that is too few
    val year = (field("year", None) - CTime.FirstYear).toLong + CTime.FirstYear
    // Summer time, which UTC does not have, is an hour less
    val summer = if value("isdst").isTrue then Hour else 0
    CTime.seconds(year, month, day, hour, minute, second).map(_ - summer).filter(_ != -1)

/** A time as C has it in parts: `month` and `dayOfYear` from 1, `weekday` from 0, a Sunday. */
private final case class CTime(
    seconds: Long,
    year: Long,
    month: Int,
    day: Int,
    hour: Int,
    minute: Int,
    second: Int,
    weekday: Int,
    dayOfYear: Int,
    week: Int,
    yearOfWeek: Long
)

private object CTime:
  val FirstYear: Int = 1900

  private val Minute = 60
  private val MinutesOfHour = 60
  private val HoursOfDay = 24
  private val Day = Minute * MinutesOfHour * HoursOfDay
  private val Months = 12
  private val DaysOfWeek = 7

  /** After so many years and days the calendar is the same again. */
  private val CycleYears = 400
  private val CycleDays = 146097

  /** C has a year in 32 bits. */
  private def isYear(year: Long): Boolean =
    year - FirstYear >= Int.MinValue && year - FirstYear <= Int.MaxValue

  def of(seconds: Long): Option[CTime] =
    val days = Math.floorDiv(seconds, Day.toLong)
    val ofDay = Math.floorMod(seconds, Day)
    val years = Math.floorDiv(days, CycleDays.toLong) * CycleYears
    val date = LocalDate.ofEpochDay(Math.floorMod(days, CycleDays).toLong)
    val year = date.getYear + years
    Option.when(isYear(year)):
      CTime(
        seconds,
        year,
        date.getMonthValue,
        date.getDayOfMonth,
        ofDay / (Minute * MinutesOfHour),
        ofDay / Minute % MinutesOfHour,
        ofDay % Minute,
        date.getDayOfWeek.getValue % DaysOfWeek,
        date.getDayOfYear,
        date.get(WEEK_OF_WEEK_BASED_YEAR),
        date.get(WEEK_BASED_YEAR) + years
      )

  /** `mktime`: the seconds since 1970, of parts that may be beyond their ranges. */
  def seconds(
      year: Long,
      month: Int,
      day: Int,
      hour: Int,
      minute: Int,
      second: Int
  ): Option[Long] =
    val months = year * Months + month - 1
    val whole = Math.floorDiv(months, Months.toLong)
    val inCycle = Math.floorMod(whole, CycleYears)
    val first = LocalDate.of(inCycle, Math.floorMod(months, Months) + 1, 1).toEpochDay
    val days = first + (whole - inCycle) / CycleYears * CycleDays + day - 1
    val seconds = ((days * HoursOfDay + hour) * MinutesOfHour + minute) * Minute + second
    of(seconds).map(_.seconds)

/** `strftime` of the GNU C library, a letter at a time, in English. */
private object DateFormat:

  def write(format: String, time: CTime, zone: String, result: Buffer): Unit =
    parts(format, time, zone).foreach: part =>
      result.step(part.length)
      result.write(part)

  private def written(format: String, time: CTime, zone: String): String =
    parts(format, time, zone).mkString

  private def parts(format: String, time: CTime, zone: String): Iterator[String] =
    val characters = format.iterator
    characters.map:
      case '%' if characters.hasNext => part(characters.next(), time, zone)
      case other                     => other.toString

  private val DayNames =
    Vector("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
  private val MonthNames = Vector(
    "January",
    "February",
    "March",
    "April",
    "May",
    "June",
    "July",
    "August",
    "September",
    "October",
    "November",
    "December"
  )
  private val Short = 3
  private val Century = 100L
  private val Noon = 12
  private val DaysOfWeek = 7

  private def two(number: Long): String = padded(number, 2, '0')

  private def padded(number: Long, width: Int, by: Char): String =
    val digits = number.toString
    by.toString * (width - digits.length) + digits

  private def part(letter: Char, time: CTime, zone: String): String =
    def all(format: String) = written(format, time, zone)
    val halfDay = (time.hour + Noon - 1) % Noon + 1
    letter match
      case 'a'       => DayNames(time.weekday).take(Short)
      case 'A'       => DayNames(time.weekday)
      case 'b' | 'h' => MonthNames(time.month - 1).take(Short)
      case 'B'       => MonthNames(time.month - 1)
      case 'c'       => all("%a %b %e %H:%M:%S %Y")
      case 'C'       => Math.floorDiv(time.year, Century).toString
      case 'd'       => two(time.day)
      case 'D' | 'x' => all("%m/%d/%y")
      case 'e'       => padded(time.day, 2, ' ')
      case 'F'       => all("%Y-%m-%d")
      case 'g'       => two(Math.floorMod(time.yearOfWeek, Century))
      case 'G'       => time.yearOfWeek.toString
      case 'H'       => two(time.hour)
      case 'I'       => two(halfDay)
      case 'j'       => padded(time.dayOfYear, Short, '0')
      case 'k'       => padded(time.hour, 2, ' ')
      case 'l'       => padded(halfDay, 2, ' ')
      case 'm'       => two(time.month)
      case 'M'       => two(time.minute)
      case 'n'       => "\n"
      case 'p'       => if time.hour < Noon then "AM" else "PM"
      case 'P'       => if time.hour < Noon then "am" else "pm"
      case 'r'       => all("%I:%M:%S %p")
      case 'R'       => all("%H:%M")
      case 's'       => time.seconds.toString
      case 'S'       => two(time.second)
      case 't'       => "\t"
      case 'T' | 'X' => all("%H:%M:%S")
      case 'u'       => ((time.weekday + DaysOfWeek - 1) % DaysOfWeek + 1).toString
      case 'U'       => two(weekFrom(time, time.weekday))
      case 'V'       => two(time.week)
      case 'w'       => time.weekday.toString
      case 'W'       => two(weekFrom(time, (time.weekday + DaysOfWeek - 1) % DaysOfWeek))
      case 'y'       => two(Math.floorMod(time.year, Century))
      case 'Y'       => time.year.toString
      case 'z'       => "+0000"
      case 'Z'       => zone
      case '%'       => "%"
      // A width without a letter, which C fills all the same
      case width if width >= '1' && width <= '9' =>
        s"%$width".reverse.padTo(width - '0', ' ').reverse
      case other => s"%$other"

  /** The week of the year, whose first is that of the first `weekday` 0. */
  private def weekFrom(time: CTime, weekday: Int): Long =
    (time.dayOfYear - 1 + DaysOfWeek - weekday) / DaysOfWeek
