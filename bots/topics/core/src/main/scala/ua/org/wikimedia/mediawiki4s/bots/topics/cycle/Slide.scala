package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What the judges say of a category's own articles, for one topic.
  *
  * @param belong
  *   how many belong to the topic
  * @param differ
  *   of how many the wikis differ: they neither belong nor are clearly wrong
  * @param wrong
  *   how many are clearly wrong
  */
final case class Tally(category: CategoryNode, belong: Int, differ: Int, wrong: Int):

  /** How many are judged. */
  def judged: Int = belong + differ + wrong

/** How the link is found by which a way leaves its topic: the first at which two things hold. The
  * share of what belongs says where the topic is left, the wrong articles say where the harm
  * begins.
  *
  * '''Where the topic is left.''' A way seldom leaves its topic at once: the share of a category's
  * own articles that belongs falls step by step, and the first category that is wholly wrong lies
  * well below the place where a person would cut. So the falls from each category to the next are
  * compared, all of them, and the steepest is taken, or the earliest above it that is nearly as
  * steep: at least [[asSteep]] of it. The measure is the way's own, so a topic that is judged well
  * and one that is judged badly are read alike.
  *
  * '''Where the harm begins.''' The share may fall only because the wikis differ, which is no
  * fault. So from that fall on the mark moves down to the first category of which more is wrong
  * than belongs ([[foreign]]). A place that is foreign and lies below a fall therefore always has a
  * mark on its way.
  *
  * Few articles make a share that is mostly chance. A category with fewer than [[fewest]] judged
  * articles is told but has no share: the next one is compared with the last above it that has
  * enough. Of the others a fall counts only as far as it is larger than its standard error, each
  * share being taken with one more article that belongs and one more that does not, so that three
  * of three is not taken for certain. Beside the two constants, then, one standard error and one
  * added article each way take part in where the mark stands.
  *
  * A topic whose own category has too few judged articles starts as wholly belonging to itself.
  */
private[cycle] final case class Slide(fewest: Int, asSteep: Double):

  /** Whether more of the category's own articles are clearly wrong than belong, and enough are the
    * one or the other: a place that the way should not have come to. Those of which the wikis
    * differ say nothing, however many they are.
    */
  def foreign(tally: Tally): Boolean = isJudged(tally) && tally.wrong > tally.belong

  /** Whether enough of the category's own articles belong or are clearly wrong. */
  def isJudged(tally: Tally): Boolean = tally.belong + tally.wrong >= fewest

  /** The place in `way`, which starts with the topic, of the category that the marked link leads
    * to; `None` when the share falls nowhere beyond its error, or when no category from the fall on
    * is foreign.
    */
  def mark(way: Vector[Tally]): Option[Int] =
    left(way).map(way.indexWhere(foreign, _)).filter(_ >= 0)

  /** The place of the category into which the share falls steeply. */
  private def left(way: Vector[Tally]): Option[Int] =
    val shares = way.zipWithIndex.collect {
      case (tally, at) if tally.judged >= fewest => at -> Share.of(tally)
    }
    val from =
      if shares.headOption.exists((at, _) => at == 0) then shares else Share.topic +: shares
    val falls = from.zip(from.drop(1)).map { case ((_, above), (at, below)) =>
      at -> above.fall(below)
    }
    falls.map((_, fall) => fall).maxOption.filter(_ > 0).flatMap { steepest =>
      falls.collectFirst { case (at, fall) if fall >= asSteep * steepest => at }
    }

private[cycle] object Slide:

  /** Of fewer judged articles than this one alone moves the share by more than 20 points. */
  private val Fewest = 5

  /** Half: of two falls the later one is only taken when it is more than twice as steep. */
  private val AsSteep = 0.5

  val Usual: Slide = Slide(Fewest, AsSteep)

/** The share of a category's judged articles that belongs, and how uncertain it is: the square of
  * its standard error.
  */
private final case class Share(belong: Double, uncertain: Double):

  /** How much lower `below` is, beyond their standard error. */
  def fall(below: Share): Double =
    belong - below.belong - math.sqrt(uncertain + below.uncertain)

private object Share:

  // One article more that belongs, and one that does not.
  private val Added = 1
  private val AddedJudged = 2 * Added

  /** The topic's own share, at the start of the way. */
  val topic: (Int, Share) = 0 -> Share(1.0, 0.0)

  def of(tally: Tally): Share =
    val judged = (tally.judged + AddedJudged).toDouble
    val share = (tally.belong + Added) / judged
    Share(share, share * (1 - share) / judged)
