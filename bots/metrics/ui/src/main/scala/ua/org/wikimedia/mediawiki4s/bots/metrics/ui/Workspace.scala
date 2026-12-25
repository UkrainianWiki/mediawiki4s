package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.metrics.*

/** What a count is doing: its kind (a constant of [[StepView$ StepView]]), the history file it is
  * about and, for a download, the file's size in bytes when the site lists it.
  */
final case class StepView(kind: String, file: Option[String], size: Option[Long])

object StepView:
  val Lists: String = "lists"
  val Download: String = "download"
  val Read: String = "read"
  val Count: String = "count"
  val LaterEdits: String = "later-edits"

  private[ui] def of(kind: String): StepView = StepView(kind, None, None)

/** An activity of a count, `programme` the id of its programme: how far it is (a constant of
  * [[RunActivity$ RunActivity]]) and, when it failed, why and what was at fault, `wiki` or `other`
  * as in `report.json`. `listed` is there once its lists are read, which is told only of a count
  * with the edit history files, and `figures` once it is counted, as the report has them, with
  * `notFinal`, whether they may still change.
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
    notFinal: Boolean
)

object RunActivity:
  val Waiting: String = "waiting"
  val Listed: String = "listed"
  val Counted: String = "counted"
  val Failed: String = "failed"

/** The last count, at one moment. `state` and `ended`, which says how it ended, are constants of
  * [[RunView$ RunView]]; `written` tells whether it wrote the whole report, and `messages` what
  * went otherwise than asked. `programmes` tells where the activities stand in the affiliate's
  * report, and is empty for a count without the affiliate's files. It names no account.
  */
final case class RunView(
    state: String,
    year: Option[Int],
    startedAt: Option[Instant],
    step: Option[StepView],
    activities: Vector[RunActivity],
    programmes: Vector[ProgrammePlace],
    ended: Option[String],
    written: Boolean,
    messages: Vector[String]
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
  val NoHistory: String = "no-history"
  val Stopped: String = "stopped"
  val Failed: String = "failed"

  /** The view before any count. */
  val NoCount: RunView =
    RunView(Idle, None, None, None, Vector.empty, Vector.empty, None, false, Vector.empty)

/** The count of one server: a value of its own, never global state. One count at a time, on a
  * thread of its own, so that it goes on whether or not a page watches it.
  *
  * @param run
  *   runs the engine, telling its events; an interrupt of its thread stops it
  * @param now
  *   the time, for when a count was started
  */
final class Workspace(run: (Options, RunEvent => Unit) => Outcome, now: () => Instant):
  import Workspace.*

  // Every change of the state is made under it: the events come from several threads at once.
  private val lock = ReentrantLock()
  private val state = AtomicReference(State(RunView.NoCount, None, false))

  // Saves go one after another, each held for as long as it takes, while the view can be read.
  private val saves = ReentrantLock()

  /** Where the count is, as of one moment. */
  def view: RunView = state.get.view

  /** Starts a count; `false` when one runs or something is being saved. */
  def start(options: Options): Boolean = locked {
    val free = state.get.running.isEmpty && !state.get.saving
    if free then
      val view = RunView.NoCount.copy(
        state = RunView.Counting,
        year = Some(options.year),
        startedAt = Some(now())
      )
      // What it tells waits for the lock, so it finds the state that is set here.
      val thread = Thread.ofVirtual.name(CountThread).start(() => count(options))
      state.set(State(view, Some(thread), false))
    free
  }

  /** Stops the count, which then writes no report; `false` when none runs or its report is being
    * written.
    */
  def stop(): Boolean = locked {
    state.get.view.state match
      case RunView.Counting =>
        change(_.copy(state = RunView.Stopping))
        state.get.running.foreach(_.interrupt())
        true
      case other => other == RunView.Stopping
  }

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
  private def count(options: Options): Unit =
    val (how, why) =
      try (endOf(run(options, told(options))), None)
      catch
        case _: InterruptedException => (RunView.Stopped, None)
        // Of any kind: a count whose end is not told would run for ever.
        case e: Throwable => (RunView.Failed, Some(SafeError.describe(e)))
    locked {
      // No interrupt comes after this, as `stop` needs the lock and then finds no count.
      Thread.interrupted(): Unit
      val stopped = view.state == RunView.Stopping
      val ended = view.copy(
        state = RunView.Ended,
        step = None,
        ended = Some(if stopped then RunView.Stopped else how),
        messages = view.messages ++ why.filterNot(_ => stopped)
      )
      state.set(State(ended, None, false))
    }

  /** Takes an event of the count. Once it was asked to stop, any event ends it, so that it neither
    * writes nor goes on when something swallowed the interrupt.
    */
  private def told(options: Options)(event: RunEvent): Unit = locked {
    if view.state == RunView.Stopping then throw InterruptedException()
    change(after(_, event, options))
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

  /** The view, the thread of the count that runs, and whether something is being saved. */
  private final case class State(view: RunView, running: Option[Thread], saving: Boolean)

  private def endOf(outcome: Outcome): String = outcome match
    case Outcome.Done         => RunView.Done
    case Outcome.Incomplete   => RunView.Incomplete
    case Outcome.Refused(_)   => RunView.Refused
    case Outcome.NoHistory(_) => RunView.NoHistory

  /** `view` once `event` was told. */
  private def after(view: RunView, event: RunEvent, options: Options): RunView =
    def at(step: StepView) = view.copy(step = Some(step))
    def said = view.copy(messages = view.messages ++ event.line)
    def activity(id: String)(to: RunActivity => RunActivity) =
      view.copy(activities = view.activities.map(one => if one.id == id then to(one) else one))
    event match
      case RunEvent.Begun(activities, programmes) =>
        // With history files the lists are read first, without them each activity is counted whole.
        val first =
          if options.history == HistoryChoice.Off then StepView.Count else StepView.Lists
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
              false
            )
          ),
          programmes = programmes
        )
      case RunEvent.HistoryUsed(_)           => at(StepView.of(StepView.Lists))
      case RunEvent.HistoryNotCovering(_, _) => said.copy(step = Some(StepView.of(StepView.Count)))
      case RunEvent.Downloading(file, size)  => at(StepView(StepView.Download, Some(file), size))
      case RunEvent.Reading(file)            => at(StepView(StepView.Read, Some(file), None))
      case RunEvent.ListsRead(id, listed)    =>
        activity(id)(_.copy(state = RunActivity.Listed, listed = Some(listed)))
          .copy(step = Some(StepView.of(StepView.Lists)))
      case RunEvent.Counted(id, figures, notFinal) =>
        activity(id)(
          _.copy(state = RunActivity.Counted, figures = Some(figures), notFinal = notFinal)
        ).copy(step = Some(StepView.of(StepView.Count)))
      case RunEvent.NotCounted(id, Failure(why, kind)) =>
        activity(id)(
          _.copy(state = RunActivity.Failed, why = Some(why), failure = Some(kind.id))
        )
      case RunEvent.CohortListsRead(_)        => at(StepView.of(StepView.Lists))
      case RunEvent.CohortCounted(_)          => at(StepView.of(StepView.Count))
      case RunEvent.LaterEdits(_, _, _, _)    => at(StepView.of(StepView.LaterEdits))
      case RunEvent.Writing                   => view.copy(state = RunView.Writing, step = None)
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
      // The check shows the problems beside their rows.
      case RunEvent.Problem(_)    => view
      case RunEvent.PickedUsed(_) => view
      case RunEvent.Written       => view.copy(written = true)
