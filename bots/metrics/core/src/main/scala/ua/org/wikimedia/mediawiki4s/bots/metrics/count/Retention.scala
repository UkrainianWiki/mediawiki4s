package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.time.{Instant, LocalDate, ZoneId}
import java.util.concurrent.atomic.AtomicInteger

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Activity,
  Metric,
  Period,
  Register,
  RuleBook
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Failure, RunEvent, RunStage}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion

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
  * looked for without a name. `ofFiles` tells what was not asked of the wikis; `None` when all was.
  */
final case class Cohort(
    activity: Activity,
    newEditors: CohortGroup,
    returning: CohortGroup,
    smallGroup: Int,
    newnessUnknown: Int,
    typed: Long,
    ofFiles: Option[FromFiles] = None
)

/** The windows for which the edit history files of `version` told who edited on a wiki, by their
  * months, for each such wiki.
  */
final case class FromFiles(version: HistoryVersion, windows: Vector[(String, Vector[Int])])

/** The cohorts of a report. `failed` are the activities that could not be counted or followed, each
  * with why, and `nobody` the counts of those that have no editor by name. `open` has the ids of
  * the activities that were not over when they, or an answer used for them, were read, and `apart`
  * the counts made for the cohorts alone, whose notes stand nowhere else.
  */
final case class Cohorts(
    followed: Vector[Cohort],
    failed: Vector[(Activity, Failure)],
    nobody: Vector[ActivityCount],
    open: Set[String],
    apart: Vector[ActivityCount]
)

object Cohorts:
  val Nobody: Cohorts =
    Cohorts(Vector.empty, Vector.empty, Vector.empty, Set.empty, Vector.empty)

/** `wiki` could not be asked about somebody's edits, because of `error`, which is a [[WikiError]],
  * a failure of the connection or a [[WikiRefused]], never a fault of the bot or of its cache. It
  * may be the wiki of any row of the register, so whoever is told needs its id.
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

  /** The wikis that the rows of `activity` name, those that tell who is new first; not one that
    * `wlx` rows alone name.
    */
  private def ownWikis(activity: Activity): Vector[String] =
    (activity.wikis ++ activity.workWikis).distinct

  /** The windows of `activity` that were over at `now`, by their months. */
  private[metrics] def over(activity: Activity, zone: ZoneId, now: Instant): Vector[(Int, Period)] =
    Months
      .map(months => months -> window(activity.end, months, zone))
      .filter((_, period) => period.isOverBy(now))

  /** The wikis that may be asked who edited in the windows of `cohorts` over at `now`. */
  private[metrics] def asked(
      cohorts: Vector[Activity],
      register: Register,
      zone: ZoneId,
      now: Instant
  ): Vector[String] =
    val everywhere = register.activities.flatMap(_.workWikis)
    cohorts.filter(over(_, zone, now).nonEmpty).flatMap(placesOf(_, everywhere)).distinct

  /** The windows over at `now` of all `cohorts`, each once. */
  private[metrics] def windows(
      cohorts: Vector[Activity],
      zone: ZoneId,
      now: Instant
  ): Vector[Period] =
    cohorts.flatMap(over(_, zone, now)).map((_, period) => period).distinct

  /** How many of the editors of `count` edited in each window that was over at `now`. An edit on
    * any of `wikis` or of the activity's own will do: the own ones are asked first, and each next
    * one only about those without an edit so far. Nobody is asked about for a window that was not
    * over, nor in a group smaller than `smallGroup`. Fails with [[NotAnswering]] when a wiki cannot
    * be asked.
    */
  def follow(
      count: ActivityCount,
      smallGroup: Int,
      wikis: Vector[String],
      reads: Wikis,
      zone: ZoneId,
      now: Instant
  ): Cohort = follow(count, smallGroup, wikis, reads, zone, now, () => ())

  /** The same, calling `lookedAt` after each window. */
  private[metrics] def follow(
      count: ActivityCount,
      smallGroup: Int,
      wikis: Vector[String],
      reads: Wikis,
      zone: ZoneId,
      now: Instant,
      lookedAt: () => Unit
  ): Cohort =
    val activity = count.activity
    val places = placesOf(activity, wikis)
    val groups = Vector(count.newEditors, returning(count))
    val people = groups.filterNot(of => isSmall(of.size, smallGroup)).flatten.toSet
    def editing(period: Period): Set[String] =
      places.foldLeft(Set.empty[String]) { (found, wiki) =>
        val rest = people -- found
        if rest.isEmpty then found
        else
          try found ++ reads(wiki).editedIn(rest, period)
          catch case e if Failure.isOfWiki(e) => throw NotAnswering(wiki, e)
      }
    val windows = over(activity, zone, now).map { (months, period) =>
      val found = editing(period)
      lookedAt()
      months -> found
    }
    val edited = windows.toMap
    def group(names: Set[String]) =
      val windows =
        if isSmall(names.size, smallGroup) then Vector.empty
        else
          Months.map(months =>
            months -> edited.get(months).fold(Kept.NotYet)(of => Kept.Of(names.count(of)))
          )
      CohortGroup(names.size, windows)
    Cohort(
      activity,
      group(count.newEditors),
      group(returning(count)),
      smallGroup,
      count.newnessUnknown.size,
      count.typed.getOrElse(Metric.Editors, 0L)
    )

  /** The wikis to look on, the activity's own first. */
  private[metrics] def placesOf(activity: Activity, wikis: Vector[String]): Vector[String] =
    (ownWikis(activity) ++ wikis).filter(_.nonEmpty).distinct

  private[metrics] def isSmall(people: Int, smallGroup: Int): Boolean =
    people < smallGroup && smallGroup > HidesNone

  /** The editors known not to be new. */
  private def returning(count: ActivityCount): Set[String] =
    count.editors -- count.newEditors -- count.newnessUnknown

  /** What a run is about to ask of the wikis, to tell before it does. */
  private[metrics] def asking(
      count: ActivityCount,
      smallGroup: Int,
      zone: ZoneId,
      now: Instant
  ): RunEvent =
    val people = Vector(count.newEditors, returning(count))
      .map(_.size)
      .filterNot(isSmall(_, smallGroup))
      .sum
    val windows = over(count.activity, zone, now).size
    RunEvent.LaterEdits(count.activity.id, people, windows, Months.size)

/** Follows the cohorts of a run that began at `now`, one after another, over all the wikis of the
  * register. `answers` gives the kept answers anew for each cohort, so that the age of those of one
  * that fails is not told; `files` are the edit history files' version and what was picked of them,
  * `None` for a run that reads none.
  */
private[metrics] final class Following(
    register: Register,
    rules: RuleBook,
    answers: () => CachedReads,
    files: Option[(HistoryVersion, Map[String, EditIndex])],
    zone: ZoneId,
    now: Instant,
    tell: RunEvent => Unit
):
  private val wikis = register.activities.flatMap(_.workWikis)

  /** The cohorts of the activities in `counts`, those `apart` counted for their cohort alone, and
    * when the oldest answer used to follow them was read. `open` are the ids of those not over.
    */
  def follow(
      counts: Vector[ActivityCount],
      uncounted: Vector[(Activity, Failure)],
      apart: Set[Activity],
      open: Set[String]
  ): (Cohorts, Option[Instant]) =
    val (named, nobody) = counts.partition(_.editors.nonEmpty)
    val windows = named.map(count => Retention.over(count.activity, zone, now).size)
    val all = windows.sum
    def looked(at: Int): Unit = tell(RunEvent.Measured(RunStage.Later, at, all))
    looked(0)
    val each =
      named.zip(windows.scanLeft(0)(_ + _)).zip(windows).map { case ((count, before), of) =>
        val done = AtomicInteger(before)
        val cohort = one(count, () => looked(done.incrementAndGet()))
        // One that failed has nothing more to look at.
        if done.getAndSet(before + of) < before + of then looked(before + of)
        cohort
      }
    val (failed, followed) = each.partitionMap(identity)
    val cohorts = Cohorts(
      followed.map((cohort, _) => cohort),
      uncounted ++ failed,
      nobody,
      open,
      counts.filter(count => apart(count.activity))
    )
    (cohorts, followed.flatMap((_, oldest) => oldest).minOption)

  /** A cohort with the age of its oldest answer, or its activity and why it cannot be followed.
    * `lookedAt` is called after each of its windows.
    */
  private def one(
      count: ActivityCount,
      lookedAt: () => Unit
  ): Either[(Activity, Failure), (Cohort, Option[Instant])] =
    val activity = count.activity
    val smallGroup = rules.of(activity).smallGroup
    try
      val kept = answers()
      // Told once, and only when the files leave something to ask.
      lazy val asking: Unit = tell(Retention.asking(count, smallGroup, zone, now))
      val live = Telling(kept, () => asking)
      val cohort = files match
        case None =>
          Retention.follow(count, smallGroup, wikis, live, zone, now, lookedAt)
        case Some((version, indexes)) =>
          val reads = HistoryReads(live, indexes, version.until)
          Retention
            .follow(count, smallGroup, wikis, reads, zone, now, lookedAt)
            .copy(ofFiles = told(activity, reads).map(FromFiles(version, _)))
      Right(cohort -> kept.oldestRead)
    catch
      case refused: ReplicaRefused => throw refused
      case NonFatal(e)             =>
        val failure = Failure.of(e)
        tell(RunEvent.CohortNotCounted(activity.id, failure.why))
        Left(activity -> failure)

  /** The windows of `activity` for which `reads` was asked and had the answer in the files, by the
    * wiki.
    */
  private def told(
      activity: Activity,
      reads: HistoryReads
  ): Option[Vector[(String, Vector[Int])]] =
    val windows = for
      wiki <- Retention.placesOf(activity, wikis)
      months = Retention
        .over(activity, zone, now)
        .collect { case (months, period) if reads.toldEditors(wiki, period) => months }
      if months.nonEmpty
    yield wiki -> months
    Option.when(windows.nonEmpty)(windows)

/** The wikis of `under`; `asking` is called before each question about who edited. */
private final class Telling(under: Wikis, asking: () => Unit) extends Wikis:
  export under.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}

  def apply(wiki: String): WikiReads = TellingWiki(under(wiki))

  private final class TellingWiki(live: WikiReads) extends WikiReads:
    export live.{editedIn as _, *}

    def editedIn(names: Set[String], period: Period): Set[String] =
      asking()
      live.editedIn(names, period)
