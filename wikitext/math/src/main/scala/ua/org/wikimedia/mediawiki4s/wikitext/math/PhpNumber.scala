package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.math.{BigDecimal, MathContext, RoundingMode}

private[math] object PhpNumber:

  /** A number as PHP writes it into a text, with its precision of 14 digits. */
  def text(number: Double): String =
    if number.isInfinite then if number > 0 then "INF" else "-INF"
    else
      val rounded = BigDecimal(number).round(Precision).stripTrailingZeros
      val exponent = rounded.precision - rounded.scale - 1
      if rounded.signum == 0 then "0"
      else if exponent < SmallestPlain || exponent >= Precision.getPrecision then
        val digits = rounded.unscaledValue.abs.toString
        val sign = if rounded.signum < 0 then "-" else ""
        val rest = if digits.length > 1 then digits.drop(1) else "0"
        s"$sign${digits.head}.${rest}E${if exponent < 0 then "-" else "+"}${exponent.abs}"
      else rounded.toPlainString

  /** `round` of PHP to `places` after the point. */
  def rounded(number: Double, places: Int): Double =
    if number.isInfinite then number
    else
      BigDecimal
        .valueOf(number)
        .round(MathContext(DoubleDigits, RoundingMode.HALF_UP))
        .setScale(places, RoundingMode.HALF_UP)
        .doubleValue

  private val Precision = MathContext(14, RoundingMode.HALF_EVEN)
  private val DoubleDigits = 15
  private val SmallestPlain = -4
