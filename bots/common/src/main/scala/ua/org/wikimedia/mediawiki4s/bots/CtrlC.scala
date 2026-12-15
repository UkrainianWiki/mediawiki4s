package ua.org.wikimedia.mediawiki4s.bots

import sun.misc.Signal

/** What Ctrl-C (SIGINT) and SIGTERM do to a run.
  *
  * Outside a write window nothing is lost by quitting, so the process exits at once with
  * [[QuitCode]], as the JVM does by default. The first press inside a window requests the stop
  * ([[StopSignal.requestStop]]) and calls `onFirst` (the front end tells the operator): the writes
  * already started finish, no new one starts, and the run ends with its report. A second press
  * quits at once, its writes in flight unreported.
  */
object CtrlC:

  /** The exit code of a process ended by SIGINT (128 + 2), which a shell reports for Ctrl-C. */
  val QuitCode: Int = 130

  /** The handler's rule, without a signal: what one press does. */
  def handler(stop: StopSignal, onFirst: () => Unit, exit: Int => Unit): () => Unit = () =>
    if !stop.inWriteWindow || stop.requested then exit(QuitCode)
    else
      stop.requestStop()
      onFirst()

  /** Installs [[handler]] for `INT` and `TERM` (through `sun.misc.Signal`, module
    * `jdk.unsupported`), in place of the JVM's own.
    */
  def install(stop: StopSignal, onFirst: () => Unit, exit: Int => Unit): Unit =
    val press = handler(stop, onFirst, exit)
    Vector("INT", "TERM").foreach { name =>
      val _ = Signal.handle(Signal(name), (_: Signal) => press())
    }
