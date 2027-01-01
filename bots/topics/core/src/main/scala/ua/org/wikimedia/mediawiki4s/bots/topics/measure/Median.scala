package ua.org.wikimedia.mediawiki4s.bots.topics.measure

private[measure] object Median:

  private val Two = 2

  /** The median of `count` values, at least one, of which `sorted` gives the one at a place from 0:
    * the middle one, or the mean of the middle two.
    */
  def of(count: Int, sorted: Int => Double): Double =
    (sorted((count - 1) / Two) + sorted(count / Two)) / Two
