package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.math.BigDecimal.RoundingMode

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpNumber

/** Writes coordinates as `LatLongFormatter.php` does: in degrees, minutes and seconds, as far as
  * their precision, a part of a degree, goes.
  */
private[wikidata] object CoordinateText:

  def of(latitude: Double, longitude: Double, precision: Option[Double]): String =
    val exact = precision.filter(_ > 0).getOrElse(OneSecond)
    s"${directed(latitude, exact, "N", "S")}, ${directed(longitude, exact, "E", "W")}"

  private def directed(degrees: Double, precision: Double, above: String, below: String): String =
    val rounded = PhpNumber.rounded(math.abs(degrees) / precision, 0) * precision
    val text =
      if rounded.isInfinite then "0°0'INF\"" else magnitude(rounded, nearUnit(precision))
    // What is zero as it is written has no other side
    val isZero = !rounded.isInfinite && !text.exists(char => char >= '1' && char <= '9')
    text + (if degrees < 0 && !isZero then below else above)

  /** A precision that is a little less than a degree or a minute is taken for one. */
  private def nearUnit(precision: Double): Double =
    if precision >= 1 - OneMinute && precision < 1 then 1
    else if precision >= OneMinute - OneSecond && precision < OneMinute then OneMinute
    else precision

  private def magnitude(degrees: Double, precision: Double): String =
    if precision >= 1 then s"${decimal(degrees, 0)}°"
    else if precision >= OneMinute then
      val digits = significant(Minutes, precision)
      val minutes = PhpNumber.rounded(degrees * Minutes, digits)
      val whole = (minutes / Minutes).toLong
      s"$whole°${decimal(minutes - whole * Minutes, digits)}'"
    else
      val digits = significant(Seconds, precision)
      val seconds = PhpNumber.rounded(degrees * Seconds, digits)
      val minutes = (seconds / Minutes).toLong
      val whole = minutes / Minutes.toLong
      val left = decimal(seconds - minutes * Minutes, digits)
      s"""$whole°${minutes - whole * Minutes.toLong}'$left""""

  /** How many digits after the point tell a part of a degree as small as `precision`. */
  private def significant(partsOfDegree: Double, precision: Double): Int =
    math.ceil(-math.log10(partsOfDegree * precision)).toInt.max(0)

  private def decimal(value: Double, digits: Int): String =
    BigDecimal
      .exact(value)
      .setScale(digits.min(MostDigits), RoundingMode.HALF_EVEN)
      .bigDecimal
      .toPlainString

  /** So many digits after the point PHP writes at most. */
  private val MostDigits = 53

  private val Minutes = 60.0
  private val Seconds = 3600.0
  private val OneMinute = 1 / Minutes
  private val OneSecond = 1 / Seconds
