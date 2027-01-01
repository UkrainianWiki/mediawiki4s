package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Report, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.CountSoFar

/** The report of what a count that runs has so far, with a `number` of its own. */
private[ui] final case class LiveReport(number: Int, data: ReportData)

/** What one count has so far, and the report made of it: in memory alone, and gone with the count.
  * The report is made on a thread of its own when something was added, one at a time; of what comes
  * meanwhile the last state is made next, and nothing between. It calls nobody while it holds its
  * lock but `next`, which gives each report its number, and `start`, which runs what it is given on
  * another thread. An error of either thread stays here: the count never meets it.
  */
private[ui] final class LiveCount(next: () => Int, start: (() => Unit) => Unit):
  import LiveCount.*

  private val lock = ReentrantLock()

  // Changed only under the lock.
  private val state = AtomicReference(State(None, Set.empty, None, None, false, false, false))

  /** The last report that could be made. */
  def report: Option[LiveReport] = state.get.made

  /** Why the report could not be made of the last state, the name of an error. */
  def problem: Option[String] = state.get.problem

  /** Whom the activity counted; `None` for one that is not counted yet. */
  def people(activity: String): Option[Vector[Report.Person]] =
    state.get.latest.flatMap(_.people(activity))

  /** Takes what is counted now, unless more is known already. */
  def add(of: CountSoFar): Unit =
    change(as => if as.latest.exists(_.done > of.done) then as else as.having(of))

  /** Takes that a person skipped the activity. */
  def skipped(activity: String): Unit =
    change(as => as.copy(skipped = as.skipped + activity, isStale = true))

  /** Forgets everything, and takes nothing more. */
  def end(): Unit =
    locked(state.set(State(None, Set.empty, None, None, false, false, isOver = true)))

  private def change(to: State => State): Unit = locked {
    if !state.get.isOver then
      state.set(to(state.get))
      val as = state.get
      if as.isStale && !as.isMaking && as.latest.nonEmpty then
        state.set(as.copy(isMaking = true))
        // The next state tries again.
        try start(() => make())
        catch
          case error: Throwable =>
            val why = SafeError.describe(error)
            state.set(state.get.copy(isMaking = false, problem = Some(why)))
  }

  /** Makes the report of the last state until nothing is newer. */
  @tailrec private def make(): Unit =
    val latest = locked {
      val as = state.get
      val of = as.latest.filter(_ => as.isStale)
      state.set(as.copy(isStale = false, isMaking = of.nonEmpty))
      of.map(_ -> as.skipped)
    }
    latest match
      case None                => ()
      case Some((of, skipped)) =>
        val made =
          try Right(of.data(skipped))
          // Of any kind: the count goes on whatever it is, and the thread is this one's own.
          catch case error: Throwable => Left(SafeError.describe(error))
        locked {
          val as = state.get
          if !as.isOver then
            state.set(
              made.fold(
                why => as.copy(problem = Some(why)),
                data => as.copy(made = Some(LiveReport(next(), data)), problem = None)
              )
            )
        }
        make()

  private def locked[A](act: => A): A =
    lock.lock()
    try act
    finally lock.unlock()

private[ui] object LiveCount:

  /** Starts `make` on a thread of its own. It is no virtual one, which would keep a carrier from
    * those of the count while it computes.
    */
  def onThread(make: () => Unit): Unit =
    Thread.ofPlatform.daemon.name(Workspace.LiveThread).start(() => make()): Unit

  /** The last state told and what was skipped, the report made and why the last could not be;
    * whether something is newer than what was made last, whether a thread is at it, and whether the
    * count is over.
    */
  private final case class State(
      latest: Option[CountSoFar],
      skipped: Set[String],
      made: Option[LiveReport],
      problem: Option[String],
      isStale: Boolean,
      isMaking: Boolean,
      isOver: Boolean
  ):
    def having(of: CountSoFar): State = copy(latest = Some(of), isStale = true)
