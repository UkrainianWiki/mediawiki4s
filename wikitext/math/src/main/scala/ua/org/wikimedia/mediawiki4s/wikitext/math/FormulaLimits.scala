package ua.org.wikimedia.mediawiki4s.wikitext.math

/** How much of a formula is read. MediaWiki has no such limits: a formula beyond them ends its
  * request when the memory is used up.
  *
  * @param length
  *   the characters of a formula with the style around it, as `{\displaystyle …}`. The longest of
  *   505,272 formulas of real articles has 5,063
  * @param depth
  *   how deep braces, scripts, arguments and environments stand in one another; each level takes a
  *   part of the thread's stack, for all of which 512 KB are enough. The deepest real one has 24
  * @param steps
  *   how often a part of the formula is read, also one that is read anew
  * @param output
  *   the characters of the MathML: a colour stands on every element in it, so that a formula may
  *   have as many as the square of its length. The largest real one has 62,442
  */
private[math] final case class FormulaLimits(length: Int, depth: Int, steps: Int, output: Int)

private[math] object FormulaLimits:
  val Default: FormulaLimits =
    FormulaLimits(length = 100_000, depth = 64, steps = 1_000_000, output = 1_000_000)
