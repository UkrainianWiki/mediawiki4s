package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** One topic that a judge judges, by the two rulebooks.
  *
  * @param judgedBoth
  *   whether that judge judges a certain article at least on both sides
  */
private[measure] final case class Compared(
    title: String,
    local: Boolean,
    before: Voted,
    after: Voted,
    judgedBoth: Boolean,
    wrongBefore: Int,
    wrongAfter: Int
):

  def change(of: Voted => Double): Double = of(after) - of(before)

  /** The change of right, `None` when on one side no certain article is judged, for then right is 0
    * and says nothing.
    */
  def right: Option[Double] = Option.when(judgedBoth)(change(_.right))

  def score: Double = change(_.score)

  /** How far right or the score falls, whichever falls more: below 0 when one does. */
  def fall: Double = right.fold(score)(_.min(score))

/** What differs between the numbers of two rulebooks with the same topics. The general topics that
  * the joined judges judge are what an entry is judged by; they cannot judge the local ones, of
  * which other wikis have too little and Wikidata says only what is in.
  */
private[measure] final class Comparison(val before: Scores, val after: Scores):

  private val topics = before.perTopic.zip(after.perTopic)

  require(
    before.perTopic.size == after.perTopic.size &&
      topics.forall((was, is) =>
        was.topic == is.topic && was.voted.isDefined == is.voted.isDefined
      ),
    "the scores are of other topics, or the judges judge others"
  )

  /** The topics that the judge judges who says `by` and judges `count` of the certain articles. */
  private def judged(
      by: TopicScore => Option[Voted],
      count: TopicScore => Int
  ): Vector[Compared] =
    for
      (was, is) <- topics
      votedBefore <- by(was)
      votedAfter <- by(is)
    yield Compared(
      is.title,
      is.local,
      votedBefore,
      votedAfter,
      count(was) > 0 && count(is) > 0,
      was.wrong,
      is.wrong
    )

  /** The judged topics in the book's order. */
  val (local, general) = judged(_.voted, _.judged).partition(_.local)

  /** The general topics by each of the two judges alone, empty unless both judge some: one that is
    * the only judge says what the joined ones say.
    */
  val (byWikidata, byWikis) =
    val wikidata = judged(_.wikidata, _.judgedByWikidata).filterNot(_.local)
    val wikis = judged(_.wikis, _.judgedByWikis).filterNot(_.local)
    if wikidata.isEmpty || wikis.isEmpty then (Vector.empty[Compared], Vector.empty[Compared])
    else (wikidata, wikis)

  /** How many topics, judged or not, have another number of any kind. */
  val changed: Int = topics.count((was, is) => was != is)

  def change(of: Voted => Double): Option[Change] = Change.of(general.map(_.change(of)))

  val right: Option[Change] = Change.of(general.flatMap(_.right))
  val score: Option[Change] = change(_.score)
  val wrongCertain: Option[Change] = change(_.wrongCertain)

  /** The general topic whose right or score falls the most, when that is over the limit: to be
    * looked at, for the trees may differ without a fault.
    */
  def harmed: Option[Compared] =
    general.minByOption(_.fall).filter(topic => Limit.isOver(-topic.fall, Comparison.TopicLimit))

  /** The one that loses the most of the articles that belong, when that is over the limit. */
  def cut: Option[Compared] =
    general
      .minByOption(_.change(_.kept))
      .filter(topic => Limit.isOver(-topic.change(_.kept), Comparison.TopicLimit))

  /** The one whose certain articles come to hold the most that are clearly wrong, when that is over
    * the limit.
    */
  def spoiled: Option[Compared] =
    general
      .maxByOption(_.change(_.wrongCertain))
      .filter(topic => Limit.isOver(topic.change(_.wrongCertain), Comparison.TopicLimit))

  /** The mean change of the score over the even and over the odd ones of the general topics. */
  private def halves: Vector[Double] =
    val (even, odd) =
      general.map(_.score).zipWithIndex.partition((_, at) => at % Comparison.Halves == 0)
    Vector(even, odd).map(half => half.map((change, _) => change).sum / half.size.max(1))

  /** Whether the score rises on one half of the topics and falls on the other. */
  def helpsOneHalf: Boolean =
    halves.exists(Limit.isOver(_, Comparison.HalfStep)) &&
      halves.exists(change => Limit.isOver(-change, Comparison.HalfStep))

  /** The certain reach's changes: from the root, and from the main subjects when there are any. */
  val reachCertain: Vector[Double] = reach(_.reachCertain)

  /** What the possible reach loses, from the root or from the main subjects, whichever is more. */
  val reachLost: Double = reach(_.reachPossible).map(-_).max

  /** What is lost of the articles that belong; 0 without a judge. */
  val keptLost: Double = change(_.kept).fold(0.0)(-_.mean)

  /** The change of the possible overlap: of the share of all articles that two subjects or more
    * hold, so that it weighs an article as the reach does.
    */
  val overlapPossible: Double = after.overlapPossible.ofAll - before.overlapPossible.ofAll

  val settled: Double = after.settled - before.settled

  private def reach(of: Scores => Reach): Vector[Double] =
    val subjects = of(before).subjects.zip(of(after).subjects).map((was, is) => is - was)
    (of(after).root - of(before).root) +: subjects.toVector

  /** The loops that are not a part of one that was there. */
  def newLoops: Vector[Vector[String]] =
    val held = before.loops.map(_.toSet)
    after.loops.filterNot(loop => held.exists(old => loop.forall(old)))

  /** The subjects that did not lie inside another. */
  def newInside: Vector[Inside] = after.inside.diff(before.inside)

  /** Those that did and are no finding any more. */
  def settledInside: Vector[Inside] = before.inside.diff(after.inside)

  /** The pairs over followed links that come above their ceiling, or that were and share over a
    * point more, each with what it shared before.
    */
  def newPairs: Vector[(PairOverlap, Option[Double])] =
    val held = before.overlapCertain.pairs.map(pair => Comparison.ends(pair) -> pair).toMap
    after.overlapCertain.above
      .map(pair => pair -> held.get(Comparison.ends(pair)))
      .filter { (pair, was) =>
        was.forall(old => !old.above || Limit.isOver(pair.share - old.share, Comparison.Point))
      }
      .map((pair, was) => pair -> was.map(_.share))

private[measure] object Comparison:

  /** A gain of reach or overlap that is not larger is none: a hundredth of a point. */
  val Step: Double = 0.0001

  /** The least share of the links that an entry must settle to be of use for that alone. */
  val SettledStep: Double = 0.001

  /** What one general topic may lose of a number of the judges, whatever the others gain. */
  private val TopicLimit = 0.05

  /** A pair above its ceiling may come to share this much more. */
  private val Point = 0.01

  /** A change of the score on half of the topics that is not larger is none. */
  private val HalfStep = 0.002

  /** The topics are taken in turn by so many halves. */
  private val Halves = 2

  def ends(pair: PairOverlap): Set[CategoryNode] = Set(pair.a, pair.b)
