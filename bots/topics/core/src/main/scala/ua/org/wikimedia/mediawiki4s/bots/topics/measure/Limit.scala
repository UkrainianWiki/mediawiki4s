package ua.org.wikimedia.mediawiki4s.bots.topics.measure

/** Whether a number that was computed, such as a difference of two shares or a mean, is at a limit
  * or past it. A `Double` may have it a little off: 0.15 - 0.14 is under 0.01. Shares that compare
  * two counts need none of this, for a quotient of two counts is equal to the limit when they are.
  */
private[measure] object Limit:

  /** What is nearer to a limit is at it: far more than a rounding, and far less than one article of
    * the largest wiki makes of a share.
    */
  private val Rounding = 1e-9

  /** Whether `value` is more than `limit`, and not just at it. */
  def isOver(value: Double, limit: Double): Boolean = value - limit > Rounding

  /** Whether `value` is at `limit` or over it. */
  def isReached(value: Double, limit: Double): Boolean = value - limit >= -Rounding
