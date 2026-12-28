package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import java.lang.{Double as JDouble, Long as JLong}
import java.math.{BigDecimal as JBigDecimal, MathContext, RoundingMode}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{
  Arithmetic,
  LuaString,
  NumberText,
  Raw,
  Value
}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Buffer, Meter}

/** `string.format`: C's `printf`, a value at a time. */
private[lib] object Formats:

  /** `%-08.3f` without its letter. */
  private final case class Form(
      isLeft: Boolean,
      hasPlus: Boolean,
      hasBlank: Boolean,
      isFull: Boolean,
      hasZeros: Boolean,
      width: Int,
      precision: Option[Int]
  ):

    /** `text` with blanks to the width. */
    def padded(text: String): String =
      val blanks = " " * (width - text.length)
      if isLeft then text + blanks else blanks + text

    /** A number, whose zeros stand after its sign. */
    def padded(sign: String, digits: String, withZeros: Boolean): String =
      if withZeros && hasZeros && !isLeft then
        sign + "0" * (width - sign.length - digits.length) + digits
      else padded(sign + digits)

    def signOf(isNegative: Boolean): String =
      if isNegative then "-" else if hasPlus then "+" else if hasBlank then " " else ""

  private val Flags = "-+ #0"

  /** A text of so many bytes is not cut at a zero byte, and no width is asked for it. */
  private val LongText = 100

  private val StepsOfDigit = 4

  /** No number has more digits. */
  private val MostWritten = 420

  // scalafix:off DisableSyntax.var
  def format(arguments: Arguments): Array[Value] =
    val meter = arguments.machine.meter
    val asked = arguments.text(1)
    meter.steps(asked.length / Meter.BytesEach)
    val pattern = asked.raw
    val result = Buffer(arguments.machine)
    var at = 0
    var used = 1
    while at < pattern.length do
      meter.step()
      val sign = pattern.indexOf('%', at)
      if sign < 0 then
        result.write(pattern.substring(at))
        at = pattern.length
      else
        if sign > at then result.write(pattern.substring(at, sign))
        if letter(pattern, sign + 1) == '%' then
          result.write('%')
          at = sign + 1 + 1
        else
          used += 1
          if !arguments.isGiven(used) then arguments.fail(used, "no value")
          val end = endOfForm(pattern, sign + 1, arguments)
          val form = formOf(pattern.substring(sign + 1, end))
          longText(form, letter(pattern, end), arguments, used) match
            case Some(text) => result.write(text)
            case None       =>
              val made = written(form, letter(pattern, end), arguments, used)
              // A number with many digits takes much work
              meter.steps(made.length.min(MostWritten) * StepsOfDigit)
              result.write(made)
          at = end + 1
    Array(result.text)

  private def letter(pattern: String, at: Int): Char =
    if at < pattern.length then pattern.charAt(at) else '\u0000'

  private def isDigit(character: Char): Boolean = character >= '0' && character <= '9'

  private val MostDigits = 2

  private def endOfForm(pattern: String, from: Int, arguments: Arguments): Int =
    def digits(at: Int) =
      at + (0 until MostDigits).takeWhile(offset => isDigit(letter(pattern, at + offset))).size
    var at = from
    while at - from <= Flags.length && Flags.indexOf(letter(pattern, at)) >= 0 do at += 1
    if at - from > Flags.length then arguments.fail("invalid format (repeated flags)")
    at = digits(at)
    if letter(pattern, at) == '.' then at = digits(at + 1)
    if isDigit(letter(pattern, at)) then
      arguments.fail("invalid format (width or precision too long)")
    at
  // scalafix:on DisableSyntax.var

  private def formOf(text: String): Form =
    val flags = text.takeWhile(Flags.indexOf(_) >= 0)
    val sizes = text.drop(flags.length)
    def number(digits: String) = if digits.isEmpty then 0 else digits.toInt
    Form(
      isLeft = flags.contains('-'),
      hasPlus = flags.contains('+'),
      hasBlank = flags.contains(' '),
      isFull = flags.contains('#'),
      hasZeros = flags.contains('0'),
      width = number(sizes.takeWhile(isDigit)),
      precision = Option.when(sizes.contains('.'))(number(sizes.dropWhile(isDigit).drop(1)))
    )

  /** What `%s` gives as it is. */
  private def longText(
      form: Form,
      letter: Char,
      arguments: Arguments,
      used: Int
  ): Option[LuaString] =
    Option
      .when(letter == 's' && form.precision.isEmpty)(arguments.text(used))
      .filter(_.length >= LongText)

  private def written(form: Form, letter: Char, arguments: Arguments, used: Int): String =
    letter match
      case 'c' =>
        // C's text ends at a zero byte, also at the one that was asked for
        Raw.cString(form.padded((character(arguments.number(used)) & ByteMask).toChar.toString))
      case 'd' | 'i' =>
        val number = Arithmetic.toLong(arguments.number(used))
        whole(form, form.signOf(number < 0), JLong.toUnsignedString(number.abs))
      case 'u' => whole(form, "", JLong.toUnsignedString(unsigned(arguments.number(used))))
      case 'o' =>
        val digits = precise(form, JLong.toOctalString(unsigned(arguments.number(used))))
        val full = if form.isFull && !digits.startsWith("0") then s"0$digits" else digits
        form.padded("", full, withZeros = form.precision.isEmpty)
      case 'x' | 'X' =>
        val number = unsigned(arguments.number(used))
        val sign = if form.isFull && number != 0 then "0x" else ""
        val text = whole(form, sign, JLong.toHexString(number))
        if letter == 'X' then text.toUpperCase(Locale.ROOT) else text
      case 'e' | 'f' | 'g' => decimal(form, letter, arguments.number(used))
      case 'E' | 'G'       =>
        decimal(form, letter.toLower, arguments.number(used)).toUpperCase(Locale.ROOT)
      case 'q' =>
        val text = arguments.text(used)
        arguments.machine.meter.steps(text.length)
        quoted(text.raw)
      case 's' =>
        // No more is looked at than is shown: the text may be long
        val bytes = arguments.text(used).bytes
        form.padded(Raw.cString(Raw.of(form.precision.fold(bytes)(bytes.take))))
      case other =>
        arguments.fail(s"invalid option '%${Raw.cString(other.toString)}' to 'format'")

  private val ByteMask = 0xff

  /** `(int)` straight from the number, not by way of 64 bits as [[Arithmetic.toInt]]. */
  private def character(number: Double): Int =
    if number > Int.MinValue.toDouble - 1 && number < Int.MaxValue.toDouble + 1 then number.toInt
    else Int.MinValue

  private val Half = 9223372036854775808.0

  /** `(unsigned long)` as computers of a wiki have it, where C leaves it open. */
  private def unsigned(number: Double): Long =
    if number >= Half then Arithmetic.toLong(number - Half) ^ Long.MinValue
    else Arithmetic.toLong(number)

  private def precise(form: Form, digits: String): String = form.precision match
    case Some(0) if digits == "0" => ""
    case Some(least)              => "0" * (least - digits.length) + digits
    case None                     => digits

  private def whole(form: Form, sign: String, digits: String): String =
    form.padded(sign, precise(form, digits), withZeros = form.precision.isEmpty)

  private def quoted(text: String): String =
    val shown = text.flatMap:
      case special @ ('"' | '\\' | '\n') => s"\\$special"
      case '\r'                          => "\\r"
      case '\u0000'                      => "\\000"
      case other                         => other.toString
    s"\"$shown\""

  // Numbers with a point

  private val UsualPrecision = 6
  private val LeastExponent = -4

  private def decimal(form: Form, letter: Char, number: Double): String =
    val sign = form.signOf(JDouble.doubleToRawLongBits(number) < 0)
    if number.isNaN || number.isInfinite then
      form.padded(sign, if number.isNaN then "nan" else "inf", withZeros = false)
    else
      val precision = form.precision.getOrElse(UsualPrecision)
      val exact = JBigDecimal(number.abs)
      val digits = letter match
        case 'f' => fixed(exact, precision, form.isFull)
        case 'e' => scientific(exact, precision, form.isFull)
        case _   => shorter(exact, precision.max(1), form.isFull)
      form.padded(sign, digits, withZeros = true)

  private def fixed(number: JBigDecimal, precision: Int, isFull: Boolean): String =
    val digits = number.setScale(precision, RoundingMode.HALF_EVEN).toPlainString
    if isFull && precision == 0 then s"$digits." else digits

  private def rounded(number: JBigDecimal, digits: Int): JBigDecimal =
    number.round(MathContext(digits, RoundingMode.HALF_EVEN))

  private def exponentOf(number: JBigDecimal): Int =
    if number.signum == 0 then 0 else number.precision - number.scale - 1

  private def scientific(number: JBigDecimal, precision: Int, isFull: Boolean): String =
    val shown = rounded(number, precision + 1)
    val digits = shown.unscaledValue.toString.padTo(precision + 1, '0')
    val point = if precision > 0 || isFull then "." else ""
    s"${digits.take(1)}$point${digits.drop(1)}e${NumberText.exponentText(exponentOf(shown))}"

  /** `%g`, without zeros at the end unless it is full. */
  private def shorter(number: JBigDecimal, precision: Int, isFull: Boolean): String =
    val exponent = exponentOf(rounded(number, precision))
    val text =
      if exponent < LeastExponent || exponent >= precision then
        scientific(number, precision - 1, isFull)
      else fixed(number, precision - 1 - exponent, isFull)
    if isFull then text
    else
      val (digits, power) = text.span(_ != 'e')
      val kept =
        if digits.contains('.') then digits.reverse.dropWhile(_ == '0').reverse.stripSuffix(".")
        else digits
      kept + power
