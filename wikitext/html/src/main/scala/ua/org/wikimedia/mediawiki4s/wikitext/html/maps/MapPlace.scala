package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import java.math.{BigDecimal as JBigDecimal, MathContext, RoundingMode}

import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.Numerals

/** Writes a place for a reader (`CoordFormatter`). */
private[maps] object MapPlace:

  /** `48°51′24″N 2°21′8″E`: the message of the key and the values that `message` is given. */
  def words(latitude: Double, longitude: Double, numerals: Numerals)(
      message: (String, Vector[String]) => String
  ): String =
    val (across, along) = (Angle.of(latitude), Angle.of(longitude))
    message(
      s"kartographer-coord-lat-${across.sign}-lon-${along.sign}",
      (across.parts ++ along.parts).map(part => numerals.written(part.toString))
    )

  /** Degrees, minutes and seconds, and `pos` or `neg`. */
  final private case class Angle(sign: String, parts: Vector[Int])

  private object Angle:

    def of(degrees: Double): Angle =
      val seconds = rounded(degrees * OfDegree)
      val all = seconds.abs
      Angle(
        if seconds < 0 then "neg" else "pos",
        Vector(all / OfDegree, all / OfMinute % OfMinute, all % OfMinute)
      )

  private val OfMinute = 60
  private val OfDegree = 3600

  /** `round` of PHP before 8.4, which rounds to 15 digits first. */
  private def rounded(number: Double): Int =
    JBigDecimal(number).round(Digits).setScale(0, RoundingMode.HALF_UP).intValue

  private val Digits = MathContext(15, RoundingMode.HALF_UP)
