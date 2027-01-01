package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.util.control.NonFatal

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.cli.{CtrlC, ExitStatus, StopSignal}

/** The tool's entry point: the process's environment and streams, the HTTP backend, the recorded
  * facts and Ctrl-C; the only place that exits.
  */
object Main:

  /** Told on stderr at the first Ctrl-C inside a window (a write, or a read). */
  private val Stopping = "stopping: the request in flight finishes first; Ctrl-C again quits"

  /** slf4j's own no-operation provider, and the least of its own notices: the cache's backend logs
    * through slf4j, and `mwx` has nothing to log there. Set only here, in the tool's JVM, and only
    * where unset, so no library user's logging changes.
    */
  private val Quiet: Vector[(String, String)] = Vector(
    "slf4j.provider" -> "org.slf4j.helpers.NOP_FallbackServiceProvider",
    "slf4j.internal.verbosity" -> "ERROR"
  )

  def main(args: Array[String]): Unit =
    Quiet.foreach((key, value) => if sys.props.get(key).isEmpty then sys.props(key) = value)
    val env = sys.env
    val io = Io.system(env)
    // Ctrl-C inside a window lets the request in flight end (a write; a read then stops with its
    // resume token); elsewhere, or pressed again, it quits at once.
    val stop = StopSignal()
    CtrlC.install(stop, () => io.err(Stopping), code => sys.exit(code))
    val backend = DefaultSyncBackend()
    val status =
      try Run.line(args.toVector, env, io, backend, Facts.default, stop)
      catch
        // Nothing reaches the JVM's default handler, which would print the message and the stack.
        case e: Throwable =>
          io.err(s"${CommandLine.Program}: stopped: ${e.getClass.getName}")
          ExitStatus.Failed
      finally
        try backend.close()
        catch case NonFatal(_) => ()
    sys.exit(status.code)
