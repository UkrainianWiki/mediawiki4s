package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.{ActivityCount, Bound, YearCount}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Metric

/** What stands beside a figure that is not a plain count, or beside an activity; `id` is its name
  * in the data.
  */
enum Mark(val id: String):

  /** The figure lacks an activity or a part of one. */
  case Incomplete extends Mark("incomplete")

  /** Something that may be of the figure has still to be counted, in a run that goes on, or nothing
    * is missing but what has. It stands beside [[Incomplete]], and never beside an activity or in a
    * report that was written.
    */
  case Waiting extends Mark("waiting")

  /** The figure may still change, as an activity has not begun or was not over. */
  case SoFar extends Mark("so-far")
  case AtLeast extends Mark("at-least")
  case AtMost extends Mark("at-most")

  /** One of the year's notes changes how the figure is to be read. */
  case SeeNotes extends Mark("see-notes")

/** Which marks a figure or an activity has: the same in every file of the report. */
private[metrics] object Marks:

  /** The marks of the figures `metrics` of some programmes, or of the year without any given;
    * `bound` is that of the figure, when it is known.
    */
  def of(
      year: YearCount,
      programmes: Option[Set[String]],
      metrics: Set[Metric],
      bound: Option[Bound]
  ): Vector[Mark] = marks(year, programmes, metrics, bound, year.doubtful(programmes))

  /** The marks of a figure of all that a programme has ([[InAll]]). */
  def inAll(
      year: YearCount,
      programme: String,
      metrics: Set[Metric],
      bound: Option[Bound]
  ): Vector[Mark] =
    marks(year, Some(Set(programme)), metrics, bound, year.doubtfulInAll(programme))

  private def marks(
      year: YearCount,
      programmes: Option[Set[String]],
      metrics: Set[Metric],
      bound: Option[Bound],
      doubtful: Set[Metric]
  ): Vector[Mark] =
    Vector(
      Option.when(year.isIncomplete(programmes, metrics))(Mark.Incomplete),
      Option.when(year.isWaiting(programmes, metrics))(Mark.Waiting),
      Option.when(year.isOpen(programmes))(Mark.SoFar),
      bound.map {
        case Bound.AtLeast => Mark.AtLeast
        case Bound.AtMost  => Mark.AtMost
      },
      Option.when(doubtful.exists(metrics))(Mark.SeeNotes)
    ).flatten

  /** The marks of an activity that was counted. */
  def ofActivity(counted: Counted, count: ActivityCount): Vector[Mark] =
    ofActivity(count, counted.isNotFinal(count))

  /** The same, by whether its figures may still change. */
  def ofActivity(count: ActivityCount, isNotFinal: Boolean): Vector[Mark] =
    Vector(
      Option.when(count.pictured.first.isEmpty || count.notProofread)(Mark.Incomplete),
      Option.when(isNotFinal)(Mark.SoFar)
    ).flatten
