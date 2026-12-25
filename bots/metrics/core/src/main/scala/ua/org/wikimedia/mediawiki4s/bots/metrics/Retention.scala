package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Instant, LocalDate, ZoneId}

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.SafeError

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
  * is not shown. In none of the two are the editors of whom it is not known whether they are new,
  * `newnessUnknown` of them, and those `typed` as a number, new ones or not, since nobody can be
  * looked for without a name.
  */
final case class Cohort(
    activity: Activity,
    newEditors: CohortGroup,
    returning: CohortGroup,
    smallGroup: Int,
    newnessUnknown: Int,
    typed: Long
)

/** The cohorts of a report. `failed` are the activities that could not be counted or followed, each
  * with why, and `nobody` the counts of those that have no editor by name. `open` has the ids of
  * the activities that were not over when they, or an answer used for them, were read, and `apart`
  * the counts made for the cohorts alone, whose notes stand nowhere else.
  */
final case class Cohorts(
    followed: Vector[Cohort],
    failed: Vector[(Activity, String)],
    nobody: Vector[ActivityCount],
    open: Set[String],
    apart: Vector[ActivityCount]
)

object Cohorts:
  val Nobody: Cohorts =
    Cohorts(Vector.empty, Vector.empty, Vector.empty, Set.empty, Vector.empty)

/** `wiki` could not be asked about somebody's edits, because of `error`. It may be the wiki of any
  * row of the register, so whoever is told needs its id.
  */
final class NotAnswering(val wiki: String, val error: Throwable)
    extends RuntimeException(s"$wiki did not answer", error)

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
    * smaller than `smallGroup`. Fails with [[NotAnswering]] when a wiki cannot be asked.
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
    def edited(name: String, period: Period)(wiki: String) =
      try reads(wiki).editedIn(name, period)
      catch case NonFatal(e) => throw NotAnswering(wiki, e)
    def group(names: Set[String]) =
      def kept(months: Int) =
        val period = window(activity.end, months, zone)
        if period.isOverBy(now) then
          Kept.Of(
            names.toVector.sorted.count(name => places.exists(edited(name, period)))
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
      count.newnessUnknown.size,
      count.typed.getOrElse(Metric.Editors, 0L)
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

  /** How what is done for the activity's cohort alone is told. */
  private[metrics] def said(activity: Activity): String = s"${activity.id}, for its retention"

/** Follows the cohorts of a run that began at `now`, one after another, over all the wikis of the
  * register. `answers` gives the kept answers anew for each cohort, so that the age of those of one
  * that fails is not told.
  */
private[metrics] final class Following(
    register: Register,
    rules: RuleBook,
    answers: () => CachedReads,
    zone: ZoneId,
    now: Instant,
    tell: String => Unit
):
  private val wikis = register.activities.flatMap(_.sources).map(_.wiki)

  /** The cohorts of the activities in `counts`, those `apart` counted for their cohort alone, and
    * when the oldest answer used to follow them was read. `open` are the ids of those not over.
    */
  def follow(
      counts: Vector[ActivityCount],
      uncounted: Vector[(Activity, String)],
      apart: Set[Activity],
      open: Set[String]
  ): (Cohorts, Option[Instant]) =
    val (named, nobody) = counts.partition(_.editors.nonEmpty)
    val (failed, followed) = named.partitionMap(one)
    val cohorts = Cohorts(
      followed.map((cohort, _) => cohort),
      uncounted ++ failed,
      nobody,
      open,
      counts.filter(count => apart(count.activity))
    )
    (cohorts, followed.flatMap((_, oldest) => oldest).minOption)

  /** A cohort with the age of its oldest answer, or its activity and why it cannot be followed. */
  private def one(
      count: ActivityCount
  ): Either[(Activity, String), (Cohort, Option[Instant])] =
    val activity = count.activity
    val smallGroup = rules.of(activity).smallGroup
    try
      val reads = answers()
      Retention
        .asking(count, smallGroup, zone, now)
        .foreach(what => tell(s"${Retention.said(activity)}: $what"))
      Right(Retention.follow(count, smallGroup, wikis, reads, zone, now) -> reads.oldestRead)
    catch
      case failure: NotAnswering =>
        val why = s"on ${failure.wiki}: ${SafeError.describe(failure.error)}"
        tell(s"${Retention.said(activity)}: not counted: $why")
        Left(activity -> why)
