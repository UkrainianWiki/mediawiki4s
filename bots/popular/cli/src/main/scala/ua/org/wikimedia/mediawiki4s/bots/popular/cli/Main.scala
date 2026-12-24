package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.io.{IOException, PrintStream}
import java.nio.file.Path
import java.time.{LocalDate, ZoneOffset}
import java.util.concurrent.CountDownLatch

import scala.util.control.NonFatal

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.{ListPage, LivePublishing}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.ReviewFiles
import ua.org.wikimedia.mediawiki4s.bots.popular.ui.{Server, Ui}
import ua.org.wikimedia.mediawiki4s.bots.popular.{Engine, LiveSources, Options, Outcome, RunFailure}
import ua.org.wikimedia.mediawiki4s.cli.{CtrlC, ExitStatus, StopSignal}
import ua.org.wikimedia.mediawiki4s.pageviews.SliceStore
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** The entry point: the list goes to the standard output or `--out`, the notes and the progress to
  * the standard error. It reads only, logged in when credentials are set. `popular ui` serves the
  * local UI until the JVM is stopped (Ctrl-C), its lines on the standard error.
  */
object Main:
  def main(args: Array[String]): Unit =
    val today = LocalDate.now(ZoneOffset.UTC)
    val cache = SliceStore.defaultFolder(sys.env)
    CommandLine.parse(args.toVector, today, cache) match
      case Left(stop) =>
        tell(stop.text)
        sys.exit((if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage).code)
      case Right(Invocation.Count(options)) => sys.exit(guarded(run(options)).code)
      // Returns only while the JVM stops, with nothing left to exit with; a failed start exits.
      case Right(Invocation.Ui) => serve(cache).foreach(status => sys.exit(status.code))

  private def tell(line: String): Unit = System.err.print(line + "\n")

  /** A `PrintStream` keeps a failed write to itself. */
  private[popular] def write(out: PrintStream, text: String): Unit =
    out.print(text)
    if out.checkError() then throw IOException("the list was not written whole")

  private def guarded(body: => ExitStatus): ExitStatus =
    try body
    catch case NonFatal(e) => failed(e)

  /** Tells `error` as the run's failure and gives its status. */
  private def failed(error: Throwable): ExitStatus =
    val failure = RunFailure.of(error)
    tell(failure.text)
    failure match
      case RunFailure.Usage(_)   => ExitStatus.Usage
      case RunFailure.Failed(_)  => ExitStatus.Failed
      case RunFailure.Stopped(_) => ExitStatus.Transport

  /** Serves the UI until the JVM stops, then gives `None`: the server is stopped and the backend
    * closed by a shutdown hook. A server that cannot start gives its status.
    */
  private def serve(cache: Path): Option[ExitStatus] =
    val backend = DefaultSyncBackend()
    val started =
      try
        val sources = LiveSources(backend, UserAgent.fromEnv, Credentials.fromEnv)
        val today = () => LocalDate.now(ZoneOffset.UTC)
        Right(Ui.start(sources, today, cache, tell, Ui.desktopBrowse(tell)))
      catch
        case NonFatal(e) =>
          backend.close()
          Left(failed(e))
    started match
      case Left(status)  => Some(status)
      case Right(server) =>
        awaitStop(server, () => backend.close())
        None

  /** Blocks until the JVM stops, when a shutdown hook stops `server`, runs `close` and lets go. */
  private def awaitStop(server: Server, close: () => Unit): Unit =
    val stopped = CountDownLatch(1)
    val hook = Thread(() =>
      try
        server.stop()
        close()
      finally stopped.countDown()
    )
    Runtime.getRuntime.addShutdownHook(hook)
    stopped.await()

  private def run(options: Options): ExitStatus =
    // The review is read before anything is counted, so a wrong table costs no download.
    val decisions = options.review.fold(Right(Vector.empty))(ReviewFiles.read)
    val backend = DefaultSyncBackend()
    try
      val userAgent = UserAgent.fromEnv
      val credentials = Credentials.fromEnv
      val stop = StopSignal()
      // Logged in and the rights checked before anything is counted, so a missing right costs no
      // download.
      val publishing = options.publish
        .filter(_ => decisions.isRight)
        .map(publish =>
          val summary = ListPage.summary(options.wiki, options.from, options.to)
          LivePublishing
            .open(publish, options.wiki, summary, backend, userAgent, credentials, tell, stop)
        )
      try
        // Ctrl-C inside a write lets it finish and starts no other; elsewhere it quits at once.
        if options.publish.exists(_.confirm) then
          CtrlC.install(stop, () => tell(Stopping), code => sys.exit(code))
        val sources = LiveSources(backend, userAgent, credentials)
        val engine = Engine(sources, event => tell(event.text), publishing)
        val outcome = status(engine.run(options, decisions, write(System.out, _)), tell)
        stop.stoppedWith.getOrElse(outcome)
      finally publishing.foreach(_.close())
    finally backend.close()

  /** What a Ctrl-C inside a write tells. */
  private val Stopping = "stopping: the write in flight finishes, no other starts"

  /** The exit status of a run that ended with `outcome`, telling through `tell` why the review
    * table could not be read; the engine has told the rest as it ran.
    */
  private[popular] def status(outcome: Outcome, tell: String => Unit): ExitStatus =
    outcome match
      case Outcome.Done            => ExitStatus.Ok
      case Outcome.Unreadable(why) =>
        tell(why)
        ExitStatus.Usage
      case Outcome.Conflicts(_)                  => ExitStatus.Usage
      case Outcome.Short(_) | Outcome.Incomplete => ExitStatus.Failed
