package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import scala.util.control.NonFatal

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Options, Outcome, RunControl, RunEvent}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.{ProjectFolder, Ui}
import ua.org.wikimedia.mediawiki4s.bots.ui.Serving
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.dumps.{CacheFolder, DumpSource}

/** The entry point. Everything it says goes to the standard error, and a count's report to `--out`.
  * It only reads the wikis, logged in when credentials are set. `metrics ui` serves the page of a
  * project until the process is stopped; with `--no-browser` its address alone goes to the standard
  * output, and it also stops when its standard input closes, so that a program that started it ends
  * it.
  */
object Main:

  private val CacheName = "metrics"

  def main(args: Array[String]): Unit =
    // The texts of the report are read here, before anything is counted.
    val parsed =
      try CommandLine.parse(args.toVector, CacheFolder.of(CacheName, sys.env))
      catch
        case e: MessagesNotRead =>
          shown(tell)(e.getMessage)
          sys.exit(ExitStatus.Failed.code)
    val backend = () => DefaultSyncBackend()
    parsed match
      case Left(stop) =>
        shown(tell)(stop.text)
        sys.exit((if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage).code)
      case Right(Invocation.Count(options)) =>
        sys.exit(run(options, sys.env, DumpSource.fromEnv(_), backend, tell).code)
      // Without a status it returns only while the JVM stops, with nothing left to exit with.
      case Right(ui: Invocation.Ui) =>
        val surroundings = Serving.Surroundings.ofProcess(shown(tell))
        serve(ui, sys.env, DumpSource.fromEnv(_), backend, tell, surroundings)
          .foreach(status => sys.exit(status.code))

  private def tell(line: String): Unit = System.err.print(line + "\n")

  /** `tell` with what would act on the terminal escaped, as an activity's id may hold it. */
  private def shown(tell: String => Unit): String => Unit = line => tell(Shown.lines(line))

  /** A run with the environment, the `source` of the history files by it and the backend given,
    * telling through `tell`, and its exit status: 0 when done, 1 when the report is incomplete or
    * the run failed, 2 when it was refused.
    */
  private[cli] def run(
      options: Options,
      env: Map[String, String],
      source: Map[String, String] => DumpSource,
      backend: () => Backend[Identity],
      tell: String => Unit
  ): ExitStatus =
    val say = shown(tell)
    try status(Counting.run(options, env, source, backend, _.line.foreach(say), say, None))
    catch case NonFatal(e) => failed(e, say)

  /** Serves the page that `ui` asks for, each of its counts with a `backend` of its own, until the
    * process is stopped, then gives `None`. One that cannot start gives its status, and one without
    * a browser ends well when its input does, whether or not a count runs.
    */
  private[cli] def serve(
      ui: Invocation.Ui,
      env: Map[String, String],
      source: Map[String, String] => DumpSource,
      backend: () => Backend[Identity],
      tell: String => Unit,
      surroundings: Serving.Surroundings
  ): Option[ExitStatus] =
    val say = shown(tell)
    val printer = LinePrinter(say)
    def count(options: Options, control: RunControl, watch: RunEvent => Unit): Outcome =
      // The page first: once the count is to stop, it takes no event and nothing is told. The events
      // come one by one under the control's lock, so the terminal must not hold them up.
      def told(event: RunEvent): Unit =
        watch(event)
        event.line.foreach(printer.print)
      try Counting.run(options, env, source, backend, told, printer.print, Some(control))
      finally printer.settle()
    try
      val project = ProjectFolder(ui.folder, CacheFolder.of(CacheName, env))
      val inputEnded = Serving.run(ui.browser, surroundings, () => ()) { open =>
        Ui.start(
          project,
          count,
          Counting.cannotCount(env),
          Counting.readsFolder(env, source),
          Counting.readPublished(env, backend),
          Counting.askPublished(env, backend),
          say,
          open
        )
      }
      Option.when(inputEnded)(ExitStatus.Ok)
    catch case NonFatal(e) => Some(failed(e, say))

  /** Tells why it failed, through `tell`, and gives the status of that. */
  private def failed(error: Throwable, tell: String => Unit): ExitStatus = error match
    case usage: UsageError =>
      tell(usage.getMessage)
      ExitStatus.Usage
    case other =>
      tell(SafeError.describe(other))
      ExitStatus.Failed

  private def status(outcome: Outcome): ExitStatus = outcome match
    case Outcome.Done => ExitStatus.Ok
    // The last two are of a control, which the command line does not give.
    case Outcome.Incomplete | Outcome.Held(_) | Outcome.NothingCounted     => ExitStatus.Failed
    case Outcome.Refused(_) | Outcome.NoHistory(_) | Outcome.NoReplicas(_) => ExitStatus.Usage
