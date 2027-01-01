package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

/** The links that only one of two rules selects, without a topic: `A MINUS { B }` and
  * `B MINUS { A }`.
  *
  * @param both
  *   how many links both select
  */
final case class RuleDifference(onlyA: Vector[LinkId], onlyB: Vector[LinkId], both: Int)

object RuleDifference:

  /** Compares `a` and `b`, neither of which need be in the decider's rulebook. */
  def of(decider: Decider, a: Rule, b: Rule): RuleDifference =
    val ofA = decider.selects(a)
    val ofB = decider.selects(b)
    RuleDifference((ofA - ofB).toVector, (ofB - ofA).toVector, (ofA & ofB).size)
