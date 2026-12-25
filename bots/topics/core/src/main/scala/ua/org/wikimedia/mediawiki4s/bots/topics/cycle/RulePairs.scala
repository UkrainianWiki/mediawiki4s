package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Entry
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, Decider, Decisions, EntryCount, LinkSet}

/** Two rules of a rulebook that select links in common, without a topic.
  *
  * @param both
  *   how many links both select
  */
final case class RulePair(one: EntryCount, other: EntryCount, both: Int):

  /** Whether they say the same of these. */
  def agree: Boolean = one.direction == other.direction

/** What a rulebook would be without one of its rules.
  *
  * @param alone
  *   how many links are followed, stopped or undecided only because of the rule, for the wiki
  * @param inTopics
  *   how many others are so for a subject or a topic with a file, though not for the wiki
  */
final case class RuleNeed(rule: EntryCount, alone: Int, inTopics: Int):

  /** Whether no link would be in another state without it. */
  def isIdle: Boolean = alone == 0 && inTopics == 0

/** The rules of a rulebook beside each other.
  *
  * @param pairs
  *   each two that select links in common, those with the most first
  * @param apart
  *   how many pairs have none in common
  * @param needs
  *   every rule, by name, each looked at while all the others are there: of two that say the same
  *   neither is needed
  */
final case class RulePairs(pairs: Vector[RulePair], apart: Int, needs: Vector[RuleNeed])

object RulePairs:

  def of(decider: Decider): RulePairs =
    val counts = EntryCount.all(decider.facts.graph, decider).map(count => count.name -> count)
    val named = counts.toMap
    val rules = decider.book.rules.sortBy(_.name)
    val found = for
      (one, at) <- rules.zipWithIndex
      other <- rules.drop(at + 1)
      both = (decider.selects(one) & decider.selects(other)).size
    yield RulePair(named(one.name), named(other.name), both)
    val (sharing, apart) = found.partition(_.both > 0)
    RulePairs(
      sharing.sortBy(pair => (-pair.both, pair.one.name, pair.other.name)),
      apart.size,
      rules.map(rule => need(decider, rule, named(rule.name)))
    )

  private def need(decider: Decider, rule: Rule, count: EntryCount): RuleNeed =
    val without = decider.without(Entry.OfRule(rule))
    val wiki = differing(without.wiki, decider.wiki)
    val topics = AtOnce(Blame.topics(without, decider)) { topic =>
      differing(without.topic(topic), decider.topic(topic)) - wiki
    }
    RuleNeed(count, wiki.size, topics.reduceOption(_ | _).fold(0)(_.size))

  /** The links that are in another state. */
  private def differing(one: Decisions, other: Decisions): LinkSet =
    one.followed.apart(other.followed) | one.stopped.apart(other.stopped)
