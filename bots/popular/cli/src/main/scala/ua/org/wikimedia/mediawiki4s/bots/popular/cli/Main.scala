package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.io.{IOException, InputStream, OutputStream, PrintStream}
import java.net.URI
import java.nio.file.Path
import java.time.{Instant, LocalDate, ZoneOffset}
import java.util.concurrent.CountDownLatch

import scala.util.control.NonFatal

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.bots.MessagesNotRead
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.{ListPage, LivePublishing}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.ReviewFiles
import ua.org.wikimedia.mediawiki4s.bots.popular.ui.{Ui, UiPublishing}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Browser, SignIn, WikimediaSignIn}
import ua.org.wikimedia.mediawiki4s.cli.{CtrlC, ExitStatus, StopSignal}
import ua.org.wikimedia.mediawiki4s.pageviews.SliceStore
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** The entry point: the list goes to the standard output or `--out`, the notes and the progress to
  * the standard error. It reads, logged in when credentials are set, and writes to a wiki only with
  * `--publish-list` or `--publish-cards` and `--confirm`. `popular ui` serves the local UI until
  * the process is stopped (Ctrl-C), its lines on the standard error; with `--no-browser` it also
  * stops when its standard input closes, so that a program that started it ends it.
  */
object Main:
  def main(args: Array[String]): Unit =
    val today = LocalDate.now(ZoneOffset.UTC)
    val cache = SliceStore.defaultFolder(sys.env)
    val parsed =
      try CommandLine.parse(args.toVector, today, cache)
      catch case e: MessagesNotRead => sys.exit(failed(e, tell).code)
    parsed match
      case Left(stop) =>
        tell(stop.text)
        sys.exit((if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage).code)
      case Right(Invocation.Count(options)) => sys.exit(run(options).code)
      // Without a status it returns only while the JVM stops, with nothing left to exit with.
      case Right(Invocation.Ui(browser, signInFromInput)) =>
        serve(cache, browser, signInFromInput).foreach(status => sys.exit(status.code))

  /** The name of the virtual threads the sign-in's requests run on. */
  private val SignInThread = "popular-sign-in"

  private def tell(line: String): Unit = System.err.print(line + "\n")

  /** A `PrintStream` keeps a failed write to itself. */
  private[popular] def write(out: PrintStream, text: String): Unit =
    out.print(text)
    if out.checkError() then throw IOException("the list was not written whole")

  /** Tells `error` as the run's failure through `tell` and gives its status. */
  private def failed(error: Throwable, tell: String => Unit): ExitStatus =
    val failure = RunFailure.of(error)
    tell(failure.text)
    failure match
      case RunFailure.Usage(_)   => ExitStatus.Usage
      case RunFailure.Failed(_)  => ExitStatus.Failed
      case RunFailure.Stopped(_) => ExitStatus.Transport

  /** Serves the UI until the JVM stops, then gives `None`: the server is stopped and the backend
    * closed by a shutdown hook. A server that cannot start gives its status, and one without a
    * `browser`, whose address goes to the standard output, ends well when the standard input does,
    * whose lines are read as [[Pipes]] says when `signInFromInput`.
    */
  private def serve(
      cache: Path,
      browser: Boolean,
      signInFromInput: Boolean
  ): Option[ExitStatus] =
    val backend = DefaultSyncBackend()
    // The sign-in is made in the person's own browser, whatever shows the page.
    val signIn = WikimediaSignIn.clientId(sys.env).map { id =>
      SignIn(
        WikimediaSignIn(id, UserAgent.fromEnv, backend, tell),
        Browser.desktop(tell),
        Option.when(signInFromInput)(Pipes.keeper(write(System.out, _))),
        body => Thread.ofVirtual.name(SignInThread).start(() => body()): Unit,
        () => Instant.now
      )
    }
    val own = Credentials.fromEnv
    def credentials(): Option[Credentials] = signIn.flatMap(_.credentials()).orElse(own)
    val publishing = UiPublishing(
      signIn,
      own.nonEmpty,
      (publish, wiki, comment, say, stop) =>
        LivePublishing.open(
          publish,
          wiki,
          comment,
          backend,
          UserAgent.fromEnv,
          credentials(),
          say,
          stop
        )
    )
    val open = if browser then Browser.desktop(tell)
    else (address: URI) => write(System.out, s"${address.toString}\n")
    val started =
      try
        val sources = LiveSources(backend, UserAgent.fromEnv, () => credentials())
        val today = () => LocalDate.now(ZoneOffset.UTC)
        Right(Ui.start(sources, today, cache, tell, Some(publishing), open))
      catch
        case NonFatal(e) =>
          backend.close()
          Left(failed(e, tell))
    started match
      case Left(status) => Some(status)
      case Right(ui)    =>
        val stopped = stopping(ui, () => backend.close())
        if browser then
          stopped.await()
          None
        else
          if signInFromInput then Pipes.follow(System.in, signIn)
          else untilClosed(System.in)
          Some(ExitStatus.Ok)

  /** Reads `in` to its end, whatever it holds; an input that cannot be read has ended. */
  private[popular] def untilClosed(in: InputStream): Unit =
    try in.transferTo(OutputStream.nullOutputStream): Unit
    catch case _: IOException => ()

  /** Has a shutdown hook stop `ui` and run `close`; what it gives is released once it has. */
  private def stopping(ui: Ui, close: () => Unit): CountDownLatch =
    val stopped = CountDownLatch(1)
    val hook = Thread(() =>
      try
        ui.stop()
        close()
      finally stopped.countDown()
    )
    Runtime.getRuntime.addShutdownHook(hook)
    stopped

  /** A count on the network, with the process's environment and streams; Ctrl-C and SIGTERM quit at
    * once outside a write and let one finish inside it. A failure anywhere, the backend's creation
    * and close included, is told and given its status.
    */
  private def run(options: Options): ExitStatus =
    try
      val backend = DefaultSyncBackend()
      try
        val wiring = Wiring(
          sys.env,
          backend,
          (userAgent, credentials) => LiveSources(backend, userAgent, () => credentials),
          stop => CtrlC.install(stop, () => tell(Stopping), code => sys.exit(code)),
          write(System.out, _),
          tell
        )
        count(options, wiring)
      finally backend.close()
    catch case NonFatal(e) => failed(e, tell)

  /** What a count runs on, so that a spec can run one without the network or the process: the
    * environment the User-Agent and the credentials are read from, the backend, the sources made
    * with those two, what installs the Ctrl-C handler on the run's stop signal, and where the list
    * and the lines go.
    */
  private[popular] final case class Wiring(
      env: Map[String, String],
      backend: Backend[Identity],
      sources: (UserAgent, Option[Credentials]) => Sources,
      installCtrlC: StopSignal => Unit,
      stdout: String => Unit,
      tell: String => Unit
  )

  /** Runs the count `options` asks for on `wiring` and gives its exit status: a failure is told and
    * given its status, and a stop the operator asked for during a write gives the signal's status
    * whatever the run's outcome.
    */
  private[popular] def count(options: Options, wiring: Wiring)(using
      ApiRuntime[Identity]
  ): ExitStatus =
    try counted(options, wiring)
    catch case NonFatal(e) => failed(e, wiring.tell)

  private def counted(options: Options, wiring: Wiring)(using ApiRuntime[Identity]): ExitStatus =
    // The review is read before anything is counted, so a wrong table costs no download.
    val decisions = options.review.fold(Right(Vector.empty))(ReviewFiles.read)
    val userAgent = UserAgent.from(wiring.env)
    val credentials = Credentials.from(wiring.env)
    val stop = StopSignal()
    // Logged in and the rights checked before anything is counted, so a missing right costs no
    // download.
    val publishing = options.publish
      .filter(_ => decisions.isRight)
      .map(publish =>
        val summary = ListPage.summary(options.wiki, options.from, options.to)
        LivePublishing.open(
          publish,
          options.wiki,
          summary,
          wiring.backend,
          userAgent,
          credentials,
          wiring.tell,
          stop
        )
      )
    try
      // Ctrl-C inside a write lets it finish and starts no other; elsewhere it quits at once.
      if options.publish.exists(_.confirm) then wiring.installCtrlC(stop)
      val sources = wiring.sources(userAgent, credentials)
      val engine = Engine(sources, event => wiring.tell(event.text), publishing)
      // A failure is told here, so a stop asked for during the write that failed keeps its status.
      val outcome =
        try status(engine.run(options, decisions, wiring.stdout), wiring.tell)
        catch case NonFatal(e) => failed(e, wiring.tell)
      stop.stoppedWith.getOrElse(outcome)
    finally publishing.foreach(_.close())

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
