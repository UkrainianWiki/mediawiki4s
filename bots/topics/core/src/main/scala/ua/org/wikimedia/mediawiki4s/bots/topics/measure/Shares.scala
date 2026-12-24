package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Locale

private[measure] object Shares:

  private val Hundred = 100

  /** `part` of `whole`, 0 when the whole is empty. */
  def of(part: Int, whole: Int): Double = if whole == 0 then 0.0 else part.toDouble / whole

  /** `share` in points: 0.15 as 15. */
  def points(share: Double): Double = share * Hundred

  /** `share` as a text shows it: `15.00%`. */
  def percent(share: Double): String = String.format(Locale.ROOT, "%.2f%%", points(share))
