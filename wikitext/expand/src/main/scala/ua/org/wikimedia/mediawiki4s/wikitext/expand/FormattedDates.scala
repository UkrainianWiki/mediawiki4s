package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

import Result.Text

/** `{{#formatdate:date|form}}`, a date written in another order (`DateFormatter`). What is no date
  * stays as it is. The form that readers may have chosen is not known here.
  */
private[expand] object FormattedDates:

  val ById: Map[String, PlainCall => Result] =
    Map("formatdate" -> (call => Text(written(call.first, call(1), Months.of(call.run)))))

  /** The months of a language, from January on. */
  final case class Months(names: Vector[String], short: Vector[String]):

    /** The names as they are looked for in a text, one after another. */
    val all: Vector[String] = names.zip(short).flatMap((name, short) => Vector(name, short))

    private val numbers =
      Vector(names, short).transpose.zipWithIndex
        .flatMap((both, index) => both.map(name => lower(name) -> (index + 1)))
        .toMap

    /** The number of the month called `name`. Of two called so it is the later one. */
    def numberOf(name: String): Option[Int] = numbers.get(lower(name))

    private def lower(name: String) = name.toLowerCase(Locale.ROOT)

  object Months:

    def of(run: Run): Months =
      val names = run.times.names(run.language)
      val numbers = (1 to DateWords.Months.size).toVector
      Months(numbers.map(names.month), numbers.map(names.monthShort))

  /** The orders of the parts of a date. */
  private enum Form:
    case MonthDayYear, DayMonthYear, YearMonthDay, Iso, YearDayMonth, DayMonth, MonthDay

  import Form.*

  /** A date that was read. A part is as it is written, or as ISO 8601 has it. */
  private final case class Date(
      day: String,
      isoDay: String,
      isoMonth: String,
      year: Option[String],
      isoYear: Option[String]
  ):
    def iso: String = (isoYear.toVector :+ isoMonth :+ isoDay).mkString("-")

  def written(text: String, chosen: String, months: Months): String =
    Form.values.iterator
      .flatMap: form =>
        for
          date <- Reader(text, months).read(form)
          shown <- inForm(date, target(form, chosen), months)
        yield s"""<span class="mw-formatted-date" title="${date.iso}">$shown</span>"""
      .nextOption()
      .getOrElse(text)

  /** The form for a date that is written in `source`, for a page that asks for `chosen`. */
  private def target(source: Form, chosen: String): Form = (chosen, source) match
    case ("mdy", DayMonth | MonthDay) => MonthDay
    case ("dmy", DayMonth | MonthDay) => DayMonth
    case (_, DayMonth | MonthDay)     => source
    case ("mdy", _)                   => MonthDayYear
    case ("dmy", _)                   => DayMonthYear
    case ("ymd", _)                   => YearMonthDay
    case ("ISO 8601", _)              => Iso
    case _                            => source

  /** `None` when the date has no such month. */
  private def inForm(date: Date, form: Form, months: Months): Option[String] =
    def month = months.names.lift(number(date.isoMonth).toInt - 1)
    val (day, year) = (date.day, date.year.getOrElse(""))
    form match
      case MonthDayYear => month.map(name => s"$name $day, $year")
      case DayMonthYear => month.map(name => s"$day $name $year")
      case YearMonthDay => month.map(name => s"$year $name $day")
      case Iso          => Some(date.iso)
      case YearDayMonth => month.map(name => s"$year, $day $name")
      case DayMonth     => month.map(name => s"$day $name")
      case MonthDay     => month.map(name => s"$name $day")

  /** The number that PHP reads at the start of `digits`: 0 for digits other than 0 to 9. */
  private def number(digits: String): Long =
    digits.takeWhile(isAsciiDigit).toLongOption.getOrElse(0L)

  private def isAsciiDigit(char: Char) = char >= '0' && char <= '9'

  /** Reads `text` in one of the forms, each time from its first character to its last. What it
    * expects next is looked for in the order in which MediaWiki's patterns try it.
    */
  private final class Reader(text: String, months: Months):

    def read(form: Form): Option[Date] =
      val dates = form match
        case DayMonthYear =>
          for
            (day, month, after) <- dayMonth(0)
            (year, end) <- separated(after).flatMap(year)
            if end == text.length
          yield dated(day, month, Some(year))
        case MonthDayYear =>
          for
            (day, month, after) <- monthDay(0)
            (year, end) <- separated(after).flatMap(year)
            if end == text.length
          yield dated(day, month, Some(year))
        case YearDayMonth =>
          for
            (year, after) <- year(0)
            (day, month, end) <- separated(after).flatMap(dayMonth)
            if end == text.length
          yield dated(day, month, Some(year))
        case YearMonthDay =>
          for
            (year, after) <- year(0)
            (day, month, end) <- separated(after).flatMap(monthDay)
            if end == text.length
          yield dated(day, month, Some(year))
        case DayMonth =>
          for (day, month, end) <- dayMonth(0) if end == text.length
          yield dated(day, month, None)
        case MonthDay =>
          for (day, month, end) <- monthDay(0) if end == text.length
          yield dated(day, month, None)
        case Iso => iso
      // MediaWiki takes the first way to read it, even when it knows no month called so.
      dates.nextOption().flatten

    private def dated(day: String, month: String, year: Option[String]): Option[Date] =
      months
        .numberOf(month)
        .map: found =>
          Date(
            day,
            padded(number(day), DayDigits),
            padded(found, DayDigits),
            year,
            year.map(isoYear)
          )

    private def dayMonth(at: Int): Iterator[(String, String, Int)] =
      for
        (day, after) <- digits(at, DayDigits)
        (month, end) <- gap(after).flatMap(month)
      yield (day, month, end)

    private def monthDay(at: Int): Iterator[(String, String, Int)] =
      for
        (month, after) <- month(at)
        (day, end) <- gap(after).flatMap(digits(_, DayDigits))
      yield (day, month, end)

    /** One to `most` digits, as many as there are first. */
    private def digits(at: Int, most: Int): Iterator[(String, Int)] =
      val found = (at until math.min(at + most, text.length))
        .takeWhile(place => Character.isDigit(text.charAt(place)))
        .size
      (found to 1 by -1).iterator.map(count => (text.substring(at, at + count), at + count))

    private def gap(at: Int): Iterator[Int] =
      Iterator(at + 1).filter(_ => text.startsWith(" ", at) || text.startsWith("_", at))

    private def month(at: Int): Iterator[(String, Int)] =
      months.all.iterator
        .flatMap(name => endOf(name, at))
        .map(end => (text.substring(at, end), end))

    /** Where `name` ends that stands at `at`, in any case. */
    private def endOf(name: String, at: Int): Option[Int] =
      Option.when(text.regionMatches(true, at, name, 0, name.length))(at + name.length)

    private def year(at: Int): Iterator[(String, Int)] =
      for
        (_, after) <- digits(at, YearDigits)
        era = gap(after)
          .map(_ + Era.length)
          .filter(end => endOf(Era, end - Era.length).contains(end))
        end <- era ++ Iterator(after)
      yield (text.substring(at, end), end)

    /** After a comma with spaces around it, or after spaces. */
    private def separated(at: Int): Iterator[Int] =
      val after = spaces(at)
      if text.startsWith(",", after) then Iterator(spaces(after + 1))
      else Iterator(after).filter(_ > at)

    private def spaces(at: Int): Int =
      val end = text.indexWhere(_ != ' ', at)
      if end < 0 then text.length else end

    private def iso: Iterator[Option[Date]] = text match
      case IsoDate(year, month, day) =>
        Iterator(Some(Date(number(day).toString, day, month, Some(yearOf(year)), Some(year))))
      case _ => Iterator.empty

  private val Era = "BC"
  private val YearDigits = 4

  /** The most digits of a day, and those that ISO 8601 has for a day and a month. */
  private val DayDigits = 2
  private val IsoDate = """(-?\p{Nd}{4})-(\p{Nd}{2})-(\p{Nd}{2})""".r

  private def padded(number: Long, digits: Int): String =
    number.toString.reverse.padTo(digits, '0').reverse

  /** `-1199` for `1200 BC`. The year `0 BC` becomes `--001`, as in MediaWiki. */
  private def isoYear(year: String): String =
    if year.endsWith(Era) then
      val before = number(year) - 1
      if before < 0 then "--001" else s"-${padded(before, YearDigits)}"
    else padded(number(year), YearDigits)

  /** `400 BC` for `-0399`. */
  private def yearOf(iso: String): String =
    val isBefore = iso.startsWith("-") || iso.forall(_ == '0')
    if isBefore then s"${number(iso.drop(1)) + 1} $Era" else number(iso).toString
