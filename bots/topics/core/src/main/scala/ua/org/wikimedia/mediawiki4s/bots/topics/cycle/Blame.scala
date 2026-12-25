package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, Lined, Shares, Subjects, Walks}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** A link's state, and what decides it, `None` when nothing does. */
final case class Decided(state: State, by: Option[By])

/** A link whose state differs between two rulebooks.
  *
  * @param topic
  *   the topic for which they do, when they do not for the wiki, `None` for the wiki
  */
final case class ChangedLink(
    link: LinkId,
    topic: Option[CategoryNode],
    before: Decided,
    after: Decided
)

/** What a link brings to one topic, or takes from it. */
final case class Part(topic: CategoryNode, categories: Int, articles: Int)

/** A link behind a change, as [[Cause]] tells it, before it is known what share it makes. */
private[cycle] final case class Turned(link: LinkId, parts: Vector[Part], way: Vector[LinkId]):

  def articles: Int = parts.map(_.articles).sum

/** A link behind a change.
  *
  * @param parts
  *   what it alone brings to each topic, or takes from it, the links named before it being done
  *   already; the topic with the most articles first
  * @param way
  *   a shortest way from that first topic over the link, which is its last
  * @param soFar
  *   the share of the whole change that this link and those named before it make
  */
final case class Cause(link: LinkId, parts: Vector[Part], way: Vector[LinkId], soFar: Double):

  /** The categories of all the topics together. */
  def categories: Int = parts.map(_.categories).sum

  /** The articles of all the topics together; one that two topics gain counts twice. */
  def articles: Int = parts.map(_.articles).sum

/** The articles that the topics gain, or lose, and the links behind it.
  *
  * @param whole
  *   how many articles, those of all the topics together, on the way through the links that both
  *   rulebooks have open: what comes by one link instead of another is lost and gained here, though
  *   the list stays as it is; [[Moved]] has the net numbers
  * @param causes
  *   the links that alone bring the most, the best first
  * @param remainder
  *   how many articles the named links do not account for: what other links bring that are too
  *   small to name, or what no link brings alone, since two must open, or close, together
  * @param leftOut
  *   how many articles the links move too that are not counted, since a line of a topic's file puts
  *   them inside or outside whatever the links say
  */
final case class Shift(whole: Int, causes: Vector[Cause], remainder: Int, leftOut: Int)

/** The links that open ways to the topics and what these gain by it, those that close ways and what
  * is lost by that, and what is left of both in the end.
  *
  * @param gained
  *   how many articles are in the lists after the change and were not before it, those of all the
  *   topics together. One that an `inside` or `outside` line of a topic's file decides is not
  *   counted here either
  * @param lost
  *   how many were before it and are not after it, counted in the same way
  */
final case class Moved(opened: Shift, closed: Shift, gained: Int, lost: Int)

/** Which links are behind the difference of two rulebooks.
  *
  * The lists of the rulebook's subjects are compared, those that are certain, over followed links,
  * and those that are possible, over all but stopped ones. From the one rulebook to the other the
  * links that close are taken first, each measured by what is lost when it alone is closed; then
  * those that open, each by what is gained when it alone is opened. The one that moves the most
  * articles, over all topics, is done, and the rest measured again, until the next would move under
  * 1% of what they all do ([[Blame.Least]]) or [[Blame.Most]] are named. Every count is exact.
  *
  * An article that a line of a topic's file, of either rulebook, puts inside or outside is not
  * counted: no link decides it.
  *
  * @param changed
  *   every link whose state differs, first those of the wiki and then those of the single topics
  */
final case class Blame(changed: Vector[ChangedLink], certain: Moved, possible: Moved)

object Blame:

  /** A link that moves a smaller share of the whole change is not named. */
  val Least: Double = 0.01

  /** So many links are named at most. */
  val Most: Int = 10

  /** The links that `before` and `after`, two rulebooks of the same facts, decide otherwise, for
    * the wiki and then for each subject of either: [[Blame.changed]] without what is behind it.
    */
  def changed(before: Decider, after: Decider): Vector[ChangedLink] =
    val topics = AtOnce((after.book.subjects ++ before.book.subjects).distinct) { topic =>
      Compared(topic, before.topic(topic), after.topic(topic), None)
    }
    changed(before.wiki, after.wiki, topics)

  /** What is behind the change from `before` to `after`, two rulebooks of the same facts, for the
    * subjects of `after`.
    */
  def of(before: Decider, after: Decider): Blame = of(Subjects(before), Subjects(after))

  /** The same of rulebooks whose decisions may be worked out already. */
  private[topics] def of(was: Subjects, is: Subjects): Blame =
    val before = was.decider
    val after = is.decider
    val graph = after.facts.graph
    require(before.facts.graph eq graph, "the rulebooks are not of one graph")
    val topics = AtOnce(after.book.subjects) { topic =>
      val spoken = Vector(before, after).flatMap(Lined.of(_, topic)).map(_.all)
      Compared(topic, before.topic(topic), after.topic(topic), spoken.reduceOption(_ | _))
    }
    val every = LinkSet.all(graph.links)
    val (certain, possible) =
      AtOnce.both(moved(graph, topics)(_.followed), moved(graph, topics)(every - _.stopped))
    Blame(changed(before.wiki, after.wiki, topics), certain, possible)

  /** What the two rulebooks say for one topic, and the articles that no link decides. */
  private final case class Compared(
      topic: CategoryNode,
      before: Decisions,
      after: Decisions,
      spoken: Option[ArticleSet]
  )

  private def changed(
      before: Decisions,
      after: Decisions,
      topics: Vector[Compared]
  ): Vector[ChangedLink] =
    val wiki = differing(before, after)
    wiki.toVector.map(change(_, None, before, after)) ++ topics.flatMap { of =>
      (differing(of.before, of.after) - wiki).toVector
        .map(change(_, Some(of.topic), of.before, of.after))
    }

  private def differing(before: Decisions, after: Decisions): LinkSet =
    def apart(one: LinkSet, other: LinkSet): LinkSet = (one | other) - (one & other)
    apart(before.followed, after.followed) | apart(before.stopped, after.stopped)

  private def change(
      link: LinkId,
      topic: Option[CategoryNode],
      before: Decisions,
      after: Decisions
  ): ChangedLink =
    def decided(by: Decisions): Decided = Decided(by.state(link), by.by(link))
    ChangedLink(link, topic, decided(before), decided(after))

  private def moved(graph: CategoryGraph, topics: Vector[Compared])(
      over: Decisions => LinkSet
  ): Moved =
    val turns = topics.map(of => Turn(of.topic, over(of.before), over(of.after), of.spoken))
    val walks = Walks(graph)
    val (gained, lost) = AtOnce(turns)(_.net(walks)).unzip
    val (opened, closed) =
      AtOnce.both(shift(Openings(graph, turns)), shift(Closings(graph, turns)))
    Moved(opened, closed, gained.sum, lost.sum)

  private def shift(movement: Movement): Shift =
    val whole = movement.whole
    @tailrec def next(at: Movement, left: Int, found: Vector[Cause]): Shift =
      val best =
        if found.sizeIs == Most then None
        else at.best.filter(_.articles >= Least * whole)
      best match
        case None      => Shift(whole, found, left, movement.leftOut)
        case Some(one) =>
          val rest = left - one.articles
          val cause = Cause(one.link, one.parts, one.way, Shares.of(whole - rest, whole))
          next(at.done(one.link), rest, found :+ cause)
    next(movement, whole, Vector.empty)
