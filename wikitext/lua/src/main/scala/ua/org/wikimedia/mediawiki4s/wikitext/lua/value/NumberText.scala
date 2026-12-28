package ua.org.wikimedia.mediawiki4s.wikitext.lua.value

import java.lang.{Double as JDouble, Long as JLong}
import java.math.{BigDecimal as JBigDecimal, MathContext, RoundingMode}
import java.nio.charset.StandardCharsets.ISO_8859_1

/** Numbers as the texts of C. */
private[mediawiki4s] object NumberText:

  private val Digits = 14

  /** Below it a whole number has at most [[Digits]] digits. */
  private val WholeBelow = 1e14

  /** As `tostring` and `..` write it, by `%.14g`. */
  def written(value: Double): String =
    val whole = value.toLong
    if whole == value && value.abs < WholeBelow && !isNegativeZero(value) then whole.toString
    else if value.isNaN || value.isInfinite then endless(value)
    else general(value, Digits)

  /** A NaN or an infinity. */
  def endless(value: Double): String =
    val sign = if JDouble.doubleToRawLongBits(value) < 0 then "-" else ""
    s"$sign${if value.isNaN then "nan" else "inf"}"

  def isNegativeZero(value: Double): Boolean =
    value == 0 && JDouble.doubleToRawLongBits(value) != 0

  private val LeastExponent = -4

  /** `%.{precision}g` of a finite number. */
  def general(value: Double, precision: Int): String =
    if value == 0 then if isNegativeZero(value) then "-0" else "0"
    else
      val rounded = JBigDecimal(value).round(MathContext(precision, RoundingMode.HALF_EVEN))
      val digits = rounded.unscaledValue.abs.toString
      val exponent = digits.length - rounded.scale - 1
      val kept = digits.reverse.dropWhile(_ == '0').reverse
      val sign = if value < 0 then "-" else ""
      if exponent < LeastExponent || exponent >= precision then
        s"$sign${withPoint(kept, 1)}e${exponentText(exponent)}"
      else if exponent < 0 then s"${sign}0.${"0" * (-exponent - 1)}$kept"
      else s"$sign${withPoint(kept.padTo(exponent + 1, '0'), exponent + 1)}"

  private def withPoint(digits: String, at: Int): String =
    if digits.length <= at then digits else s"${digits.take(at)}.${digits.drop(at)}"

  /** The sign and at least two digits. */
  def exponentText(exponent: Int): String =
    val digits = exponent.abs.toString
    s"${if exponent < 0 then "-" else "+"}${if digits.length == 1 then "0" else ""}$digits"

  // Reading

  private val Space = "[ \\t\\n\\x0b\\f\\r]*"

  /** What `strtod` reads and nothing else, between blanks. Digits are never given back, or a long
    * row of them before a wrong character would be tried at each length.
    */
  private val Readable = (
    s"$Space([+-]?)(?:(0[xX](?:[0-9a-fA-F]++(?:\\.[0-9a-fA-F]*+)?|\\.[0-9a-fA-F]++)([pP][+-]?[0-9]++)?)" +
      "|((?:[0-9]++(?:\\.[0-9]*+)?|\\.[0-9]++)(?:[eE][+-]?[0-9]++)?)" +
      s"|((?i:inf(?:inity)?))|((?i:nan)(?:\\([0-9a-zA-Z_]*\\))?))$Space"
  ).r

  /** Most numbers in pages are short: so many digits are read without [[Readable]]. */
  private val ShortDigits = 9
  private val Base = 10

  /** The number that is the whole of `text`, as a calculation takes a text for a number. What comes
    * after a zero byte does not count.
    */
  def read(text: LuaString): Option[Double] =
    val bytes = text.bytes
    if bytes.length <= ShortDigits && bytes.length > 0 && bytes.forall(isDigit) then
      Some(bytes.foldLeft(0)((number, digit) => number * Base + digit - '0'))
    else
      val end = bytes.indexOf(0.toByte)
      readLong(String(if end < 0 then bytes else bytes.take(end), ISO_8859_1))

  private def isDigit(byte: Byte): Boolean = byte >= '0' && byte <= '9'

  private def readLong(text: String): Option[Double] = text match
    case Readable(sign, hexadecimal, power, decimal, infinite, _) =>
      val value =
        if Option(hexadecimal).isDefined then
          JDouble.parseDouble(if Option(power).isEmpty then s"${hexadecimal}p0" else hexadecimal)
        else if Option(decimal).isDefined then JDouble.parseDouble(decimal)
        else if Option(infinite).isDefined then Double.PositiveInfinity
        else Num.PositiveNaN
      Some(if sign == "-" then negated(value) else value)
    case _ => None

  private val Whole = s"$Space([+-]?)(0[xX](?=[0-9a-fA-F]))?([0-9a-zA-Z]+)$Space".r
  private val Hexadecimal = 16
  private val MostUnsigned = BigInt(2).pow(JLong.SIZE) - 1

  /** The whole number that is the whole of `text` with the base `base`, by `strtoul`: with 64 bits
    * and no sign, so that `-1` is the largest.
    */
  def readWhole(text: LuaString, base: Int): Option[Double] = Raw.cString(text.raw) match
    case Whole(sign, prefix, rest) =>
      // A larger base may have `x` as a digit
      val digits = if base == Hexadecimal then rest else Option(prefix).getOrElse("") + rest
      Option.when(digits.forall(Character.digit(_, base) >= 0))(unsigned(sign, digits, base))
    case _ => None

  private def unsigned(sign: String, digits: String, base: Int): Double =
    // Any more digits are too large, and take long
    val value = BigInt(digits.dropWhile(_ == '0').take(JLong.SIZE + 1).prependedAll("0"), base)
    val kept =
      if value > MostUnsigned then MostUnsigned
      else if sign == "-" then (MostUnsigned + 1 - value) & MostUnsigned
      else value
    kept.toDouble

  /** With the sign of a NaN turned too, which Java does not promise. */
  def negated(value: Double): Double =
    if value.isNaN then
      if JDouble.doubleToRawLongBits(value) < 0 then Num.PositiveNaN else Num.NegativeNaN
    else -value
