package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale

import scala.util.control.NoStackTrace

/** Reads the numbers and words of a text one after another, as the functions of timelib do: each
  * passes over what it does not look for.
  */
private[expand] final class DateWords(text: String):

  import DateWords.*

  private var at = 0 // scalafix:ok DisableSyntax.var

  /** The next character, [[Shape.End]] at the end. */
  def next: Char = if at < text.length then text.charAt(at) else Shape.End

  def isAtEnd: Boolean = at >= text.length || next == Shape.End

  /** Whether a `:` or a `.` comes next. */
  def isDivider: Boolean = next == ':' || next == '.'

  /** Whether the text is a time before 1970, `@-1`. */
  def isNegative: Boolean = text.startsWith("@-")

  /** The millionths of a second of up to six digits after a point. */
  def millionths(): Long =
    val written = digits(MillionthDigits)
    if written.isEmpty then throw NoDate
    written.padTo(MillionthDigits, '0').toLong

  private def pass(what: Char => Boolean): Unit =
    while !isAtEnd && what(next) do at += 1

  private def taken(what: Char => Boolean): String =
    val from = at
    pass(what)
    text.substring(from, at)

  /** The digits of the next number, at most `most` of them, or none. */
  def digits(most: Int): String =
    pass(!isDigit(_))
    val from = at
    while !isAtEnd && isDigit(next) && at - from < most do at += 1
    text.substring(from, at)

  def number(most: Int): Option[Long] = digits(most).toLongOption

  /** The next number that stands there for certain. */
  def part(most: Int): Long = number(most).getOrElse(0L)

  /** A year of four digits, or of the years from 1970 to 2069 when it has two. */
  def year(most: Int): Option[Long] =
    val written = digits(most)
    written.toLongOption.map: year =>
      if written.length >= FullYear || year >= Century then year
      else if year < FirstOfLastCentury then year + ThisCentury
      else year + LastCentury

  /** The next number with the signs before it, of which each `-` turns it round. */
  def signed(most: Int): Long =
    pass(char => !isDigit(char) && !isSign(char))
    val isNegative = (taken(isSign).count(_ == '-') & 1) == 1
    val written = digits(most)
    s"${if isNegative then "-" else ""}$written".toLongOption.getOrElse(throw NoDate)

  /** The millionths of a second after a point. */
  def fraction(): Long =
    pass(char => char != '.' && char != ':' && !isDigit(char))
    val written = taken(char => char == '.' || char == ':' || isDigit(char)).drop(1)
    val micros = PhpNumber.number(written) * math.pow(Ten, MillionthDigits - written.length)
    // More than 308 digits are infinite, which PHP turns into its least number.
    if micros.isNaN || micros.isInfinite then Long.MinValue else micros.toLong

  /** What is added to `hour` for `am` or `pm`. */
  def halfOfDay(hour: Long): Long =
    pass(char => !"AaPp".contains(char))
    val isMorning = next == 'a' || next == 'A'
    at = text.length
    if isMorning then if hour == Noon then -Noon else 0
    else if hour == Noon then 0
    else Noon

  def passSpaces(): Unit = pass(" \t\u00a0\u202f".contains(_))

  /** Passes over the `st` of `1st`. */
  def passSuffix(): Unit =
    if Suffixes.contains(lower(text.slice(at, at + SuffixLength))) then at += SuffixLength

  /** The number of the month that is named next. */
  def month(): Long =
    pass(" \t-./".contains(_))
    MonthNumbers.getOrElse(word(), 0L)

  /** What the next word counts, as 1 for `next` and `first`. */
  def ordinal(): Ordinal =
    pass(" \t-/".contains(_))
    Ordinals(word())

  /** What the next word is a measure of, `None` when a no-break space joins it with another. */
  def unit(): Option[DateUnit] = Units.get(lower(taken(char => !" \t,;:/.-()".contains(char))))

  private def word(): String = lower(taken(isLetter))

  /** How many seconds the next zone is before UTC, by its name or as `+2:30`. */
  def zone(): DateZone =
    val isInBrackets = taken(" \t(".contains(_)).contains('(')
    if text.startsWith("GMT", at) && isSign(text.lift(at + Gmt).getOrElse(Shape.End)) then at += Gmt
    val zone = next match
      case '+' => DateZone.Offset(offset())
      case '-' => DateZone.Offset(-offset())
      case _   => PhpZones.of(taken(isOfZone)).getOrElse(throw NoDate)
    if isInBrackets && next == ')' then at += 1
    zone

  /** `2`, `02`, `230`, `2:3`, `02:30`, `023015` or `02:30:15` in seconds. */
  private def offset(): Long =
    at += 1
    val written = taken(char => isDigit(char) || char == ':')
    val parts =
      if written.contains(':') then written.split(':').toVector
      else if written.length <= PartDigits then Vector(written)
      else
        val hours =
          if written.length > HourAndMinute then PartDigits else written.length - PartDigits
        written.take(hours) +: written.drop(hours).grouped(PartDigits).toVector
    parts.map(_.toLong).zip(Vector(Hour, Minute, 1L)).map(_ * _).sum

private[expand] object DateWords:

  /** A date that cannot be read. */
  object NoDate extends RuntimeException with NoStackTrace

  /** @param count
    *   how many of what follows
    * @param isThis
    *   whether the word is `this`
    */
  final case class Ordinal(count: Long, isThis: Boolean)

  private val FullYear = 4
  private val Century = 100L
  private val FirstOfLastCentury = 70L
  private val ThisCentury = 2000L
  private val LastCentury = 1900L

  private val MillionthDigits = 6
  private val Ten = 10.0

  private val Noon = 12L
  private val Gmt = "GMT".length
  private val Hour = 3600L
  private val Minute = 60L
  private val PartDigits = 2
  private val HourAndMinute = 4

  private val Suffixes = Set("nd", "rd", "st", "th")
  private val SuffixLength = 2

  private def isDigit(char: Char): Boolean = char >= '0' && char <= '9'
  private def isSign(char: Char): Boolean = char == '+' || char == '-'
  private def isLetter(char: Char): Boolean =
    char >= 'a' && char <= 'z' || char >= 'A' && char <= 'Z'
  private def isOfZone(char: Char): Boolean =
    isLetter(char) || isDigit(char) || "/_-+".contains(char)

  private def lower(text: String): String = text.toLowerCase(Locale.ROOT)

  val Months: Vector[String] = Vector(
    "january",
    "february",
    "march",
    "april",
    "may",
    "june",
    "july",
    "august",
    "september",
    "october",
    "november",
    "december"
  )
  val ShortMonths: Vector[String] = Vector(
    "jan",
    "feb",
    "mar",
    "apr",
    "may",
    "jun",
    "jul",
    "aug",
    "sep",
    "sept",
    "oct",
    "nov",
    "dec"
  )
  val RomanMonths: Vector[String] =
    Vector("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII")

  private val MonthNumbers: Map[String, Long] =
    val short = ShortMonths.filterNot(_ == "sept")
    val all = Vector(Months, short, RomanMonths.map(lower))
      .flatMap(names => names.zipWithIndex.map((name, index) => name -> (index + 1L)))
    all.toMap + ("sept" -> 9L)

  val Days: Vector[String] =
    Vector("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
  val ShortDays: Vector[String] = Vector("sun", "mon", "tue", "wed", "thu", "fri", "sat")

  /** The words that count, in the order of what they stand for. */
  val Counting: Vector[String] = Vector(
    "first",
    "second",
    "third",
    "fourth",
    "fifth",
    "sixth",
    "seventh",
    "eighth",
    "ninth",
    "tenth",
    "eleventh",
    "twelfth"
  )

  private val Ordinals: Map[String, Ordinal] =
    Counting.zipWithIndex
      .map((name, index) => name -> Ordinal(index + 1L, isThis = false))
      .toMap ++ Map(
      "eight" -> Ordinal(8, isThis = false),
      "next" -> Ordinal(1, isThis = false),
      "last" -> Ordinal(-1, isThis = false),
      "previous" -> Ordinal(-1, isThis = false),
      "this" -> Ordinal(0, isThis = true)
    )

  /** The units with their names but `week`, which stands in other forms than the rest. */
  val UnitNames: Vector[(DateUnit, Vector[String])] =
    import DateUnit.*
    def withPlural(names: String*) = names.toVector.flatMap(name => Vector(name, s"${name}s"))
    Vector(
      Micros(1000) -> ("ms" +: withPlural("msec", "millisecond")),
      Micros(1) -> ("\u00b5s" +: withPlural("\u00b5sec", "microsecond", "usec")),
      Seconds -> withPlural("sec", "second"),
      Minutes -> withPlural("min", "minute"),
      Hours -> withPlural("hour"),
      OfDays(1) -> withPlural("day"),
      OfDays(7) -> Vector("weeks"),
      OfDays(14) -> withPlural("fortnight", "forthnight"),
      OfMonths -> withPlural("month"),
      Years -> withPlural("year"),
      WorkingDays -> withPlural("weekday")
    )

  private val Units: Map[String, DateUnit] =
    val days = Days
      .zip(ShortDays)
      .zipWithIndex
      .flatMap:
        case ((name, short), number) =>
          Vector(name, s"${name}s", short).map(_ -> DateUnit.OnDay(number.toLong))
    UnitNames.flatMap((unit, names) => names.map(_ -> unit)).toMap ++ days +
      ("week" -> DateUnit.OfDays(7))

/** What a relative date counts. */
private[expand] enum DateUnit:
  case Micros(count: Long)
  case Seconds, Minutes, Hours
  case OfDays(count: Long)
  case OfMonths, Years

  /** The next day of the week with this number, Sunday the first with 0. */
  case OnDay(number: Long)

  /** Days but Saturdays and Sundays. */
  case WorkingDays
