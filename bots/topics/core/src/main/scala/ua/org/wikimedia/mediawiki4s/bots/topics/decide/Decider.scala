package ua.org.wikimedia.mediawiki4s.bots.topics.decide

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, LinkSet, Once}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

/** Decides every link of `facts` by a rulebook. For a link the first of these that speaks decides:
  *
  *   1. a `link` of the topic's file, whether it follows, stops or is to be discussed, which stops
  *      too;
  *   2. a `link` of `marks.tsv`;
  *   3. a lock on the link's parent, unless the parent is the topic itself or the topic's file
  *      excepts the lock: stopped;
  *   4. the rules that select the link, without those that the topic's file excepts;
  *   5. else the link is undecided.
  *
  * Among rules, one is overruled on a link when a rule of the other direction that selects it too
  * has all its conditions and more ([[rule.Specificity]]). What is left decides: follow, stop, or,
  * when rules of both directions are left, stop, and the link is contested.
  *
  * A rule is run once, however often it is asked for, and what it says of the topic alone is judged
  * once for each topic; only a rule that joins `?topic` to the link is run again for each. A
  * decider made by [[withEntry]], [[without]] or [[of]] shares the runs. The decisions are kept
  * too. Several threads may ask at once.
  */
final class Decider private[topics] (
    private[topics] val facts: Facts,
    rulebook: Rulebook,
    selected: Selections
):

  def this(facts: Facts, book: Rulebook) = this(facts, book, Selections.of(facts))

  private val graph = facts.graph
  private val (resolved, unresolved) = rulebook.resolve(graph)

  /** The rulebook as its files have it. */
  private[topics] def entered: Rulebook = rulebook

  /** The rulebook with the graph's nodes in the place of titles. */
  def book: ResolvedBook = resolved

  /** What the rulebook names and the graph lacks. */
  def notes: Vector[Note] = unresolved

  /** The decisions without a topic: `?topic` has no facts, and no topic's file applies. */
  def wiki: Decisions = decisions(None)

  /** The decisions for the topic of the category `topic`. */
  def topic(topic: CategoryNode): Decisions = decisions(Some(topic))

  private val decided = Once[Option[CategoryNode], Decisions]()

  private def decisions(topic: Option[CategoryNode]): Decisions = decided(topic)(decide(topic))

  /** The links that `rule` selects without a topic, whatever decides them. */
  def selects(rule: Rule): LinkSet = selected(rule, None)

  /** A decider of the rulebook with `entry` in it ([[book.Rulebook.withEntry]]). */
  def withEntry(entry: Entry): Decider = Decider(facts, rulebook.withEntry(entry), selected)

  /** A decider of `other`, a rulebook of the same wiki. */
  def of(other: Rulebook): Decider = Decider(facts, other, selected)

  /** A decider of the rulebook without `entry` ([[book.Rulebook.without]]). */
  def without(entry: Entry): Decider = Decider(facts, rulebook.without(entry), selected)

  // For each rule, the rules that have all its conditions and more, by their names.
  private lazy val narrower: Map[String, Set[String]] =
    resolved.rules.map { rule =>
      val names = resolved.rules.filter(Specificity.stricter(_, rule)).map(_.name)
      rule.name -> names.toSet
    }.toMap

  private def decide(topic: Option[CategoryNode]): Decisions =
    val file = topic.flatMap(resolved.topics.get)
    // The topic's links take the place of the wiki's.
    val marks = resolved.links ++ file.fold(Map.empty[LinkId, Mark.OfLink])(_.links)
    val locked = resolved.locks.keySet -- topic -- file.fold(Set.empty)(_.exceptLocks)
    val excepted = file.fold(Set.empty[String])(_.exceptRules)
    val rules = resolved.rules.filterNot(rule => excepted(rule.name))

    def set(links: Iterable[LinkId]): LinkSet = LinkSet.of(graph.links, links)
    def marked(direction: Direction): LinkSet =
      set(marks.collect { case (link, mark: Mark.Link) if mark.direction == direction => link })

    val discussed = marks.collect { case (link, mark: Mark.Discuss) => link -> mark }
    val markedFollow = marked(Direction.Follow)
    val markedStop = marked(Direction.Stop) | set(discussed.keys)
    val lockStop =
      set(locked.flatMap(graph.linksFrom(_).map(LinkId(_)))) - markedFollow - markedStop
    // What a link or a lock decides, the rules do not.
    val above = markedFollow | markedStop | lockStop

    val selects = rules.map(rule => rule.name -> selected(rule, topic)).toMap
    // The links of each rule that no rule of the other direction overrules.
    val left = rules.map { rule =>
      val overruling = rules.filter { other =>
        other.direction != rule.direction && narrower(rule.name)(other.name)
      }
      rule.name -> overruling.foldLeft(selects(rule.name))((set, other) =>
        set - selects(other.name)
      )
    }.toMap

    def all(direction: Direction): LinkSet =
      rules
        .filter(_.direction == direction)
        .foldLeft(LinkSet.empty(graph.links))((set, rule) => set | left(rule.name))

    val follows = all(Direction.Follow)
    val stops = all(Direction.Stop)
    val followed = markedFollow | (follows - stops - above)
    val stopped = markedStop | lockStop | (stops - above)

    def entry(link: LinkId): String =
      marks.get(link) match
        case Some(mark) => mark.name
        case None       =>
          val parent = graph.parent(link)
          if locked(parent) then resolved.locks(parent).name
          else winner(link)

    // The most specific of the rules on the side that decides, then the first by name.
    def winner(link: LinkId): String =
      val side = if followed.contains(link) then Direction.Follow else Direction.Stop
      val winning = rules
        .filter(rule => rule.direction == side && left(rule.name).contains(link))
        .map(_.name)
      winning.filterNot(name => winning.exists(narrower(name))).min

    Decisions(followed, stopped, (follows & stops) - above, discussed, entry)
