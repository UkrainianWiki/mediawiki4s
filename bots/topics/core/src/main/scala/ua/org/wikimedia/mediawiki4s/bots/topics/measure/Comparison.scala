package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What differs between the numbers of two rulebooks with the same topics, and how a verdict writes
  * it.
  */
private[measure] final class Comparison(before: Scores, after: Scores):

  require(
    before.perTopic.map(_.topic) == after.perTopic.map(_.topic),
    "the scores are of other topics"
  )

  /** What the vote says of each topic it judges, before and after, in the book's order. */
  private val judged: Vector[(Voted, Voted)] =
    before.perTopic.zip(after.perTopic).flatMap((was, is) => was.voted.zip(is.voted))

  val hasVote: Boolean = judged.nonEmpty

  private def changes(of: Voted => Double): Vector[Double] =
    judged.map((was, is) => of(is) - of(was))

  val right: Option[Change] = Change.of(changes(_.right))
  val score: Option[Change] = Change.of(changes(_.score))

  /** The mean change of the score over the even and over the odd topics of those judged. */
  val halves: Vector[Double] =
    val (even, odd) =
      changes(_.score).zipWithIndex.partition((_, at) => at % Comparison.Halves == 0)
    Vector(even, odd).map(half => half.map((change, _) => change).sum / half.size.max(1))

  /** Whether the score rises on one half of the topics and falls on the other. */
  def helpsOneHalf: Boolean =
    halves.exists(_ > Comparison.HalfStep) && halves.exists(_ < -Comparison.HalfStep)

  /** The certain reach's changes: from the root, and from the main subjects when there are any. */
  val reachCertain: Vector[Double] = reach(_.reachCertain)

  /** What the possible reach loses, from the root or from the main subjects, whichever is more; 0
    * when it is less than a step.
    */
  val reachLost: Double =
    reach(_.reachPossible).map(-_).filter(_ > Comparison.Step).maxOption.getOrElse(0.0)

  /** What is lost of the articles that belong; 0 without a vote. */
  val keptLost: Double = Change.of(changes(_.kept)).fold(0.0)(-_.mean)

  /** The change of the possible overlap: of the share of all articles that two subjects or more
    * hold, so that it weighs an article as the reach does.
    */
  val overlapPossible: Double =
    after.overlapPossible.ofAll - before.overlapPossible.ofAll

  private def reach(of: Scores => Reach): Vector[Double] =
    val subjects = of(before).subjects.zip(of(after).subjects).map((was, is) => is - was)
    (of(after).root - of(before).root) +: subjects.toVector

  /** The loops that are not a part of one that was there, each as text. */
  def newLoops: Vector[String] =
    val held = before.loops.map(_.toSet)
    after.loops.filterNot(loop => held.exists(old => loop.forall(old))).map { loop =>
      val more = loop.size - Comparison.MostNamed
      val rest = if more > 0 then s" and ${more.toString} more" else ""
      "a new loop: " +
        loop.take(Comparison.MostNamed).mkString(", ") + rest
    }

  /** The subjects that did not lie inside another, each as text. */
  def newInside: Vector[String] =
    after.inside.diff(before.inside).map(pair => s"${pair.inner} lies inside ${pair.outer}")

  /** The pairs over followed links that come above their ceiling, or that were and share over a
    * point more, each as text.
    */
  def newPairs: Vector[String] =
    val held = byEnds(before.overlapCertain)
    after.overlapCertain.above
      .filter { pair =>
        held.get(ends(pair)).forall(was => !was.above || pair.share - was.share > Comparison.Point)
      }
      .map { pair =>
        val was = held.get(ends(pair)).fold("")(old => s", ${percent(old.share)} before")
        s"${names(pair)} share ${percent(pair.share)}$was, and may share ${percent(pair.ceiling)}"
      }

  /** What a line that declares something changes: the pairs that were above their ceiling and are
    * no more, and those that now are.
    */
  def declared: String =
    def of(what: String, overlap: Scores => OverlapResult): Vector[String] =
      val was = overlap(before).above
      val is = overlap(after).above
      def listed(pairs: Vector[PairOverlap], others: Vector[PairOverlap], how: String) =
        val known = others.map(ends).toSet
        val moved = pairs.filterNot(pair => known(ends(pair)))
        Option.when(moved.nonEmpty) {
          val named = moved.map(pair => s"${names(pair)} (${percent(pair.share)})")
          s"$what overlap: ${named.mkString(", ")} $how"
        }
      listed(was, is, "no longer above the ceiling").toVector ++
        listed(is, was, "now above the ceiling")
    val told = of("certain", _.overlapCertain) ++ of("possible", _.overlapPossible)
    if told.isEmpty then "no pair of subjects comes under its ceiling" else told.mkString("; ")

  /** The numbers a follow entry rests on: each as it is after, and its change in points, or for the
    * vote's numbers as a part of 1 with the 90% interval.
    */
  def certain: String =
    (reachText("certain", _.reachCertain) ++ voted).mkString("; ")

  /** The numbers a stop entry rests on, written as [[certain]] writes them. */
  def possible: String =
    val overlap = points("possible overlap, of all articles", _.overlapPossible.ofAll)
    ((overlap +: reachText("possible", _.reachPossible)) ++ voted).mkString("; ")

  private def reachText(what: String, of: Scores => Reach): Vector[String] =
    points(s"$what reach from the root", of(_).root) +:
      Option
        .when(of(before).subjects.isDefined && of(after).subjects.isDefined) {
          points("from the main subjects", scores => of(scores).subjects.getOrElse(0.0))
        }
        .toVector

  private def voted: Vector[String] =
    def text(name: String, of: Voted => Double): Option[String] =
      for
        is <- Voted.mean(judged.map((_, topic) => topic))
        change <- Change.of(changes(of))
      yield
        val interval = s"${signed(change.low)} to ${signed(change.high)}"
        s"$name ${number("%.3f", of(is))} (${signed(change.mean)}, $interval)"
    val told = Vector(
      text("right", _.right),
      text("found", _.found),
      text("score", _.score),
      text("kept", _.kept)
    ).flatten
    if told.isEmpty then Vector("no vote") else told

  private def points(name: String, of: Scores => Double): String =
    val change = Comparison.signed("%+.2f", (of(after) - of(before)) * Comparison.Hundred)
    s"$name ${percent(of(after))} ($change)"

  private def percent(share: Double): String = number("%.2f%%", share * Comparison.Hundred)

  private def signed(change: Double): String = Comparison.signed("%+.4f", change)

  private def number(format: String, value: Double): String =
    String.format(Locale.ROOT, format, value)

  private def ends(pair: PairOverlap): Set[CategoryNode] = Set(pair.a, pair.b)

  private def byEnds(overlap: OverlapResult): Map[Set[CategoryNode], PairOverlap] =
    overlap.pairs.map(pair => ends(pair) -> pair).toMap

  private val titles: Map[CategoryNode, String] =
    after.perTopic.map(topic => topic.topic -> topic.title).toMap

  private def names(pair: PairOverlap): String = s"${titles(pair.a)} and ${titles(pair.b)}"

private[measure] object Comparison:

  /** A change of reach or overlap that is not larger is none: a hundredth of a point. */
  val Step: Double = 0.0001

  /** A pair above its ceiling may come to share this much more. */
  private val Point = 0.01

  /** A change of the score on half of the topics that is not larger is none. */
  private val HalfStep = 0.002

  /** The topics are taken in turn by so many halves. */
  private val Halves = 2

  /** How many categories of a loop are named. */
  private val MostNamed = 10

  private val Hundred = 100

  /** `change` by `format`, which writes a sign; a change that is written as nothing has none. */
  private def signed(format: String, change: Double): String =
    val text = String.format(Locale.ROOT, format, change)
    if text.exists(digit => digit >= '1' && digit <= '9') then text else text.drop(1)
