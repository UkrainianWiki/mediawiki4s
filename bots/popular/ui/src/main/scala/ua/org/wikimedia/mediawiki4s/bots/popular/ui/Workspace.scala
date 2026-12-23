package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.IOException
import java.nio.file.{Files, Path}
import java.util.concurrent.atomic.AtomicReference

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.DisplayName
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Decision, ReviewFiles}
import ua.org.wikimedia.mediawiki4s.bots.popular.{Engine, Event, Options, Report, RunFailure}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** A count that has ended: what was asked, the review table it was read with and its decisions, the
  * report, and the names Wikidata suggests for every counted row (`None` when they could not be
  * looked up, as the run's lines tell).
  */
final case class CountedRun(
    options: Options,
    reviewPath: Path,
    report: Report,
    decisions: Vector[Decision],
    names: Option[Map[PageId, DisplayName]]
)

/** Where the run is. */
enum Stage:
  /** No count has started. */
  case Idle

  /** A count runs: `done` dump files counted of `total` (both 0 before the first is counted). */
  case Counting(done: Int, total: Int)

  /** The count stopped; `why` tells it as the command line does. */
  case Failed(why: String)

  /** The count has ended. */
  case Counted(run: CountedRun)

/** The run of one server: a value of its own, never global state. One count at a time; a count goes
  * on whether or not a page watches it, and the page reads where it is from [[stage]] and
  * [[lines]].
  *
  * @param engineFor
  *   the engine of a count, given where it tells its events
  * @param start
  *   runs a count's body: on a thread of its own in the UI, at once in the specs
  */
final class Workspace(engineFor: (Event => Unit) => Engine, start: (() => Unit) => Unit):

  private final case class State(stage: Stage, lines: Vector[String])

  private val state = AtomicReference(State(Stage.Idle, Vector.empty))

  /** Where the run is. */
  def stage: Stage = state.get.stage

  /** The texts of the last [[Workspace.LineLimit]] events of the latest count, oldest first. */
  def lines: Vector[String] = state.get.lines

  /** Starts a count of `options` with the review table at `reviewPath`, which is read first: a path
    * that names nothing, or an empty file, is a new table. Refused with a message while a count
    * runs ([[Workspace.Running]]), or with `ReviewFiles`' text when the table cannot be read, and
    * then nothing is counted.
    */
  def count(options: Options, reviewPath: Path): Either[String, Unit] =
    val before = state.get
    val claimed = State(Stage.Counting(0, 0), Vector.empty)
    val running = before.stage match
      case Stage.Counting(_, _) => true
      case _                    => false
    if running || !state.compareAndSet(before, claimed) then Left(Workspace.Running)
    else
      decisionsAt(reviewPath) match
        case Left(why) =>
          state.set(before)
          Left(why)
        case Right(decisions) =>
          // A count that never began says so rather than stay counting; a fatal error goes on.
          try Right(start(() => run(options, reviewPath, decisions)))
          catch
            case NonFatal(e)      => Left(failed(e))
            case fatal: Throwable =>
              failed(fatal): Unit
              throw fatal

  private def decisionsAt(path: Path): Either[String, Vector[Decision]] =
    val empty =
      try Files.isRegularFile(path) && Files.size(path) == 0
      catch case _: IOException => false // ReviewFiles tells why it cannot be read
    if Files.notExists(path) || empty then Right(Vector.empty) else ReviewFiles.read(path)

  private def run(options: Options, reviewPath: Path, decisions: Vector[Decision]): Unit =
    val ended =
      try
        val engine = engineFor(tell)
        val report = engine.count(options)
        val names = engine.names(options, report.ranking.rows)
        Stage.Counted(CountedRun(options, reviewPath, report, decisions, names))
      catch
        case NonFatal(e)             => Stage.Failed(RunFailure.of(e).text)
        case _: InterruptedException =>
          Thread.currentThread.interrupt()
          Stage.Failed(Workspace.Interrupted)
        case fatal: Throwable =>
          // The run must not stay counting for the life of the server: told, then let go on.
          failed(fatal): Unit
          throw fatal
    state.updateAndGet(_.copy(stage = ended)): Unit

  /** Ends the run as failed with `error`'s description, the lines kept; the description. */
  private def failed(error: Throwable): String =
    val why = RunFailure.of(error).text
    state.updateAndGet(_.copy(stage = Stage.Failed(why))): Unit
    why

  private def tell(event: Event): Unit =
    state.updateAndGet { now =>
      val stage = event match
        case Event.Counted(_, done, total) => Stage.Counting(done, total)
        case Event.Line(_)                 => now.stage
      State(stage, (now.lines :+ event.text).takeRight(Workspace.LineLimit))
    }: Unit

object Workspace:

  /** The events whose texts [[Workspace.lines]] keeps. */
  val LineLimit: Int = 500

  /** The refusal of a count while another runs. */
  val Running: String = "a count is running"

  /** Why a count whose thread was interrupted stopped. */
  val Interrupted: String = "the count was interrupted"
