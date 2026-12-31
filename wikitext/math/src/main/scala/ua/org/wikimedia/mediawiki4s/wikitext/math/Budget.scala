package ua.org.wikimedia.mediawiki4s.wikitext.math

/** What a formula has taken so far, with the chemistry in it and what that becomes. */
final private[math] class Budget(val limits: FormulaLimits):

  private var steps = 0 // scalafix:ok DisableSyntax.var

  /** Whether `count` steps more are within the limit. */
  def takes(count: Int): Boolean =
    steps = math.min(steps.toLong + count, limits.steps + 1L).toInt
    steps <= limits.steps
