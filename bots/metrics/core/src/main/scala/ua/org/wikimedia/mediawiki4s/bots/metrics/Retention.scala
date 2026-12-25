package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Instant, LocalDate, ZoneId}

/** How many of a group edited in a window: not told of one that was not over when the run began, so
  * that no figure depends on the day of the run.
  */
enum Kept:
  case NotYet
  case Of(n: Int)

/** The new, or the returning, editors of an activity: how many they are and, by the months after
  * it, how many of them edited. A group that is too small to be shown has no windows.
  */
final case class CohortGroup(people: Int, windows: Vector[(Int, Kept)])

/** The editors of a whole activity, followed after it. A group with fewer people than `smallGroup`
  * is not shown. `inNeither` is how many editors are in none of the two, as it is not known whether
  * they are new.
  */
final case class Cohort(
    activity: Activity,
    newEditors: CohortGroup,
    returning: CohortGroup,
    smallGroup: Int,
    inNeither: Long
)

/** The cohorts of a report. `failed` are the activities that could not be counted or followed, each
  * with why, and `nobody` the counts of those that have no editor by name. `open` has the ids of
  * the activities that were not over when they, or an answer used for them, were read.
  */
final case class Cohorts(
    followed: Vector[Cohort],
    failed: Vector[(Activity, String)],
    nobody: Vector[ActivityCount],
    open: Set[String]
)

object Cohorts:
  val Nobody: Cohorts = Cohorts(Vector.empty, Vector.empty, Vector.empty, Set.empty)

/** Who of an activity's editors still edits, months after it. */
object Retention:

  /** The months after an activity's last day at which its windows begin. */
  val Months: Vector[Int] = Vector(1, 3, 6, 12)

  private val WindowDays = 30L

  /** The least size of a group that hides none, not even an empty one. */
  private val HidesNone = 1

  /** The 30 days that begin `months` calendar months after `end`, as they begin and end in `zone`.
    */
  def window(end: LocalDate, months: Int, zone: ZoneId): Period =
    val first = end.plusMonths(months)
    def at(day: LocalDate) = day.atStartOfDay(zone).toInstant
    Period(at(first), at(first.plusDays(WindowDays)))

  /** The activities whose cohorts a report of `year` has, each whole: those whose last day is in it
    * or in the year before, whose later windows have only now closed.
    */
  private[metrics] def cohorts(register: Register, year: Int): Vector[Activity] =
    val years = Set(year - 1, year)
    register.activities.filter(activity => activity.cohort && years(activity.end.getYear))

  /** How many of the editors of `count` edited in each window that was over at `now`. An edit on
    * any of `wikis` or of the activity's own will do: the own ones are asked first, and no more
    * once one has an edit. Nobody is asked about for a window that was not over, nor in a group
    * smaller than `smallGroup`.
    */
  def follow(
      count: ActivityCount,
      smallGroup: Int,
      wikis: Vector[String],
      reads: Wikis,
      zone: ZoneId,
      now: Instant
  ): Cohort =
    val activity = count.activity
    val places = (activity.wikis ++ activity.sources.map(_.wiki) ++ wikis)
      .filter(_.nonEmpty)
      .distinct
    def group(names: Set[String]) =
      def kept(months: Int) =
        val period = window(activity.end, months, zone)
        if period.isOverBy(now) then
          Kept.Of(
            names.toVector.sorted.count(name => places.exists(reads(_).editedIn(name, period)))
          )
        else Kept.NotYet
      val windows =
        if isSmall(names.size, smallGroup) then Vector.empty
        else Months.map(months => months -> kept(months))
      CohortGroup(names.size, windows)
    Cohort(
      activity,
      group(count.newEditors),
      group(returning(count)),
      smallGroup,
      count.newnessUnknown.size + count.typed.getOrElse(Metric.Editors, 0L)
    )

  private[metrics] def isSmall(people: Int, smallGroup: Int): Boolean =
    people < smallGroup && smallGroup > HidesNone

  /** The editors known not to be new. */
  private def returning(count: ActivityCount): Set[String] =
    count.editors -- count.newEditors -- count.newnessUnknown

  /** What a run is about to ask, to tell before it does; nothing when it asks nothing. */
  private[metrics] def asking(
      count: ActivityCount,
      smallGroup: Int,
      zone: ZoneId,
      now: Instant
  ): Option[String] =
    val people = Vector(count.newEditors, returning(count))
      .map(_.size)
      .filterNot(isSmall(_, smallGroup))
      .sum
    val over = Months.count(months => window(count.activity.end, months, zone).isOverBy(now))
    Option.when(people > 0 && over > 0)(
      s"asking about later edits. Editors: ${people.toString}, windows over: ${over.toString} of " +
        Months.size.toString
    )
