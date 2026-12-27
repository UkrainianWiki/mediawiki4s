package ua.org.wikimedia.mediawiki4s.wikitext.expand

import DateReading.*
import DateWords.NoDate

/** What has been read of a date so far: its parts, and what is to be added to them. Each function
  * takes the text of one form, as the actions of timelib's grammar do.
  */
private[expand] final class DateReading:

  // scalafix:off DisableSyntax.var
  private var words = DateWords("")

  private var year, month, day, hour, minute, second, micro: Option[Long] = None
  private var hasDate = false
  private var times = 0
  private var zones = 0
  private var place: Option[DateZone] = None

  private var added = Added()
  private var weekday: Option[Long] = None
  private var weekdayRule = WeekdayRule.AfterToday
  private var special: Option[Special] = None
  private var edge: Option[Edge] = None
  // scalafix:on DisableSyntax.var

  /** Does `action` with `text`. */
  def read(text: String, action: DateReading => Unit): Unit =
    words = DateWords(text)
    action(this)

  // What a form finds may stand only once.

  private def newTime(): Unit =
    if times > 0 then throw NoDate
    forgetTime()
    times = 1

  def forgetTime(): Unit =
    times = 0
    setTime(0, 0, 0)

  private def newDate(): Unit =
    if hasDate then throw NoDate
    hasDate = true

  /** Whether a zone may be read: the second is passed over, and there is no third. */
  private def isNewZone(): Boolean =
    zones += 1
    if zones > MostZones then throw NoDate
    zones == 1

  private def setTime(hours: Long, minutes: Long, seconds: Long): Unit =
    hour = Some(hours)
    minute = Some(minutes)
    second = Some(seconds)
    micro = Some(0)

  private def setDate(newYear: Option[Long], newMonth: Long, newDay: Long): Unit =
    year = newYear
    month = Some(newMonth)
    day = Some(newDay)

  private def two(): Long = words.part(PartDigits)

  // Words for a time.

  /** Midnight, `days` from today. */
  def midnightOf(days: Long): Unit =
    forgetTime()
    added = added.copy(days = days)

  def noon(): Unit =
    forgetTime()
    newTime()
    hour = Some(Noon)

  def timestamp(withFraction: Boolean): Unit =
    hasDate = false
    setDate(Some(0), 0, 0)
    forgetTime()
    if isNewZone() then
      val isNegative = words.isNegative
      val seconds = words.signed(TimestampDigits)
      setDate(Some(EpochYear), 1, 1)
      added = added.copy(seconds = Math.addExact(added.seconds, seconds))
      if withFraction then
        val micros = words.millionths()
        added = added.copy(micros = if isNegative then -micros else micros)
      place = Some(DateZone.Offset(0))

  def edgeOfMonth(): Unit =
    edge = Some(if words.next.toLower == 'l' then Edge.Last else Edge.First)

  /** A quarter after or before an hour. */
  def aroundHour(): Unit =
    forgetTime()
    newTime()
    val isAfter = words.next == 'b'
    val read = two()
    val hours = if isAfter then read else read - 1
    words.passSpaces()
    val half = if words.isAtEnd then 0 else words.halfOfDay(hours)
    setTime(hours + half, if isAfter then QuarterAfter else QuarterBefore, 0)

  def weekdayOfMonth(): Unit =
    val ordinal = words.ordinal()
    words.passSpaces()
    val isCounted = ordinal.count > 0
    special = Some(if isCounted then Special.CountedInMonth else Special.LastInMonth)
    val rule = if isCounted || ordinal.isThis then WeekdayRule.FromToday else WeekdayRule.AfterToday
    add(ordinal.count, rule, keepsTime = false)

  // Times.

  def timeOfHalfDay(): Unit =
    newTime()
    readHalfDay()

  private def readHalfDay(): Unit =
    val hours = two()
    val minutes = if words.isDivider then two() else 0
    val seconds = if words.isDivider then two() else 0
    val micros = if words.isDivider then words.fraction() else 0
    setTime(hours + words.halfOfDay(hours), minutes, seconds)
    micro = Some(micros)

  def time(): Unit =
    newTime()
    readTime()

  private def readTime(): Unit =
    setTime(two(), if words.isDivider then two() else 0, if words.isDivider then two() else 0)
    if words.next == '.' then micro = Some(words.fraction())

  /** `2020`, a time and, after one, a year. */
  def timeOrYear(): Unit =
    times match
      case 0 =>
        hour = Some(two())
        minute = Some(two())
        second = Some(0)
      case 1 => year = words.number(YearDigits)
      case _ => throw NoDate
    times += 1

  def timeWithoutColons(): Unit =
    newTime()
    setTime(two(), two(), two())

  // Dates.

  def american(): Unit =
    newDate()
    val (months, days) = (two(), two())
    setDate(if words.next == '/' then words.year(YearDigits) else year, months, days)

  def signedYearMonthDay(digits: Int): Unit =
    newDate()
    setDate(Some(words.signed(digits)), two(), two())

  def yearMonthDay(): Unit =
    newDate()
    setDate(words.year(YearDigits), two(), two())

  def fullYearMonthDay(): Unit =
    newDate()
    setDate(words.number(YearDigits), two(), two())

  def yearMonth(): Unit =
    newDate()
    setDate(words.year(YearDigits), two(), 1)

  def dayMonthYear(digits: Int): Unit =
    newDate()
    val (days, months) = (two(), two())
    setDate(words.year(digits), months, days)

  def dayNameYear(): Unit =
    newDate()
    val days = two()
    words.passSuffix()
    val months = words.month()
    setDate(words.year(YearDigits), months, days)

  def nameYear(): Unit =
    newDate()
    val months = words.month()
    setDate(words.year(YearDigits), months, 1)

  def yearName(): Unit =
    newDate()
    setDate(words.year(YearDigits), words.month(), 1)

  /** `May 5 2020` or `May 5`, which has no year, not even one that was read before. */
  def nameDayYear(): Unit =
    newDate()
    val (months, days) = (words.month(), two())
    setDate(words.year(YearDigits), months, days)

  def dayName(): Unit =
    newDate()
    val days = two()
    words.passSuffix()
    setDate(year, words.month(), days)

  def yearNameDay(): Unit =
    newDate()
    setDate(words.year(YearDigits), words.month(), two())

  def monthAlone(): Unit =
    newDate()
    month = Some(words.month())

  def yearAlone(): Unit = year = words.number(YearDigits)

  def dayOfYear(): Unit =
    newDate()
    setDate(words.year(YearDigits), 1, words.part(DayOfYearDigits))

  def dayOfWeekOfYear(): Unit =
    val (years, weeks) = (words.part(YearDigits), two())
    setWeek(years, weeks, words.part(1))

  def weekOfYear(): Unit =
    val (years, weeks) = (words.part(YearDigits), two())
    setWeek(years, weeks, 1)

  private def setWeek(years: Long, weeks: Long, days: Long): Unit =
    newDate()
    setDate(Some(years), 1, 1)
    val first = Civil.weekday(Civil.daysTo(years, 1, 1))
    val beforeFirst = if first > Thursday then DaysOfWeek - first else -first
    added = added.copy(days = beforeFirst + (weeks - 1) * DaysOfWeek + days)

  // Dates with times.

  def dateAndTime(): Unit =
    newTime()
    newDate()
    setDate(words.number(YearDigits), two(), two())
    setTime(two(), two(), two())
    if words.next == '.' then
      micro = Some(words.fraction())
      if !words.isAtEnd then place = Some(words.zone())

  /** `10/Oct/2000:13:55:36 -0700`. */
  def logged(): Unit =
    newTime()
    newDate()
    val (days, months) = (two(), words.month())
    setDate(words.number(YearDigits), months, days)
    setTime(two(), two(), two())
    place = Some(words.zone())

  def dayAndTimeOfHalfDay(): Unit =
    newDate()
    month = Some(words.month())
    day = Some(two())
    newTime()
    readHalfDay()

  def dayAndTime(): Unit =
    newDate()
    month = Some(words.month())
    day = Some(two())
    newTime()
    val (hours, minutes) = (two(), two())
    // Seconds after a point are taken for a zone, and there is none of that name.
    val hasSeconds = words.next == ':'
    setTime(hours, minutes, if hasSeconds then two() else 0)
    if hasSeconds && words.next == '.' then micro = Some(words.fraction())
    if !words.isAtEnd then place = Some(words.zone())

  def zone(): Unit = if isNewZone() then place = Some(words.zone())

  // What is to be added.

  def ago(): Unit =
    added = added.negated
    weekday = weekday.map(day => if day == 0 then -DaysOfWeek else -day)
    special = special.map:
      case Special.WorkingDays(count) => Special.WorkingDays(-count)
      case other                      => other

  /** `monday`: the next one, or today. */
  def nextWeekday(): Unit =
    forgetTime()
    weekday = Some(words.unit() match
      case Some(DateUnit.OnDay(number)) => number
      // PHP takes the number that this word has among the special ones for a Monday.
      case _ => 1L)
    if weekdayRule != WeekdayRule.OfWeek then weekdayRule = WeekdayRule.FromToday

  /** `next week`. */
  def relativeWeek(): Unit =
    val ordinal = words.ordinal()
    added = added.copy(days = Math.addExact(added.days, ordinal.count * DaysOfWeek))
    weekdayRule = WeekdayRule.OfWeek
    if weekday.isEmpty then weekday = Some(1)

  def relativeByWord(): Unit =
    val ordinal = words.ordinal()
    words.passSpaces()
    add(
      ordinal.count,
      if ordinal.isThis then WeekdayRule.FromToday else WeekdayRule.AfterToday,
      keepsTime = false
    )

  def relative(): Unit =
    val count = words.signed(TimestampDigits)
    words.passSpaces()
    add(count, WeekdayRule.FromToday, keepsTime = true)

  private def add(count: Long, rule: WeekdayRule, keepsTime: Boolean): Unit =
    words
      .unit()
      .foreach:
        case DateUnit.Micros(each) =>
          added = added.copy(micros = Math.addExact(added.micros, count * each))
        case DateUnit.Seconds => added = added.copy(seconds = Math.addExact(added.seconds, count))
        case DateUnit.Minutes => added = added.copy(minutes = Math.addExact(added.minutes, count))
        case DateUnit.Hours   => added = added.copy(hours = Math.addExact(added.hours, count))
        case DateUnit.OfDays(each) =>
          added = added.copy(days = Math.addExact(added.days, count * each))
        case DateUnit.OfMonths => added = added.copy(months = Math.addExact(added.months, count))
        case DateUnit.Years    => added = added.copy(years = Math.addExact(added.years, count))
        case DateUnit.OnDay(number) =>
          if !keepsTime then forgetTime()
          val weeks = if count > 0 then count - 1 else count
          added = added.copy(days = added.days + weeks * DaysOfWeek)
          weekday = Some(number)
          weekdayRule = rule
        case DateUnit.WorkingDays =>
          if !keepsTime then forgetTime()
          special = Some(Special.WorkingDays(count))

  /** The seconds since 1970 of what was read. What it leaves open is as at `now`, in microseconds
    * since 1970, and in UTC, whatever zone was read.
    */
  def seconds(now: => Long): Long =
    val zone = place.getOrElse(DateZone.Offset(0))
    lazy val today = Civil.of(Math.floorDiv(now, MicrosOfSecond))
    val isOpen = Vector(year, month, day, hour, minute, second).forall(_.isEmpty)
    val isWholeDay = hasDate && times == 0
    def part(read: Option[Long], other: => Long) = if isWholeDay then 0L else read.getOrElse(other)
    val start = Civil(
      year.getOrElse(today.year),
      month.getOrElse(today.month),
      day.getOrElse(today.day),
      part(hour, today.hour),
      part(minute, today.minute),
      part(second, today.second),
      if isWholeDay then 0
      else micro.getOrElse(if isOpen then Math.floorMod(now, MicrosOfSecond) else 0)
    )
    val moved = atWorkingDay(atAdded(atWeekday(atMonth(start))))
    zone.instantOf(moved)

  private def atEdge(date: Civil): Civil = edge match
    case Some(Edge.First) => date.copy(day = 1)
    case Some(Edge.Last)  => date.copy(day = 0, month = date.month + 1)
    case None             => date

  /** The month in which a weekday is counted, for which the added months count here, or that has
    * the edge.
    */
  private def atMonth(date: Civil): Civil =
    def firstDay(after: Int) = date.copy(day = 1, month = date.month + added.months + after)
    val moved = special match
      case Some(Special.CountedInMonth) => firstDay(after = 0)
      case Some(Special.LastInMonth)    => firstDay(after = 1)
      case _                            => date
    atEdge(moved).normal

  private def atWeekday(date: Civil): Civil =
    val moved = weekday.fold(date): wanted =>
      val current = date.weekday
      if weekdayRule == WeekdayRule.OfWeek then
        val inWeek =
          if current == 0 && wanted != 0 then wanted - DaysOfWeek
          else if current != 0 && wanted == 0 then DaysOfWeek
          else wanted
        date.copy(day = date.day - current + inWeek)
      else if wanted < 0 then date.copy(day = date.day - (DaysOfWeek - (wanted.abs - current)))
      else
        val ahead = wanted - current
        val least = if weekdayRule == WeekdayRule.FromToday then -1 else 0
        val isNextWeek = if added.days < 0 then ahead < 0 else ahead <= least
        date.copy(day = date.day + ahead + (if isNextWeek then DaysOfWeek else 0))
    moved.normal

  private def atAdded(date: Civil): Civil =
    val rest = special match
      case Some(Special.CountedInMonth | Special.LastInMonth) => added.copy(months = 0)
      case _                                                  => added
    atEdge(date.plus(rest)).normal

  /** `date` with working days added. The days over a week are walked, the weeks jumped. */
  private def atWorkingDay(date: Civil): Civil = special match
    case Some(Special.WorkingDays(count)) => atWorkingDay(date, count)
    case _                                => date.normal

  private def atWorkingDay(date: Civil, count: Long): Civil =
    val weeks = count / WorkingWeek * DaysOfWeek
    val rest = count % WorkingWeek
    val today = date.weekday
    val overWeekend: Long =
      if count > 0 then
        if rest == 0 then if today == 0 then -Weekend else if today == Saturday then -1 else 0
        else if today == Saturday then 1
        else if today + rest > WorkingWeek then Weekend
        else 0
      else if rest == 0 then if today == Saturday then Weekend else if today == 0 then 1 else 0
      else if today == 0 then -1
      else if today + rest < 1 then -Weekend
      else 0
    date.copy(day = date.day + weeks + overWeekend + rest).normal

private[expand] object DateReading:

  /** What is to be added to a date. */
  final case class Added(
      years: Long = 0,
      months: Long = 0,
      days: Long = 0,
      hours: Long = 0,
      minutes: Long = 0,
      seconds: Long = 0,
      micros: Long = 0
  ):
    /** All turned round but the microseconds, which PHP leaves as they are. */
    def negated: Added = Added(-years, -months, -days, -hours, -minutes, -seconds, micros)

  enum Edge:
    case First, Last

  /** What PHP keeps in one place, so that only the last that was read counts. */
  enum Special:
    /** A weekday of a month, counted from its first day. */
    case CountedInMonth

    /** A weekday of a month, counted from its end. */
    case LastInMonth

    /** Days to be added but Saturdays and Sundays. */
    case WorkingDays(count: Long)

  /** From which day on a weekday is looked for. */
  enum WeekdayRule:
    case AfterToday, FromToday

    /** That of the week that the date is in, from Monday on. */
    case OfWeek

  private val MostZones = 2
  private val PartDigits = 2
  private val YearDigits = 4
  private val DayOfYearDigits = 3
  private val TimestampDigits = 24
  private val EpochYear = 1970L
  private val Noon = 12L
  private val QuarterAfter = 15L
  private val QuarterBefore = 45L
  private val DaysOfWeek = 7L
  private val WorkingWeek = 5L
  private val Weekend = 2L
  private val Thursday = 4L
  private val Saturday = 6L
  private val MicrosOfSecond = 1_000_000L
