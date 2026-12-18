package ua.org.wikimedia.mediawiki4s.cli.mwx

import sttp.client4.Backend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.StopSignal

/** `mwx` as a call: with [[Main]], the only public definition of `cli.mwx`, whose other definitions
  * are the program's implementation (`private[mediawiki4s]`, outside the binary promise). What the
  * command line does, prints and exits with is not promised before 1.0 (docs/compatibility.md).
  */
object Mwx:

  /** Runs the command line `args` in the environment `env`, sending on `backend` with the recorded
    * facts: each line of stdout given to `stdout` and of stderr to `stderr`, stdin empty, not a
    * terminal (rows as JSON lines unless `-o` says otherwise), the width from `COLUMNS`. No Ctrl-C
    * reaches it; the exit status is the run's, nothing exits the JVM.
    */
  def run(
      args: Seq[String],
      env: Map[String, String],
      backend: Backend[Identity],
      stdout: String => Unit,
      stderr: String => Unit
  ): ExitStatus =
    val columns = Io.width(env)
    val io = new Io:
      def out(line: String): Unit = stdout(line)
      def err(line: String): Unit = stderr(line)
      def stdin: Iterator[String] = Iterator.empty
      def terminal: Boolean = false
      def width: Int = columns
    Run.line(args, env, io, backend, Facts.default, StopSignal())
