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

/** How the link is found by which a way leaves its topic.
  *
  * A way seldom leaves its topic at once: the share of a category's own articles that belongs falls
  * step by step, and the first category that is wholly wrong lies well below the place where a
  * person would cut. So the falls from each category to the next are compared, and the mark stands
  * on the steepest, or on the earliest above it that is nearly as steep: at least [[asSteep]] of
  * it. The measure is the way's own, so a topic that is judged well and one that is judged badly
  * are read alike.
  *
  * Few articles make a share that is mostly chance. A category with fewer than [[fewest]] judged
  * articles is told but takes no part: the next one is compared with the last above it that has
  * enough, and the mark stands on the link into the category where the fall is seen. Of the others
  * a fall counts only as far as it is larger than its standard error, each share being taken with
  * one more article that belongs and one more that does not, so that three of three is not taken
  * for certain.
  *
  * The mark stands only on a link into a category of which more is wrong than belongs
  * ([[foreign]]): any other is the topic's, however far the share falls there, since it may fall
  * only because the wikis differ.
  *
  * A topic whose own category has too few judged articles starts as wholly belonging to itself.
  */
private[cycle] final case class Slide(fewest: Int, asSteep: Double):

  /** Whether more of the category's own articles are clearly wrong than belong, by enough of them:
    * a place that the way should not have come to.
    */
  def foreign(tally: Tally): Boolean = tally.judged >= fewest && tally.wrong > tally.belong

  /** The place in `way`, which starts with the topic, of the category that the marked link leads
    * to; `None` when the share falls nowhere.
    */
  def mark(way: Vector[Tally]): Option[Int] =
    val shares = way.zipWithIndex.collect {
      case (tally, at) if tally.judged >= fewest => at -> Share.of(tally)
    }
    val from =
      if shares.headOption.exists((at, _) => at == 0) then shares else Share.topic +: shares
    val falls = from
      .zip(from.drop(1))
      .map { case ((_, above), (at, below)) =>
        at -> above.fall(below)
      }
      .filter((at, _) => foreign(way(at)))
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
