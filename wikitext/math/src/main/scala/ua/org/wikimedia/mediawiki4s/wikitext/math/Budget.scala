package ua.org.wikimedia.mediawiki4s.wikitext.math

/** The steps ([[FormulaLimits.steps]]) that all formulas of a page may take together. A formula may
  * be short, have little MathML and still be long to read: units with fractions in fractions are
  * translated into a TeX that has each of them four times.
  */
final private[wikitext] class StepsOfPage(most: Long = StepsOfPage.Most):

  private var steps = 0L // scalafix:ok DisableSyntax.var

  /** Whether `count` steps more are within the limit. */
  private[math] def takes(count: Int): Boolean =
    steps += count
    steps <= most

private[wikitext] object StepsOfPage:

  /** Five formulas of the largest kind. Those of the real article with the most take 30,400. It is
    * no fixed time: a step of one kind of formula takes twenty times that of another.
    */
  val Most: Long = 5_000_000L

/** What a formula has taken so far, with the chemistry in it and what that becomes. */
final private[math] class Budget(val limits: FormulaLimits, page: StepsOfPage = StepsOfPage()):

  private var steps = 0L // scalafix:ok DisableSyntax.var

  /** Whether `count` steps more are within the limits of the formula and of its page. */
  def takes(count: Int): Boolean =
    steps += count
    page.takes(count) && steps <= limits.steps
