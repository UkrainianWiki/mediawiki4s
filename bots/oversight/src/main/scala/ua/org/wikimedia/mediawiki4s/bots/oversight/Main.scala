package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import sttp.client4.Backend
import sttp.client4.DefaultSyncBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.cli.CtrlC
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.cli.Terminal
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** The bot's entry point: the options, the credentials from the environment, the console, one
  * logged-in `Wiki` per site (several where the operator has `noratelimit`), an anonymous one per
  * site, and the central wiki with `--global` or `--lock`; every session it opened is logged out at
  * the end.
  */
object Main:

  def main(args: Array[String]): Unit =
    sys.exit(guarded(run(args.toVector), System.err.println).code)

  /** `body`'s exit code; anything that leaves it (a fatal error, or an error the run did not turn
    * into a result) is printed to `err` as `stopped: {class}` ([[SafeError.describe]]) and exits
    * with [[ExitCode.SomethingLeft]], so that nothing from the main thread reaches the JVM's
    * default handler, which would print the message and the stack trace.
    */
  private[oversight] def guarded(body: => ExitCode, err: String => Unit): ExitCode =
    try body
    catch
      case e: Throwable =>
        err(s"stopped: ${SafeError.describe(e)}")
        ExitCode.SomethingLeft

  /** The console's edge: what cannot start the run is printed to the standard error here, and every
    * outcome becomes an [[ExitCode]] here and nowhere else.
    */
  private def run(args: Vector[String]): ExitCode =
    this.options(args, System.err.println) match
      case Left(code)     => code
      case Right(options) =>
        Credentials.fromEnv match
          case None =>
            refuse(
              "set MEDIAWIKI4S_BOT_USER and MEDIAWIKI4S_BOT_PASSWORD, MEDIAWIKI4S_OAUTH2_TOKEN, " +
                "or MEDIAWIKI4S_ACCOUNT_USER and MEDIAWIKI4S_ACCOUNT_PASSWORD"
            )
          case Some(credentials) =>
            val terminal =
              try Some(Terminal.system)
              catch case _: UsageError => None
            terminal match
              case None if options.stringsFile.isDefined =>
                refuse(
                  "no console: the strings come from the file, but the confirmations need a console"
                )
              case None    => refuse("no console: the strings are typed with the echo off")
              case Some(t) =>
                val operator = ConsoleOperator(t)
                // Ctrl-C inside a write window lets the writes in flight end; elsewhere, or
                // pressed again, it quits at once.
                val stop = StopSignal()
                CtrlC.install(stop, () => operator.stopping(), code => sys.exit(code))
                val result =
                  try withOperator(options, credentials, operator, t, stop)
                  catch
                    case e: UsageError =>
                      val refused = RunResult.Refused(UsageProblem.Usage(e.getMessage))
                      operator.finished(refused)
                      refused
                ExitCode.of(result)

  /** `lines` on the standard error: a run that could not start. */
  private def refuse(lines: String*): ExitCode =
    refuseTo(System.err.println)(lines*)

  /** `lines` on `err`: a run that could not start. */
  private def refuseTo(err: String => Unit)(lines: String*): ExitCode =
    lines.foreach(err)
    ExitCode.Usage

  /** The options of `args`, or the usage error and the usage printed to `err` and
    * [[ExitCode.Usage]].
    */
  private[oversight] def options(
      args: Vector[String],
      err: String => Unit
  ): Either[ExitCode, Options] =
    Options.parse(args).left.map(message => refuseTo(err)(message, Options.Usage))

  private def withOperator(
      options: Options,
      credentials: Credentials,
      operator: Operator,
      terminal: Terminal,
      stop: StopSignal
  ): RunResult =
    val userAgent = UserAgent.fromEnv
    val backend = DefaultSyncBackend()
    def config(site: Site) = BotConfig.forSite(site, userAgent, terminal.println)
    val opened = ConcurrentLinkedQueue[OpenSite]()
    // A refused central configuration (a Wikimedia host without a contact) still closes the
    // backend below.
    try
      val central = Option.when(options.global || options.lock)(
        LoggingInCentral(credentials, config(options.central), backend)
      )
      try run(options, operator, credentials, config, backend, opened, central, stop)
      finally central.foreach(_.logOut())
    finally
      opened.asScala.foreach(o => (o.wiki +: o.writers).distinct.foreach(logOut))
      try backend.close()
      catch case NonFatal(_) => ()

  private def run(
      options: Options,
      operator: Operator,
      credentials: Credentials,
      config: Site => WikiConfig,
      backend: Backend[Identity],
      opened: ConcurrentLinkedQueue[OpenSite],
      central: Option[LoggingInCentral],
      stop: StopSignal
  ): RunResult =
    Run(
      options,
      operator,
      site =>
        val o = Sites.open(site, credentials, config(site), backend, options.writers)
        opened.add(o)
        o
      ,
      site => WikiSiteReader(site, Sites.anonymous(config(site), backend)),
      central,
      o =>
        o.writers.indices.toVector.map(i =>
          WikiSiteReader(o.site, if i == 0 then o.wiki else o.writers(i))
        ),
      o => o.writers.map(WikiSiteWriter(o.site, _)),
      stop,
      () => Instant.now()
    )

  private def logOut(wiki: Wiki[Identity]): Unit =
    try wiki.session.logout
    catch case NonFatal(_) => ()

  /** The central wiki, logged in at its first use. */
  private final class LoggingInCentral(
      credentials: Credentials,
      config: WikiConfig,
      backend: Backend[Identity]
  ) extends Central:
    // Constructing a wiki sends nothing, and logging out one that never logged in sends nothing.
    private val wiki = Wiki(config, backend)

    // A failed login leaves it unset, so the next use logs in again.
    private lazy val central: WikiCentral =
      wiki.session.login(credentials): Unit
      WikiCentral(wiki)

    def account(name: String): Option[GlobalAccount] = central.account(name)
    def rights: Set[String] = central.rights
    def lock(name: String, hide: Boolean, reason: String): Outcome =
      central.lock(name, hide, reason)
    def logOut(): Unit = Main.logOut(wiki)
