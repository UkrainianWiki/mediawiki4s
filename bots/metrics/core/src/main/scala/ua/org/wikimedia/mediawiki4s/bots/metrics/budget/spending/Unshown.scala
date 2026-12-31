package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

/** Something with values of the project's expenses, of which a log or a message shows only what it
  * is.
  */
trait Unshown:
  self: Product =>

  override def toString: String = productPrefix
