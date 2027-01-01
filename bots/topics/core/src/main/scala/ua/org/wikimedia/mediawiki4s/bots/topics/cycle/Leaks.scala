package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Walks
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

/** Why no lock is offered for a category that subjects leak through. */
enum NoLock(val reason: String):

  /** A lock would end the subject's own list. */
  case IsSubject extends NoLock("it is a subject itself")

  /** What is on the ways of one subject alone may well be a part of it, and other subjects lose
    * nothing by it: a stop of one link of the way is enough.
    */
  case OneSubject extends NoLock("it leads one subject only astray: stop a link of its way")

/** A category that subjects leak through.
  *
  * @param ways
  *   how many ways from a subject to a category foreign to it lead through it
  * @param subjects
  *   from how many subjects
  * @param example
  *   the longest of those ways, from its subject to the foreign category
  * @param lock
  *   the entry that stops all below it, or why none is offered. It is for a category that is vague;
  *   one that is sound and leaks all the same is better served by the stop of a link below it
  */
final case class Leak(
    category: CategoryNode,
    ways: Int,
    subjects: Int,
    example: Vector[LinkId],
    lock: Either[NoLock, Mark.Lock]
)

/** What was found of the foreign pairs ([[Leaks.of]]).
  *
  * @param findings
  *   the categories on the most ways first
  * @param leftOut
  *   how many further categories are on some way
  * @param ways
  *   how many foreign pairs are reached, one way for each
  * @param looked
  *   how many pairs were looked for: those whose two categories the run has
  * @param direct
  *   the links that lead from a subject to a category foreign to it at once: ways without a place
  *   between
  */
final case class Leaks(
    findings: Vector[Leak],
    leftOut: Int,
    ways: Int,
    looked: Int,
    direct: Vector[LinkId]
)

/** The places by which subjects reach what is plainly not theirs.
  *
  * From each subject a shortest way is read to each category that `foreign.tsv` declares foreign to
  * it, over the links that are not stopped for the subject. Every category between the two ends is
  * on the way: one that is on many ways, of many subjects, is a place where they all go astray. Of
  * two on as many ways the one with the more subjects comes first, then the one with the longer
  * example, then the one nearer to the subjects, where the ways come together.
  *
  * Only one way of each pair is read, so a lock on a category may turn the ways to others: the
  * findings are looked at again after each entry.
  */
object Leaks:

  /** The `count` places that most ways lead through. */
  def of(decider: Decider, count: Int): Leaks =
    val graph = decider.facts.graph
    val every = LinkSet.all(graph.links)
    val walks = Walks(graph)
    val pairs = decider.book.foreign.distinct.groupMap(_.subject)(_.category).toVector
    val found = AtOnce(pairs) { (subject, foreign) =>
      val walked = walks.walk(subject, every - decider.topic(subject).stopped)
      foreign.filter(walked.reaches).map(end => Way(subject, walked.way(end)))
    }.flatten.sortBy(way => (way.subject.value, way.links.lastOption.map(_.value)))
    val (direct, long) = found.partition(_.links.sizeIs <= 1)
    val through = long.flatMap { way =>
      way.links.init.zipWithIndex.map { (link, at) => graph.child(link) -> Through(way, at + 1) }
    }
    val places = through
      .groupMap((category, _) => category)((_, through) => through)
      .toVector
      .map((category, of) => place(decider, category, of))
      .sortBy(place => (place.order, place.leak.category.value))
    Leaks(
      places.take(count).map(_.leak),
      places.drop(count).size,
      found.size,
      pairs.map((_, foreign) => foreign.size).sum,
      direct.flatMap(_.links)
    )

  /** A way from a subject to a category foreign to it. */
  private final case class Way(subject: CategoryNode, links: Vector[LinkId])

  /** A way that leads through a category, which is `steps` links below the subject. */
  private final case class Through(way: Way, steps: Int)

  /** A leak and what it is ranked by, the lowest first. */
  private final case class Place(leak: Leak, order: (Int, Int, Int, Int))

  private def place(
      decider: Decider,
      category: CategoryNode,
      through: Vector[Through]
  ): Place =
    val subjects = through.map(_.way.subject).distinct.size
    // The first of several as long: the ways are sorted.
    val example = through.map(_.way.links).maxBy(_.size)
    val name = decider.facts.graph.name(category)
    val told = s"${through.size.toString} ways lead through it to categories " +
      s"foreign to ${subjects.toString} subjects"
    val lock: Either[NoLock, Mark.Lock] =
      if decider.book.subjects.contains(category) then Left(NoLock.IsSubject)
      else if subjects == 1 then Left(NoLock.OneSubject)
      else Right(Mark.Lock(name, told))
    Place(
      Leak(
        category,
        through.size,
        subjects,
        example,
        lock
      ),
      (-through.size, -subjects, -example.size, through.map(_.steps).sum)
    )
