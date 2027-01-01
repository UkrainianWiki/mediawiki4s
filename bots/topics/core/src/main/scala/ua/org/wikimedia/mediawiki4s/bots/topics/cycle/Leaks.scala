package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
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

  /** Every pair whose way leads through it is reached all the same with the lock: by another way,
    * or over a `link` line to follow, which wins over a lock.
    */
  case EndsNone
      extends NoLock("alone it ends none of them: each foreign category can still be reached")

/** A lock that is offered.
  *
  * @param ends
  *   how many of the pairs whose ways lead through the category are reached no more when this lock
  *   is added and nothing else is changed: one at least
  */
final case class OfferedLock(mark: Mark.Lock, ends: Int)

/** A category that subjects leak through.
  *
  * @param ways
  *   how many ways from a subject to a category foreign to it lead through it
  * @param subjects
  *   from how many subjects
  * @param example
  *   the longest of those ways, from its subject to the foreign category
  * @param lock
  *   the entry that stops all below it, with what it does alone, or why none is offered. It is for
  *   a category that is vague; one that is sound and leaks all the same is better served by the
  *   stop of a link below it
  */
final case class Leak(
    category: CategoryNode,
    ways: Int,
    subjects: Int,
    example: Vector[LinkId],
    lock: Either[NoLock, OfferedLock]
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
  * Only one way of each pair is read, so a lock on a category may turn the ways to others. What a
  * lock alone ends is therefore counted by a walk with it ([[OfferedLock]]), and none is offered
  * that ends nothing. The findings are looked at again after each entry.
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
      .map(Place(_, _))
      .sortBy(place => (place.order, place.category.value))
    Leaks(
      AtOnce(places.take(count))(offered(decider, walks, _)),
      places.drop(count).size,
      found.size,
      pairs.map((_, foreign) => foreign.size).sum,
      direct.flatMap(_.links)
    )

  /** A way from a subject to a category foreign to it. */
  private final case class Way(subject: CategoryNode, links: Vector[LinkId])

  /** A way that leads through a category, which is `steps` links below the subject. */
  private final case class Through(way: Way, steps: Int)

  /** A category with the ways that lead through it, which are sorted. */
  private final case class Place(category: CategoryNode, through: Vector[Through]):

    val subjects: Int = through.map(_.way.subject).distinct.size

    /** The first of several as long. */
    val example: Vector[LinkId] = through.map(_.way.links).maxBy(_.size)

    /** What it is ranked by, the lowest first. */
    val order: (Int, Int, Int, Int) =
      (-through.size, -subjects, -example.size, through.map(_.steps).sum)

  private def offered(decider: Decider, walks: Walks, place: Place): Leak =
    val ways = place.through.size
    val lock =
      if decider.book.subjects.contains(place.category) then Left(NoLock.IsSubject)
      else if place.subjects == 1 then Left(NoLock.OneSubject)
      else
        val told = s"${ways.toString} ways lead through it to categories " +
          s"foreign to ${place.subjects.toString} subjects"
        val lock: Mark.Lock = Mark.Lock(decider.facts.graph.name(place.category), told)
        val ends = ended(decider.withEntry(Entry.OfMark(lock)), walks, place.through.map(_.way))
        if ends == 0 then Left(NoLock.EndsNone) else Right(OfferedLock(lock, ends))
    Leak(place.category, ways, place.subjects, place.example, lock)

  /** How many of the pairs that `ways` join are reached no more by what `decider` decides. */
  private def ended(decider: Decider, walks: Walks, ways: Vector[Way]): Int =
    val graph = decider.facts.graph
    val every = LinkSet.all(graph.links)
    ways
      .groupMap(_.subject)(_.links)
      .map { (subject, of) =>
        val walked = walks.walk(subject, every - decider.topic(subject).stopped)
        of.flatMap(_.lastOption).count(last => !walked.reaches(graph.child(last)))
      }
      .sum
