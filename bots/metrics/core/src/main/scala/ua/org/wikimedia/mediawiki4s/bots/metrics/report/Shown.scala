package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Activity, Metric, Programme}

/** Which figures the tables of the year's report have, and what is worked out for them alone: the
  * same in `report.wiki` and in `report.json`.
  */
private[metrics] object Shown:

  val OfPeople: Vector[Metric] = Metric.inOrder(People.Metrics)

  private val OnlyTyped: Vector[Metric] = Vector(Metric.Organisers, Metric.Partnerships)

  private val Percent = 100

  /** The day of the year on which the count was made; `None` when that was in another year. */
  def dayOf(year: Int, today: LocalDate): Option[Int] =
    Option.when(today.getYear == year)(today.getDayOfYear)

  /** The figures of the whole year beside those of the people, also when they are not known. */
  def ofYear(year: YearCount): Vector[Metric] =
    Metric.inOrder(OnlyTyped.toSet ++ year.contentMetrics(None))

  /** A figure of the whole year, by the affiliate's method where it has one. */
  def value(year: YearCount, metric: Metric): Option[Long] =
    year.method.of(metric).orElse(year.content.get(metric))

  /** The figures of each programme: a programme may have none of what another has. */
  def ofProgrammes(year: YearCount): Vector[Metric] =
    val content = year.programmes.flatMap(row => year.contentMetrics(Some(row.programme.id)))
    OfPeople ++ Metric.inOrder(typedInSome(year).toSet ++ content)

  /** A figure of a programme. */
  def value(row: ProgrammeRow, metric: Metric): Option[Long] =
    row.figures.of(metric).orElse(row.content.get(metric))

  /** The figures of all that each programme has: those of its row, and what only a part of an
    * activity in another programme types.
    */
  def inAll(year: YearCount): Vector[Metric] =
    val of = year.programmes.map(_.inAll)
    val typed = OnlyTyped.filter(metric => of.exists(_.of(metric).nonEmpty))
    Metric.inOrder(ofProgrammes(year).toSet ++ typed ++ of.flatMap(_.content.keySet))

  /** The figures of each direction. */
  def ofDirections(year: YearCount): Vector[Metric] = OfPeople ++ typedInSome(year)

  /** The organisers and the partnerships, those that some programme has. */
  private def typedInSome(year: YearCount): Vector[Metric] =
    OnlyTyped.filter(metric => year.programmes.exists(_.figures.of(metric).nonEmpty))

  /** The programmes of a direction. */
  def programmesOf(year: YearCount, row: DirectionRow): Vector[Programme] =
    year.programmes.map(_.programme).filter(_.direction == row.direction.id)

  /** The figures that the table of the activities has: those that one of them gives. */
  def inActivities(counts: Vector[ActivityCount]): Vector[Metric] =
    Metric.inOrder(
      People.Metrics ++ counts.flatMap(count => ofRows(count).filter(count.value(_).nonEmpty))
    )

  /** What an activity's own rows may give beside the people. */
  private def ofRows(count: ActivityCount): Set[Metric] = count.metrics + Metric.Files

  /** The figures of an activity: those it has, and those its rows ask for that are not known. */
  def ofActivity(count: ActivityCount): Vector[Metric] =
    Metric
      .inOrder(People.Metrics ++ ofRows(count))
      .filter(metric => applies(count.activity, metric, count.value(metric)))

  /** Whether `metric`, whose figure is `value`, is one of the activity's: a figure that its rows do
    * not ask for is no unknown one, there is none.
    */
  def applies(activity: Activity, metric: Metric, value: Option[Long]): Boolean =
    value.nonEmpty || ActivityCount.isAsked(activity, metric)

  /** The part of `target` that was reached, in whole percents, rounded down; rounded up for a
    * figure that is at most so much, so that the share is too. `None` for a target of 0, and for a
    * figure that is not known. One too large for a `Long` is the largest.
    */
  def percent(target: Long, reached: Option[Long], bound: Option[Bound]): Option[Long] =
    val up = if bound.contains(Bound.AtMost) then target - 1 else 0L
    reached
      .filter(_ => target > 0)
      .map(n => ((BigInt(n) * Percent + up) / target).min(Long.MaxValue).toLong)

  def coefficient(of: BigDecimal): String = of.bigDecimal.stripTrailingZeros.toPlainString
