package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** Every character as wide as 0.6 of the size: layouts whose numbers a spec can work out. */
object FixedMeasure extends Measure:
  val Advance = 0.6
  def width(text: String, face: Face, size: Double): Double = text.length * size * Advance
