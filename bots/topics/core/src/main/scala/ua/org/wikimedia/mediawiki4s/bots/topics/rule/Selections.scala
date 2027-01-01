package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import ua.org.wikimedia.mediawiki4s.bots.topics.{Facts, KeptSelections, LinkSet, Once}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** The links that rules select, each worked out when first asked for and kept by the rule's
  * conditions, whatever its name. Several threads may ask at once.
  *
  * What a rule says of the topic alone ([[Parts]]) is judged once for each topic, and the rest is
  * run once for all of them. A rule whose rest uses `?topic` too is run whole for each topic.
  *
  * @param run
  *   [[RuleEngine.run]]
  * @param holds
  *   [[RuleEngine.holds]]
  */
private[topics] final class Selections(
    facts: Facts,
    run: (Rule, Option[CategoryNode]) => LinkSet,
    holds: (Rule, Option[CategoryNode]) => Boolean
):

  private type Asked = (Vector[Clause], Option[CategoryNode])
  private val links = Once[Asked, LinkSet]()
  private val judged = Once[Asked, Boolean]()

  /** The links that `rule` selects for `topic`, as [[RuleEngine.run]] gives them. */
  def apply(rule: Rule, topic: Option[CategoryNode]): LinkSet =
    val parts = Parts(rule)
    val ofLink = rule.copy(where = parts.link)
    if ofLink.usesTopic then kept(rule, topic)
    else if parts.topic.isEmpty || isFor(rule.copy(where = parts.topic), topic) then
      kept(ofLink, None)
    else LinkSet.empty(facts.graph.links)

  private def kept(rule: Rule, topic: Option[CategoryNode]): LinkSet =
    links(rule.where -> topic)(run(rule, topic))

  private def isFor(rule: Rule, topic: Option[CategoryNode]): Boolean =
    judged(rule.where -> topic)(holds(rule, topic))

private[topics] object Selections:

  /** What the engine of `facts` selects. */
  def of(facts: Facts): Selections =
    val engine = RuleEngine(facts)
    Selections(facts, engine.run, engine.holds)

  /** The same, each rule run only when `kept`, which are of the files of `facts`, lack its links.
    */
  def of(facts: Facts, kept: KeptSelections): Selections =
    val engine = RuleEngine(facts)
    val graph = facts.graph
    def run(rule: Rule, topic: Option[CategoryNode]): LinkSet =
      kept(rule, topic.map(graph.name(_).value), graph.links)(engine.run(rule, topic))
    Selections(facts, run, engine.holds)
