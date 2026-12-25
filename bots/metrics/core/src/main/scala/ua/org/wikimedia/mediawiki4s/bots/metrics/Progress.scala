package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

/** The stages of a run, in the order it has them; a run leaves out those it has no work for. */
enum RunStage(val id: String):

  /** The edit history files that the folder lacks are downloaded, before any wiki is asked. */
  case Download extends RunStage("download")

  /** The lists of the activities whose edits come from the files are read. */
  case Lists extends RunStage("lists")

  /** The edit history files are read. */
  case History extends RunStage("history")

  /** Each activity is counted; without the files its lists are read here too. */
  case Counting extends RunStage("counting")

  /** The editors of the cohorts are followed. */
  case Later extends RunStage("later")

  case Writing extends RunStage("writing")

/** What is done for an activity, in the order it is begun. */
enum ActivityStep(val id: String):

  /** The rows' categories, templates and pages are read. */
  case Lists extends ActivityStep("lists")

  /** The files of the categories are read, with who uploaded and who made them. */
  case Files extends ActivityStep("files")

  /** When the articles were begun, and by whom. */
  case Beginnings extends ActivityStep("beginnings")

  /** The edits of the articles. */
  case Edits extends ActivityStep("edits")

  /** The edits with a hashtag. */
  case Tagged extends ActivityStep("tagged")

  /** The accounts: whether they are new, and whether they are bots. */
  case Accounts extends ActivityStep("accounts")

enum StepState:
  case Waiting, Doing, Done

/** How far a step of an activity is: `done` of the `of` things there are, `None` while nobody knows
  * how many. The things are pages, files or articles; for the accounts they are the questions about
  * them.
  */
final case class StepAt(step: ActivityStep, done: Int, of: Option[Int], state: StepState)

/** Is told how far the long reads of a wiki are, on the thread that reads. */
trait ReadProgress:

  /** There are about `total` things to read for `step`. */
  def about(step: ActivityStep, total: Int): Unit

  /** So many more `things` of `step` are read. */
  def more(step: ActivityStep, things: Int): Unit

/** Lets what is told often through once a second, by `now`. */
private[metrics] final class OnceASecond(now: () => Instant):
  import OnceASecond.Pause

  private val last = AtomicReference(Option.empty[Instant])

  /** Does `tell` when nothing was told for a second. */
  def maybe(tell: => Unit): Unit =
    val at = now()
    val before = last.get
    val due = before.forall(earlier => !at.isBefore(earlier.plus(Pause)))
    if due && last.compareAndSet(before, Some(at)) then tell

  /** Does `tell` whenever the last was. */
  def always(tell: => Unit): Unit =
    last.set(Some(now()))
    tell

private object OnceASecond:
  private val Pause = Duration.ofSeconds(1)

/** Counts how far each step of an activity is, those `needed` and any other that is done, and gives
  * them all to `tell`: when a step begins, and within one at most once a second. A step may be done
  * several times, for one row after another: what it has to do then adds up.
  */
private[metrics] final class StepCounter private (
    needed: Set[ActivityStep],
    now: () => Instant,
    tell: Vector[StepAt] => Unit
) extends ReadProgress:
  import StepCounter.*

  private val pace = OnceASecond(now)
  private val steps = AtomicReference(needed.map(_ -> Count.None).toMap)

  /** What `act` gives, done as `step`, for which there are `of` things to do. */
  def doing[A](step: ActivityStep, of: Option[Int])(act: => A): A =
    steps.updateAndGet { all =>
      val base = all.getOrElse(step, Count.None).done
      all.updated(step, Count(base, base, of.map(base + _), StepState.Doing))
    }: Unit
    pace.always(told())
    val result = act
    steps.updateAndGet(
      _.updatedWith(step)(
        _.map(count => count.copy(done = count.total.getOrElse(count.done), state = StepState.Done))
      )
    ): Unit
    result

  def about(step: ActivityStep, total: Int): Unit =
    during(step)(count => count.copy(of = Some(count.base + total)))

  def more(step: ActivityStep, things: Int): Unit =
    during(step)(count => count.copy(done = count.done + things))

  /** So many `things` of the step that is being done are done by now. */
  def reached(step: ActivityStep, things: Int): Unit =
    during(step)(count => count.copy(done = math.max(count.done, count.base + things)))

  /** So many `answers` of a read, by its `method`, were kept from before. */
  def kept(method: String, answers: Int): Unit =
    ByMethod.get(method).foreach(more(_, answers))

  /** Changes `step`, when it is the one being done. */
  private def during(step: ActivityStep)(to: Count => Count): Unit =
    if steps.get.get(step).exists(_.state == StepState.Doing) then
      steps.updateAndGet(_.updatedWith(step)(_.map(to))): Unit
      pace.maybe(told())

  private def told(): Unit =
    val all = steps.get
    tell(
      for
        step <- ActivityStep.values.toVector
        count <- all.get(step)
      yield StepAt(step, count.done, count.total, count.state)
    )

private[metrics] object StepCounter:

  /** One for `activity`, by the steps that its rows need. */
  def apply(
      activity: Activity,
      now: () => Instant,
      tell: Vector[StepAt] => Unit
  ): StepCounter = new StepCounter(neededBy(activity), now, tell)

  /** One that nobody listens to. */
  def silent: StepCounter = new StepCounter(Set.empty, () => Instant.EPOCH, _ => ())

  /** `base` is what earlier times of the step had done. */
  private final case class Count(base: Int, done: Int, of: Option[Int], state: StepState):
    /** Never less than is done: a total told before may be out of date. */
    def total: Option[Int] = of.map(math.max(_, done))

  private object Count:
    val None: Count = Count(0, 0, Option.empty, StepState.Waiting)

  /** The reads of [[CachedReads]] that are kept one by one, as steps. */
  private val ByMethod =
    Map("begun" -> ActivityStep.Beginnings, "edits" -> ActivityStep.Edits)

  /** The steps that the rows of `activity` need. */
  private def neededBy(activity: Activity): Set[ActivityStep] =
    val of = activity.sources.flatMap { source =>
      val articles =
        if PageKey.isCommons(source.wiki) then Vector.empty
        else Vector(ActivityStep.Beginnings, ActivityStep.Edits)
      val files =
        Option.when(PageKey.isCommons(source.wiki))(ActivityStep.Files)
      source.reading match
        case Reading.Category(_, _) =>
          Vector(ActivityStep.Lists, ActivityStep.Accounts) ++ files ++ articles
        case Reading.Template(_, _) => Vector(ActivityStep.Lists, ActivityStep.Accounts) ++ articles
        case Reading.PeopleCategory(_, _) => Vector(ActivityStep.Lists, ActivityStep.Accounts)
        case Reading.PeoplePage(_, _)     => Vector(ActivityStep.Lists, ActivityStep.Accounts)
        case Reading.Hashtag(_) => Vector(ActivityStep.Tagged, ActivityStep.Accounts) ++ articles
        case Reading.Accounts(_, _, _) => Vector(ActivityStep.Accounts)
        case Reading.Proofread(_)      => Vector(ActivityStep.Accounts)
        case Reading.Typed(_, _)       => Vector.empty
        case Reading.Wlx(_)            => Vector.empty
    }
    of.toSet
