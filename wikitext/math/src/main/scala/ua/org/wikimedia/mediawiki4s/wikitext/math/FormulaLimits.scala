package ua.org.wikimedia.mediawiki4s.wikitext.math

/** How much of a formula is read. MediaWiki has no such limits: a formula beyond them ends its
  * request when the memory is used up.
  *
  * @param length
  *   the characters of a formula
  * @param depth
  *   how deep braces, scripts, arguments and environments stand in one another; each level takes a
  *   part of the thread's stack
  * @param steps
  *   how often a part of the formula is read, also one that is read anew
  */
private[math] final case class FormulaLimits(length: Int, depth: Int, steps: Int)

private[math] object FormulaLimits:
  val Default: FormulaLimits = FormulaLimits(length = 100_000, depth = 200, steps = 1_000_000)
