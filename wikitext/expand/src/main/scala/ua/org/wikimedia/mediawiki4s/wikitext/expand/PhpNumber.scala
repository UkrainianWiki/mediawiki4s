package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.math.{BigDecimal, MathContext, RoundingMode}

import scala.util.matching.Regex

/** Numbers as PHP 8.3 reads, rounds and writes them. */
private[wikitext] object PhpNumber:

  /** The digits that a number is written with (`precision`). */
  private val Digits = 14
  private val Written = MathContext(Digits, RoundingMode.HALF_EVEN)

  /** The place of the first digit after the point, from where a number is written with an `E`. */
  private val Smallest = -4

  /** `number` as `echo` writes it. */
  def text(number: Double): String = text(number, BigDecimal(_).round(Written), Digits, 'E')

  /** The digits up to which `json_encode` writes a number without an `e`. */
  private val ExactDigits = 17

  /** `number` as `json_encode` writes it: with as many digits as tell it from any other. */
  def exact(number: Double): String =
    text(number, shortest, ExactDigits, 'e')

  /** Java gives two digits also where one is enough, which only the smallest numbers show. */
  private def shortest(number: Double): BigDecimal =
    val written = BigDecimal(number.toString)
    val short = written.round(OneDigit)
    if short.doubleValue == number then short else written

  private val OneDigit = MathContext(1, RoundingMode.HALF_EVEN)

  private def text(
      number: Double,
      digitsOf: Double => BigDecimal,
      most: Int,
      sign: Char
  ): String =
    if number.isNaN then "NAN"
    else if number.isInfinite then if number > 0 then "INF" else "-INF"
    else if number == 0 then if 1 / number < 0 then "-0" else "0"
    else
      val decimal = digitsOf(number).stripTrailingZeros
      val exponent = decimal.precision - decimal.scale - 1
      if exponent <= most - 1 && exponent >= Smallest then decimal.toPlainString
      else
        val digits = decimal.unscaledValue.abs.toString
        val minus = if number < 0 then "-" else ""
        val rest = if digits.length == 1 then "0" else digits.substring(1)
        s"$minus${digits.charAt(0)}.$rest$sign${if exponent < 0 then "" else "+"}$exponent"

  /** Up to this many digits after the point a power of ten is exact. */
  private val ExactPower = 22

  /** From here a number has no digits after the point that could be told. */
  private val Whole = 1e15

  private val DoubleDigits = 15

  /** `round`: a half goes away from zero, and so does what is a half in the first 15 digits, as
    * 1.005 is.
    */
  def rounded(value: Double, digits: Int): Double =
    if value.isNaN || value.isInfinite || value == 0 then value
    else
      val precise = Digits - math.floor(math.log10(math.abs(value))).toInt
      val scaled =
        if precise > digits && precise - DoubleDigits < digits then
          halfAway(shifted(value, precise)) / tenTo(precise - digits)
        else shifted(value, digits)
      if math.abs(scaled) >= Whole then value
      else
        val whole = halfAway(scaled)
        val result =
          if math.abs(digits) <= ExactPower then shifted(whole, -digits)
          else s"${BigDecimal(whole).toPlainString}e${-digits.toLong}".toDouble
        if result.isNaN || result.isInfinite then value else result

  private def shifted(value: Double, places: Int): Double =
    if places >= 0 then value * tenTo(places) else value / tenTo(-places)

  private val Ten = 10.0

  private def tenTo(power: Int): Double = math.pow(Ten, power)

  private val Half = 0.5

  private def halfAway(value: Double): Double =
    if value >= 0 then math.floor(value + Half) else math.ceil(value - Half)

  /** A number that a text is, `isTooLong` when it is a whole one that no `Long` holds. */
  private final case class Read(whole: Option[Long], value: Double, isTooLong: Boolean):
    def isWhole: Boolean = whole.isDefined

  private val Number: Regex =
    "[ \\t\\n\\r\\x0b\\f]*+([+-]?+(?:[0-9]++(?:\\.[0-9]*+)?+|\\.[0-9]++)(?:[eE][+-]?+[0-9]++)?+)".r
  private val Blank = " \t\n\r\u000b\f"

  private def read(number: Regex.Match): Read =
    val text = number.group(1)
    val isWhole = !text.exists(".eE".contains(_))
    val whole = Option.when(isWhole)(text.toLongOption).flatten
    Read(whole, text.toDouble, isWhole && whole.isEmpty)

  private def numeric(text: String): Option[Read] =
    Option
      .when(mayBeNumber(text))(text)
      .flatMap(Number.findPrefixMatchOf(_))
      .filter(found => text.indexWhere(!Blank.contains(_), found.end) < 0)
      .map(read)

  /** Whether `text` begins as a number does. A `#switch` asks it of each case. */
  private def mayBeNumber(text: String): Boolean =
    text.headOption.exists: first =>
      first >= '0' && first <= '9' || Blank.contains(first) || "+-.".contains(first)

  /** Whether `text` is a number, with blanks around it or not (`is_numeric`). */
  def isNumeric(text: String): Boolean = numeric(text).isDefined

  /** `==` of two texts: two numbers are compared as such. */
  def looselyEqual(one: String, other: String): Boolean = looselyEqualTo(one)(other)

  /** The same for many texts that are compared with `one`, which is read once. */
  def looselyEqualTo(one: String): String => Boolean =
    lazy val number = numeric(one)
    other =>
      one == other || {
        val both = for
          first <- number
          second <- numeric(other)
        yield equal(first, second)
        both.getOrElse(false)
      }

  /** Whether two numbers that are written otherwise are the same. */
  private def equal(one: Read, other: Read): Boolean =
    if one.isWhole && other.isWhole then one.whole == other.whole
    else if one.isTooLong && other.isTooLong && one.value == other.value then false
    else if one.isWhole && other.isTooLong || other.isWhole && one.isTooLong then false
    else one.value == other.value && !one.value.isInfinite

  /** `(float)`: the number that `text` begins with, 0 without one. */
  def number(text: String): Double =
    Number.findPrefixMatchOf(text).fold(0.0)(found => read(found).value)

  /** `(int)`: the whole number that `text` begins with, 0 without one and for one without an end.
    */
  def whole(text: String): Long =
    Number
      .findPrefixMatchOf(text)
      .map(read)
      .filterNot(_.value.isInfinite)
      .fold(0L)(number => number.whole.getOrElse(number.value.toLong))
