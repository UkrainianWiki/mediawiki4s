package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{
  Judge,
  Judges,
  MadeGraph,
  MadeJudgement,
  MadeJudges,
  Walks
}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** A made-up category: how many articles are in it alone that belong to the topic, of how many the
  * wikis differ, and how many are clearly wrong.
  */
final case class Filled(title: String, belong: Int, differ: Int, wrong: Int)

/** A made-up wiki and one topic of it, the first of `categories`.
  *
  * @param shared
  *   clearly wrong articles that are in several categories
  */
final case class MadeTopic(
    categories: Vector[Filled],
    links: Vector[(String, String)],
    shared: Vector[Vector[String]]
):

  private enum Kind:
    case Belong, Differ, Wrong

  private val filed: Vector[(Kind, Vector[String])] =
    (for
      of <- categories
      (kind, count) <- Vector(
        Kind.Belong -> of.belong,
        Kind.Differ -> of.differ,
        Kind.Wrong -> of.wrong
      )
      _ <- 0 until count
    yield kind -> Vector(of.title)) ++ shared.map(Kind.Wrong -> _)

  private val made = MadeGraph(categories.map(_.title), links, filed.map((_, in) => in))
  private val topic = categories.head.title

  private val says =
    def of(kind: Kind): Set[Int] =
      filed.zipWithIndex.collect { case ((k, _), at) if k == kind => at }.toSet
    MadeJudgement(of(Kind.Belong), of(Kind.Differ), of(Kind.Wrong))

  /** What leaves the topic, by plain walks, when `link` is stopped beside the links `stopped`. */
  def leaves(link: LinkId, stopped: Vector[LinkId]): Judged =
    val graph = made.graph
    def reached(closed: Vector[LinkId]) =
      Walks(graph)
        .articles(made.node(topic), LinkSet.all(graph.links) - LinkSet.of(graph.links, closed))
    Judged.in(reached(stopped) - reached(stopped :+ link), judges.of(Judge.Joined, 0).get)

  val judges: Judges =
    MadeJudges.of(filed.size, Vector(made.node(topic) -> says))

  /** The rulebook that stops the links `stopped`. */
  def decider(stopped: (String, String)*): Decider =
    MadeTopic.decider(made, Vector(topic), stopped.toVector, Vector.empty)

  /** The rulebook of `marks`. */
  def decider(marks: Vector[Mark]): Decider = MadeBook.of(Vector(topic), marks).decider(made)

  def decider(book: MadeBook): Decider = book.decider(made)

  /** The rulebook of `marks` and of one rule, which stops the links to categories named `word`. */
  def decider(marks: Vector[Mark], word: String): Decider =
    MadeBook.of(Vector(topic), marks).copy(rules = Vector(MadeBook.stopsNamed(word))).decider(made)

  /** The titles of a link's ends, such as `Optics > Light`. */
  def name(link: LinkId): String = MadeTopic.name(made, link)

  /** The titles of the categories of a finding's way. */
  def titles(way: Vector[Tally]): Vector[String] =
    way.map(tally => made.graph.name(tally.category).value)

object MadeTopic:

  def marks(direction: Direction, links: Vector[(String, String)]): Vector[Mark] =
    links.map { (parent, child) =>
      Mark.Link(direction, CategoryName(parent), CategoryName(child), "made up")
    }

  def name(made: MadeGraph, link: LinkId): String =
    def of(node: CategoryNode) = made.graph.name(node).value
    s"${of(made.graph.parent(link))} > ${of(made.graph.child(link))}"

  /** A rulebook of links alone. */
  def decider(
      made: MadeGraph,
      subjects: Vector[String],
      stopped: Vector[(String, String)],
      followed: Vector[(String, String)]
  ): Decider = decider(made, subjects, stopped, followed, Vector.empty)

  /** A rulebook of links and of topics' files. */
  def decider(
      made: MadeGraph,
      subjects: Vector[String],
      stopped: Vector[(String, String)],
      followed: Vector[(String, String)],
      topics: Vector[TopicFile]
  ): Decider =
    val marks = this.marks(Direction.Stop, stopped) ++ this.marks(Direction.Follow, followed)
    MadeBook(subjects, Set.empty, marks, topics, Vector.empty, Vector.empty).decider(made)
