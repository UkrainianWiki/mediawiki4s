package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.time.Instant
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}
import java.util.concurrent.locks.ReentrantLock

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.ProgrammePlace
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{HistoryChoice, ListedSizes, ReadSource}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{FigureData, Mark, Report, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*

/** What a count is doing: its kind (a constant of [[StepView$ StepView]]), the history file it is
  * about and, for a download, the file's size in bytes when the site lists it.
  */
final case class StepView(kind: String, file: Option[String], size: Option[Long])

object StepView:

  /** The wikis are asked what they call their user pages, before any activity is known. */
  val UserPages: String = "user-pages"

  /** The site is asked which edit history files there are. */
  val Files: String = "files"
  val Download: String = "download"

  /** The activities are read and counted, each group of them by itself. */
  val Count: String = "count"
  val LaterEdits: String = "later-edits"

  private[ui] def of(kind: String): StepView = StepView(kind, None, None)

/** At which of the `of` rows of an activity, or of its wikis, a step is. */
final case class RowsView(at: Int, of: Int)

/** How far a step of an activity is, `step` and `state` as the engine's [[ActivityStep]] and
  * [[StepState]] have them: `done` of the `of` things there are, `None` while that is not known.
  * `rows` is there for a step of several rows until then, and `secondsLeft`, an estimate, for one
  * that takes long, once its pace is known.
  */
final case class ActivityStepView(
    step: String,
    done: Int,
    of: Option[Int],
    state: String,
    rows: Option[RowsView],
    secondsLeft: Option[Int]
)

object ActivityStepView:
  private[ui] def of(at: StepAt): ActivityStepView =
    val rows = at.rows.map(rows => RowsView(rows.at, rows.of))
    ActivityStepView(at.step.id, at.done, at.of, stateOf(at.state), rows, None)

  private[ui] def stateOf(state: StepState): String = state match
    case StepState.Waiting => "waiting"
    case StepState.Doing   => "doing"
    case StepState.Done    => "done"

/** An activity of a count, `programme` the id of its programme: how far it is (a constant of
  * [[RunActivity$ RunActivity]]) and, when it failed, why and what was at fault, `wiki` or `other`
  * as in `report.json`. `listed` is there once its lists are read, which is told only of a count
  * with the edit history files, and `figures` once it is counted, with the `marks` beside it, as
  * the report has them; they stay when the count ends without a report. `steps` are there while it
  * is being counted, and `waitsFor` is the id of the activity that has to be done before one that
  * waits, when it is known. `history` is there while one whose lists are read waits for the edit
  * history files.
  */
final case class RunActivity(
    id: String,
    name: String,
    programme: String,
    state: String,
    why: Option[String],
    failure: Option[String],
    listed: Option[ListedSizes],
    figures: Option[Vector[FigureData]],
    marks: Vector[Mark],
    steps: Vector[ActivityStepView],
    waitsFor: Option[String],
    history: Option[HistoryView]
)

/** The pass over the edit history files of `wikis` that an activity waits for: `percent` of it is
  * done, `None` before its turn comes.
  */
final case class HistoryView(wikis: Vector[String], percent: Option[Int])

object RunActivity:
  val Waiting: String = "waiting"

  /** Its lists are being read, before the edit history files are. */
  val Reading: String = "reading"

  /** It is being counted, its lists read among it when it needs no edit history files. */
  val Counting: String = "counting"
  val Listed: String = "listed"
  val Counted: String = "counted"
  val Failed: String = "failed"

  /** A person put it off: it is read once the person continues it. */
  val PutOff: String = "put-off"

  /** A person left it out of the count. */
  val Skipped: String = "skipped"

/** How much of the year a report has: `counted` of the `of` activities that had begun. */
final case class PartView(counted: Int, of: Int)

object PartView:
  private[ui] def of(report: ReportData): PartView =
    val counted = report.activities.size
    // One that had not begun has no reason.
    PartView(counted, counted + report.notCounted.count(_.why.nonEmpty))

/** The last count, at one moment. `state` and `ended`, which says how it ended, are constants of
  * [[RunView$ RunView]]; `written` tells whether its report is in the year's folder, which may lack
  * activities that failed or were skipped, and `messages` what went otherwise than asked.
  * `historyFrom` tells where its history files are from, once it reads some; the messages say so
  * too when that is a folder and not the site, as usual. `progress` tells how far a count that runs
  * has got, once its stages are known, and `step` the details of it. `programmes` tells where the
  * activities stand in the affiliate's report, and is empty for a count without the affiliate's
  * files. `waits` tells that a count goes on only once a person continues or skips the activities
  * that were put off, though others may wait behind them. `held` is there while the report of the
  * count is kept in memory, since activities were skipped and the year has a report already: how
  * much it has. `live` is there while a count runs that has a report of what is counted so far: the
  * number of that report, another one each time it is made again; `liveFailed` tells that the last
  * could not be made, for which `messages` has the reason. It names no account.
  */
final case class RunView(
    state: String,
    year: Option[Int],
    startedAt: Option[Instant],
    progress: Option[ProgressView],
    step: Option[StepView],
    activities: Vector[RunActivity],
    programmes: Vector[ProgrammePlace],
    ended: Option[String],
    written: Boolean,
    messages: Vector[String],
    waits: Boolean,
    held: Option[PartView],
    live: Option[Int],
    liveFailed: Boolean,
    historyFrom: Option[String]
)

object RunView:
  val Idle: String = "idle"
  val Counting: String = "counting"
  val Stopping: String = "stopping"
  val Writing: String = "writing"
  val Ended: String = "ended"

  val Done: String = "done"
  val Incomplete: String = "incomplete"
  val Refused: String = "refused"

  /** Decisions contradict one another, which only the wikis' answers showed, not the check. */
  val DecisionsDiffer: String = "decisions-differ"
  val NoHistory: String = "no-history"
  val NoReplicas: String = "no-replicas"
  val Stopped: String = "stopped"
  val Failed: String = "failed"

  /** Activities were skipped, and the report waits for a person to save it. */
  val Held: String = "held"

  /** Every activity was skipped, or failed beside those, so there is no report. */
  val NothingCounted: String = "nothing-counted"

  /** The view before any count. */
  val NoCount: RunView =
    RunView(
      Idle,
      None,
      None,
      None,
      None,
      Vector.empty,
      Vector.empty,
      None,
      false,
      Vector.empty,
      false,
      None,
      None,
      false,
      None
    )

/** What became of the held report that a person asked to save. */
private[ui] enum HeldSave:
  case Saved, NotWritten, NoneHeld, Busy

/** The count of one server: a value of its own, never global state. One count at a time, on a
  * thread of its own, so that it goes on whether or not a page watches it.
  *
  * @param run
  *   runs the engine with a control of its own, telling its events; an interrupt of its thread
  *   stops it
  * @param now
  *   the time, for when a count was started and how long its parts take
  */
final class Workspace(
    run: (Options, RunControl, RunEvent => Unit) => Outcome,
    now: () => Instant
):
  import Workspace.*

  // Every change of the state is made under it: the events come from several threads at once.
  private val lock = ReentrantLock()
  private val state = AtomicReference(
    State(RunView.NoCount, RunProgress.of(None), None, None, None, false, None)
  )

  // Never the same twice, so that a report of one count is not taken for one of the next.
  private val liveReports = AtomicInteger()

  // Saves go one after another, each held for as long as it takes, while the view can be read.
  private val saves = ReentrantLock()

  /** Where the count is, as of one moment. */
  def view: RunView =
    val as = state.get
    if as.running.isEmpty then as.view
    else
      as.view.copy(
        progress = as.progress.view(now()),
        activities = waiting(as, now()),
        waits = as.view.state == RunView.Counting && as.progress.waits,
        messages = as.view.messages ++ as.live.flatMap(_.problem).map(notMade),
        live = as.live.flatMap(_.report).map(_.number),
        liveFailed = as.live.exists(_.problem.nonEmpty)
      )

  /** The report of what the count that runs has so far; `None` when none runs. */
  private[ui] def live: Option[LiveReport] = state.get.live.flatMap(_.report)

  /** Whom the count that runs has counted for the activity; `None` for one not counted yet. */
  private[ui] def people(activity: String): Option[Vector[Report.Person]] =
    state.get.live.flatMap(_.people(activity))

  /** Starts a count; `false` when one runs or something is being saved. A report that was held is
    * dropped.
    */
  def start(options: Options): Boolean = locked {
    val free = state.get.running.isEmpty && !state.get.saving
    if free then
      val view = RunView.NoCount.copy(
        state = RunView.Counting,
        year = Some(options.year),
        startedAt = Some(now())
      )
      val live = LiveCount(() => liveReports.incrementAndGet(), LiveCount.onThread)
      val control = RunControl(live.add(_))
      // What it tells waits for the lock, so it finds the state that is set here.
      val thread = Thread.ofVirtual.name(CountThread).start(() => count(options, control))
      state.set(
        State(view, RunProgress.of(None), Some(thread), Some(control), Some(live), false, None)
      )
    free
  }

  /** Stops the count, which then writes no report; `false` when none runs or its report is being
    * written.
    */
  def stop(): Boolean = locked {
    state.get.view.state match
      case RunView.Counting =>
        change(_.copy(state = RunView.Stopping))
        endLive()
        state.get.running.foreach(_.interrupt())
        true
      case other => other == RunView.Stopping
  }

  /** Leaves an activity out of the count, as [[RunControl.skip]] does; `false`, as of the next
    * three, when nothing changed: also when no count runs or it is being stopped.
    */
  def skip(activity: String): Boolean = controlled(_.skip(activity))

  /** Puts an activity off until it is [[resume]]d, as [[RunControl.later]] does. */
  def later(activity: String): Boolean = controlled(_.later(activity))

  /** Lets an activity that was put off be read. */
  def resume(activity: String): Boolean = controlled(_.resume(activity))

  /** Skips every activity that is not listed or counted yet, so that the count comes to its end. */
  def finish(): Boolean = controlled(_.finish())

  /** The report of the last count, when it is held in memory until a person saves it. */
  def held: Option[ReportData] = state.get.held.map(_.report.data)

  /** Writes the held report over the year's; one that could not be written stays held. */
  private[ui] def saveHeld(): HeldSave =
    saving {
      state.get.held.fold(HeldSave.NoneHeld) { of =>
        // What an earlier try to save it said is over.
        locked(change(_.copy(messages = of.messages)))
        of.report.save(toldOfSave): Unit
        if held.isEmpty then HeldSave.Saved else HeldSave.NotWritten
      }
    }.getOrElse(HeldSave.Busy)

  /** What `act`, which changes the project's files, gives; `None`, and nothing is done, while a
    * count runs. No count starts before it has ended.
    */
  def saving[A](act: => A): Option[A] =
    saves.lock()
    try
      val before = locked {
        val now = state.get
        val free = now.running.isEmpty
        if free then state.set(now.copy(saving = true))
        Option.when(free)(now.saving)
      }
      before.map { saving =>
        try act
        // What it was, since a save may be made within another.
        finally locked(state.set(state.get.copy(saving = saving)))
      }
    finally saves.unlock()

  /** The body of the count's thread. */
  private def count(options: Options, control: RunControl): Unit =
    val differ = AtomicBoolean(false)
    val source = AtomicReference(ReadSource.Api)
    val take = told(options, Thread.currentThread)
    // How long the parts will take is told by the last count that read the same source.
    def begun(from: ReadSource): Unit =
      source.set(from)
      val last = RunTimes.read(options, from)
      locked(state.set(state.get.copy(progress = RunProgress.of(last))))
    def heard(event: RunEvent): Unit =
      event match
        case RunEvent.DecisionsDiffer(_) => differ.set(true)
        // Told before anything of the count is.
        case RunEvent.ReplicasUsed(_) => begun(ReadSource.Replicas)
        case _                        => ()
      take(event)
    val (how, why, held) =
      try
        begun(ReadSource.Api)
        val outcome = run(options, control, heard)
        if outcome == Outcome.Done then
          state.get.progress.timesToKeep.foreach(RunTimes.keep(options, source.get, _))
        val held = outcome match
          case Outcome.Held(report) => Some(report)
          case _                    => None
        val end = outcome match
          case Outcome.Refused(_) if differ.get => RunView.DecisionsDiffer
          case other                            => endOf(other)
        (end, None, held)
      catch
        case _: InterruptedException => (RunView.Stopped, None, None)
        // Of any kind: a count whose end is not told would run for ever.
        case e: Throwable => (RunView.Failed, Some(SafeError.describe(e)), None)
    locked {
      // No interrupt comes after this, as `stop` needs the lock and then finds no count.
      Thread.interrupted(): Unit
      val stopped = view.state == RunView.Stopping
      val report = held.filterNot(_ => stopped)
      val ended = state.get.view.copy(
        state = RunView.Ended,
        step = None,
        activities = state.get.view.activities.map(notCounting),
        ended = Some(if stopped then RunView.Stopped else how),
        messages = state.get.view.messages ++ why.filterNot(_ => stopped),
        held = report.map(of => PartView.of(of.data))
      )
      val kept = report.map(Kept(_, ended.messages))
      endLive()
      state.set(State(ended, RunProgress.of(None), None, None, None, false, kept))
    }

  /** Leaves nothing of the report of what was counted so far. */
  private def endLive(): Unit =
    state.get.live.foreach(_.end())
    state.set(state.get.copy(live = None))

  /** Takes an event of the count. Once it was asked to stop, any event ends it, so that it neither
    * writes nor goes on when something swallowed the interrupt. So does one of a count that is not
    * the one that runs on the thread `by` any more: a person may skip something as it ends.
    */
  private def told(options: Options, by: Thread)(event: RunEvent): Unit = locked {
    val as = state.get
    val isOver = !as.running.contains(by)
    if isOver || as.view.state == RunView.Stopping then throw InterruptedException()
    val next = after(as.view, event, options)
    followed(as.progress, event) match
      case Right(progress) => state.set(as.copy(view = next, progress = progress))
      case Left(why)       =>
        val told = next.messages.filterNot(_ == why) :+ why
        state.set(as.copy(view = next.copy(messages = told)))
    event match
      case RunEvent.NotCounted(id, Failure.Skipped) => as.live.foreach(_.skipped(id))
      case _                                        => ()
  }

  /** How far the count is after `event`, or why that cannot be worked out. It is shown and nothing
    * else, so it then stays as it was and a message tells it, once: thrown here, it would be the
    * failure of the activity that the event is about.
    */
  private def followed(progress: RunProgress, event: RunEvent): Either[String, RunProgress] =
    try Right(progress.after(event, now()))
    catch case NonFatal(error) => Left(notFollowed(SafeError.describe(error)))

  /** Takes an event of the saving of a held report, which is over once it is written. */
  private def toldOfSave(event: RunEvent): Unit = locked {
    change(view => view.copy(messages = view.messages ++ event.line))
    if event == RunEvent.Written then
      change(_.copy(ended = Some(RunView.Incomplete), written = true, held = None))
      state.set(state.get.copy(held = None))
  }

  /** What `act` says of the count's control. It is asked without the lock: the control tells its
    * events under a lock of its own, and they take this one.
    */
  private def controlled(act: RunControl => Boolean): Boolean =
    val as = state.get
    as.control.filter(_ => as.view.state == RunView.Counting).exists { control =>
      try act(control)
      // The count was stopped, or ended, before the control could tell it.
      catch case _: InterruptedException => false
    }

  private def change(to: RunView => RunView): Unit =
    state.set(state.get.copy(view = to(state.get.view)))

  private def locked[A](act: => A): A =
    lock.lock()
    try act
    finally lock.unlock()

object Workspace:

  /** The name of the virtual thread a count runs on. */
  val CountThread: String = "metrics-count"

  /** The name of the thread that makes the report of what is counted so far. */
  val LiveThread: String = "metrics-live-report"

  private def notMade(why: String): String =
    s"the report of what is counted so far cannot be made: $why"

  private def notFollowed(why: String): String =
    s"how far the count is could not be worked out: $why"

  /** The view, how far the count is, the thread and the control of the count that runs, what it has
    * so far, whether something is being saved, and the report that waits to be.
    */
  private final case class State(
      view: RunView,
      progress: RunProgress,
      running: Option[Thread],
      control: Option[RunControl],
      live: Option[LiveCount],
      saving: Boolean,
      held: Option[Kept]
  )

  /** A held report, and the messages of its count. */
  private final case class Kept(report: HeldReport, messages: Vector[String])

  /** The activities, each that waits with what it waits for, one of its group that is being counted
    * one that was put off before it, or the edit history files, and the steps being done with how
    * long they have left at the time `at`.
    */
  private def waiting(as: State, at: Instant): Vector[RunActivity] =
    val counting = as.view.activities.filter(_.state == RunActivity.Counting).map(_.id)
    as.view.activities.map { one =>
      val unit = RunUnit.ofYear(one.id)
      val history = as.progress.historyOf(unit)
      if one.state == RunActivity.Counting then
        val state = if history.isEmpty then one.state else RunActivity.Reading
        timed(one, as.progress.leftOf(unit, at)).copy(state = state)
      else if one.state == RunActivity.Listed && history.nonEmpty then
        as.progress.putOffBefore(unit) match
          case Vector() => one.copy(history = history.map(_.view))
          case before   => one.copy(waitsFor = before.map(_.activity).find(_ != one.id))
      else if one.state == RunActivity.Waiting || one.state == RunActivity.Listed then
        val inTurn = as.progress.inTurnWith(unit)
        one.copy(waitsFor = counting.find(id => inTurn.contains(RunUnit.ofYear(id))))
      else one
    }

  private def timed(one: RunActivity, left: Option[Int]): RunActivity =
    val doing = ActivityStepView.stateOf(StepState.Doing)
    one.copy(steps =
      one.steps.map(step => if step.state == doing then step.copy(secondsLeft = left) else step)
    )

  /** An activity after the count: one that was being counted or put off is as it was before. */
  private def notCounting(one: RunActivity): RunActivity =
    if one.state != RunActivity.Counting && one.state != RunActivity.PutOff then one
    else
      val before = if one.listed.isEmpty then RunActivity.Waiting else RunActivity.Listed
      one.copy(state = before, steps = Vector.empty)

  private def endOf(outcome: Outcome): String = outcome match
    case Outcome.Done           => RunView.Done
    case Outcome.Incomplete     => RunView.Incomplete
    case Outcome.Refused(_)     => RunView.Refused
    case Outcome.NoHistory(_)   => RunView.NoHistory
    case Outcome.NoReplicas(_)  => RunView.NoReplicas
    case Outcome.Held(_)        => RunView.Held
    case Outcome.NothingCounted => RunView.NothingCounted

  /** `view` once `event` was told. */
  private def after(view: RunView, event: RunEvent, options: Options): RunView =
    def at(step: StepView) = view.copy(step = Some(step))
    def said = view.copy(messages = view.messages ++ event.line)
    def activity(id: String)(to: RunActivity => RunActivity) =
      view.copy(activities = view.activities.map(one => if one.id == id then to(one) else one))
    // The rows are the year's: what is done for a cohort besides changes none of them.
    def ofYear(unit: RunUnit)(to: RunActivity => RunActivity) =
      if unit.ofCohort then view else activity(unit.activity)(to)
    event match
      case RunEvent.Begun(activities, programmes) =>
        val first =
          if options.history == HistoryChoice.Off then StepView.Count else StepView.Files
        at(StepView.of(first)).copy(
          activities = activities.map(one =>
            RunActivity(
              one.id,
              one.name,
              one.programme,
              RunActivity.Waiting,
              None,
              None,
              None,
              None,
              Vector.empty,
              Vector.empty,
              None,
              None
            )
          ),
          programmes = programmes
        )
      case RunEvent.AskingUserPages                  => at(StepView.of(StepView.UserPages))
      case RunEvent.StageBegun(RunStage.Counting, _) => at(StepView.of(StepView.Count))
      case from: RunEvent.HistoryFrom                =>
        (if from.isFolder then said else view).copy(historyFrom = from.line)
      case RunEvent.HistoryPassedOver(_, _)  => said
      case RunEvent.HistoryNotCovering(_, _) => said
      case RunEvent.Downloading(file, size)  => at(StepView(StepView.Download, Some(file), size))
      case RunEvent.ListsRead(id, listed)    =>
        activity(id)(
          _.copy(state = RunActivity.Listed, listed = Some(listed), steps = Vector.empty)
        )
      case RunEvent.Counted(id, figures, marks) =>
        activity(id)(
          _.copy(
            state = RunActivity.Counted,
            figures = Some(figures),
            marks = marks,
            steps = Vector.empty
          )
        )
      case RunEvent.NotCounted(id, Failure.Skipped) =>
        activity(id)(_.copy(state = RunActivity.Skipped, steps = Vector.empty))
      case RunEvent.NotCounted(id, Failure(why, kind)) =>
        activity(id)(
          _.copy(
            state = RunActivity.Failed,
            why = Some(why),
            failure = Some(kind.id),
            steps = Vector.empty
          )
        )
      case RunEvent.ActivityBegun(unit) =>
        ofYear(unit)(_.copy(state = RunActivity.Counting))
      case RunEvent.ActivitySteps(unit, steps) =>
        ofYear(unit)(_.copy(steps = steps.map(ActivityStepView.of)))
      case RunEvent.PutOff(unit) =>
        ofYear(unit)(_.copy(state = RunActivity.PutOff, steps = Vector.empty))
      case RunEvent.Resumed(unit)             => ofYear(unit)(_.copy(state = RunActivity.Waiting))
      case RunEvent.LaterEdits(_, _, _, _)    => at(StepView.of(StepView.LaterEdits))
      case RunEvent.Writing                   => view.copy(state = RunView.Writing, step = None)
      case RunEvent.DecisionsDiffer(_)        => said
      case RunEvent.NamesAsWritten(_)         => said
      case RunEvent.HistoryByMonth(_, _)      => said
      case RunEvent.HistoryLacksWindows(_, _) => said
      case RunEvent.PickedOfChangedFile(_)    => said
      case RunEvent.PickedOfMissingFile(_)    => said
      case RunEvent.PickedNotKept(_, _)       => said
      case RunEvent.CohortNotCounted(_, _)    => said
      case RunEvent.DifferencesChanged(_)     => said
      case RunEvent.SavedMeanwhile(_)         => said
      case RunEvent.DecisionsKept(_)          => said
      case RunEvent.OfEarlierRun(_)           => said
      case RunEvent.NotWritten(_)             => said
      case RunEvent.NotPutBack(_)             => said
      case RunEvent.NoHistory(_)              => said
      case RunEvent.ReplicasUsed(_)           => said
      case RunEvent.NoReplicas(_)             => said
      // The check shows the problems beside their rows.
      case RunEvent.Problem(_)    => view
      case RunEvent.PickedUsed(_) => view
      // The progress follows them.
      case RunEvent.AnswersUsed(_, _)                => view
      case RunEvent.Stages(_)                        => view
      case RunEvent.InTurn(_)                        => view
      case RunEvent.SizesInPart(_)                   => view
      case RunEvent.SizesKnown(_)                    => view
      case RunEvent.StageBegun(_, _)                 => view
      case RunEvent.Measured(_, _, _)                => view
      case RunEvent.Passes(_) | RunEvent.PassKept(_) => view
      case RunEvent.PassBegun(_)                     => view
      case RunEvent.PassMeasured(_, _, _)            => view
      case RunEvent.PassEnded(_)                     => view
      case RunEvent.HistoryUsed(_)                   => view
      case RunEvent.Reading(_)                       => view
      case RunEvent.CohortListsRead(_)               => view
      case RunEvent.CohortCounted(_)                 => view
      case RunEvent.Written                          => view.copy(written = true)
