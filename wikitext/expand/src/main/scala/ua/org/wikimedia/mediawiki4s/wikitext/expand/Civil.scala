package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.zone.ZoneRules
import java.time.{Instant, LocalDate, LocalDateTime, ZoneOffset}

import Civil.*

/** A date and time by the calendar, whose parts may be more than they should until it is made
  * [[normal]]: day 32 of a month, or month 0. A year may be any number, as in PHP, where
  * `java.time` ends at a thousand million.
  */
private[expand] final case class Civil(
    year: Long,
    month: Long,
    day: Long,
    hour: Long,
    minute: Long,
    second: Long,
    micro: Long
):

  /** The days since 1970. */
  private def days: Long = daysTo(year, month, day)

  /** The day of the week, Sunday 0. */
  def weekday: Long = Civil.weekday(days)

  /** The seconds since 1970, in UTC. Beyond what a `Long` holds they are wrong, as PHP's are. */
  def seconds: Long =
    (days + Math.floorDiv(secondOfDay, SecondsOfDay)) * SecondsOfDay +
      Math.floorMod(secondOfDay, SecondsOfDay)

  private def secondOfDay: Long =
    hour * SecondsOfHour + minute * SecondsOfMinute + second +
      Math.floorDiv(micro, MicrosOfSecond)

  /** The same with each part as it should be. */
  def normal: Civil =
    val time = Math.floorMod(secondOfDay, SecondsOfDay)
    ofDay(days + Math.floorDiv(secondOfDay, SecondsOfDay), time)
      .copy(micro = Math.floorMod(micro, MicrosOfSecond))

  def plus(added: DateReading.Added): Civil =
    Civil(
      year + added.years,
      month + added.months,
      day + added.days,
      hour + added.hours,
      minute + added.minutes,
      second + added.seconds,
      micro + added.micros
    )

private[expand] object Civil:

  private val SecondsOfMinute = 60L
  private val SecondsOfHour = 3600L
  private val SecondsOfDay = 86400L
  private val MicrosOfSecond = 1_000_000L
  private val MonthsOfYear = 12L
  private val DaysOfWeek = 7L

  /** The day of the week of 1 January 1970. */
  private val Thursday = 4L

  // The calendar repeats itself every 400 years.
  private val YearsOfEra = 400L
  private val DaysOfEra = 146097L
  val SecondsOfEra: Long = DaysOfEra * SecondsOfDay

  def weekday(days: Long): Long = Math.floorMod(days + Thursday, DaysOfWeek)

  /** The days from 1970 to a date, whose month and day may be any numbers. */
  def daysTo(year: Long, month: Long, day: Long): Long =
    val years = year + Math.floorDiv(month - 1, MonthsOfYear)
    val inEra = Math.floorMod(years, YearsOfEra).toInt
    val first = LocalDate.of(inEra, Math.floorMod(month - 1, MonthsOfYear).toInt + 1, 1)
    Math.floorDiv(years, YearsOfEra) * DaysOfEra + first.toEpochDay + day - 1

  /** The date and time in UTC, `seconds` after 1970. */
  def of(seconds: Long): Civil =
    ofDay(Math.floorDiv(seconds, SecondsOfDay), Math.floorMod(seconds, SecondsOfDay))

  private def ofDay(days: Long, second: Long): Civil =
    val date = LocalDate.ofEpochDay(Math.floorMod(days, DaysOfEra))
    Civil(
      Math.floorDiv(days, DaysOfEra) * YearsOfEra + date.getYear,
      date.getMonthValue,
      date.getDayOfMonth,
      second / SecondsOfHour,
      second % SecondsOfHour / SecondsOfMinute,
      second % SecondsOfMinute,
      0
    )

/** Where a clock stands. */
private[expand] enum DateZone:
  case Offset(seconds: Long)
  case Region(rules: ZoneRules)

  /** By how much its clocks are before UTC, `seconds` after 1970. */
  def offsetAt(seconds: Long): Long = this match
    case Offset(offset) => offset
    case Region(rules)  =>
      rules.getOffset(Instant.ofEpochSecond(DateZone.likeOf(seconds))).getTotalSeconds.toLong

  /** The seconds after 1970 at which its clocks show `time`. An hour that they pass over is taken
    * by the clock before, and of one that they show twice the first is meant.
    */
  def instantOf(time: Civil): Long = this match
    case Offset(offset) => time.seconds - offset
    case Region(rules)  =>
      val shown = LocalDateTime.ofEpochSecond(DateZone.likeOf(time.seconds), 0, ZoneOffset.UTC)
      time.seconds - rules.getOffset(shown).getTotalSeconds

private[expand] object DateZone:

  /** 1 January of the year 1, before all changes of clocks. */
  private val Earliest = Civil(1, 1, 1, 0, 0, 0, 0).seconds

  private val LastYearWithChanges = 10000L

  /** A time by when only the rules of each year are left. */
  private val Latest = Civil(LastYearWithChanges, 1, 1, 0, 0, 0, 0).seconds

  /** A time that `java.time` knows at which the clocks stand as at `seconds`: the calendar and with
    * it the changes of clocks repeat themselves.
    */
  private def likeOf(seconds: Long): Long =
    if seconds < Latest then seconds.max(Earliest)
    else Latest + Math.floorMod(seconds - Latest, Civil.SecondsOfEra)
