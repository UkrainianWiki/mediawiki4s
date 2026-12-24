package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.SplittableRandom

/** How much a number of the topics changes.
  *
  * @param mean
  *   the mean over the topics
  * @param low
  *   the lower end of its 90% interval, and `high` the upper one
  */
final case class Change(mean: Double, low: Double, high: Double):

  /** Whether the whole interval lies below 0. */
  def falls: Boolean = high < 0

object Change:

  /** How often as many topics as there are are drawn, one of them more than once or not at all. */
  private val Draws = 4000

  /** How many of the draws' means lie below the interval, and as many above it: 5%. */
  private val Tail = Draws / 20

  // The same draws for every number and on every machine.
  private val Seed = 20261224L

  /** The change of which each topic has one of `changes`, `None` without topics. */
  def of(changes: Vector[Double]): Option[Change] =
    Option.when(changes.nonEmpty) {
      val random = SplittableRandom(Seed)
      def mean(values: IterableOnce[Double]): Double = values.iterator.sum / changes.size
      val means = Vector
        .fill(Draws)(mean(Iterator.fill(changes.size)(changes(random.nextInt(changes.size)))))
        .sorted
      Change(mean(changes), means(Tail), means(Draws - 1 - Tail))
    }
