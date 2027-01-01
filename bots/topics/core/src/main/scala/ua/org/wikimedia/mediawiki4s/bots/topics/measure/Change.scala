package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.SplittableRandom

/** The ends of a 90% interval. */
final case class Interval(low: Double, high: Double)

/** How much a number of the topics changes.
  *
  * @param mean
  *   the mean over the topics
  * @param interval
  *   where the mean lies in 90% of the draws, `None` when too few topics are there to draw from
  */
final case class Change(mean: Double, interval: Option[Interval]):

  /** Whether the mean is lower by [[Change.Least]] or more, and the whole interval below 0. */
  def falls: Boolean =
    Limit.isReached(-mean, Change.Least) && interval.exists(ends => Limit.isOver(-ends.high, 0))

  /** Whether the mean is higher by [[Change.Least]] or more, and the whole interval above 0. */
  def rises: Boolean =
    Limit.isReached(mean, Change.Least) && interval.exists(ends => Limit.isOver(ends.low, 0))

object Change:

  /** The fewest topics that have an interval. */
  private[measure] val Fewest = 5

  /** A smaller change of the mean decides nothing, however sure it is. */
  private val Least = 0.002

  /** How often as many topics as there are are drawn, one of them more than once or not at all. */
  private val Draws = 4000

  /** How many of the draws' means lie below the interval, and as many above it: 5%. */
  private val Tail = Draws / 20

  // The same draws for every number and on every machine.
  private val Seed = 20261224L

  /** The change of which each topic has one of `changes`, `None` without topics. */
  def of(changes: Vector[Double]): Option[Change] =
    Option.when(changes.nonEmpty) {
      Change(mean(changes), Option.when(changes.sizeIs >= Fewest)(interval(changes)))
    }

  private def mean(values: Vector[Double]): Double = values.sum / values.size

  private def interval(changes: Vector[Double]): Interval =
    val random = SplittableRandom(Seed)
    val means = Vector
      .fill(Draws)(mean(changes.map(_ => changes(random.nextInt(changes.size)))))
      .sorted
    Interval(means(Tail), means(Draws - 1 - Tail))
