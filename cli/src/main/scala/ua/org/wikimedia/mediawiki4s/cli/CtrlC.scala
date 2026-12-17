package ua.org.wikimedia.mediawiki4s.cli

import sun.misc.Signal

/** What Ctrl-C (SIGINT) and SIGTERM do to a run.
  *
  * Outside a write window nothing is lost by quitting, so the process exits at once with 128 plus
  * the signal's number, as the JVM does by default: [[QuitCode]] for SIGINT, [[TermCode]] for
  * SIGTERM. The first press inside a window requests the stop ([[StopSignal.stopIfWriting]]) and
  * calls `onFirst` (the front end tells the operator): the writes already started finish, no new
  * one starts, and the run ends with its report. A second press quits at once, its writes in flight
  * unreported.
  */
object CtrlC:

  /** The exit code of a process ended by SIGINT (128 + 2), which a shell reports for Ctrl-C. */
  val QuitCode: Int = 130

  /** The exit code of a process ended by SIGTERM (128 + 15). */
  val TermCode: Int = 143

  /** The handler's rule, without a signal: what one press does, `code` the exit code it quits with
    * and that a first press inside a window records on `stop` ([[StopSignal.stoppedWith]]).
    */
  def handler(stop: StopSignal, onFirst: () => Unit, exit: Int => Unit, code: Int): () => Unit =
    () => if stop.stopIfWriting(code) then onFirst() else exit(code)

  /** Installs [[handler]] for `INT` (quitting with [[QuitCode]]) and `TERM` (with [[TermCode]]),
    * through `sun.misc.Signal`, module `jdk.unsupported`, in place of the JVM's own.
    */
  def install(stop: StopSignal, onFirst: () => Unit, exit: Int => Unit): Unit =
    Vector("INT" -> QuitCode, "TERM" -> TermCode).foreach { (name, code) =>
      val press = handler(stop, onFirst, exit, code)
      Signal.handle(Signal(name), (_: Signal) => press())
    }
