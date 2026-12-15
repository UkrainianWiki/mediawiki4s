package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal
import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** The bot's entry point: the options, the credentials from the environment, the console, one
  * logged-in `Wiki` per site (several where the operator has `noratelimit`), an anonymous one per
  * site, and the central wiki with `--global` or `--lock`; every session it opened is logged out at
  * the end.
  */
object Main:

  def main(args: Array[String]): Unit = sys.exit(run(args.toVector).code)

  /** The console's edge: what cannot start the run is printed to the standard error here, and every
    * outcome becomes an [[ExitCode]] here and nowhere else.
    */
  private def run(args: Vector[String]): ExitCode =
    Options.parse(args) match
      case Left(message)  => refuse(message, Options.Usage)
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
                val result =
                  try withOperator(options, credentials, operator, t)
                  catch
                    case e: UsageError =>
                      val refused = RunResult.Refused(UsageProblem.Usage(e.getMessage))
                      operator.finished(refused)
                      refused
                ExitCode.of(result)

  /** `lines` on the standard error: a run that could not start. */
  private def refuse(lines: String*): ExitCode =
    lines.foreach(System.err.println)
    ExitCode.Usage

  private def withOperator(
      options: Options,
      credentials: Credentials,
      operator: Operator,
      terminal: Terminal
  ): RunResult =
    val userAgent = UserAgent.fromEnv
    val backend = DefaultSyncBackend()
    def config(site: Site) = BotConfig.forSite(site, userAgent, terminal.println)
    val opened = ConcurrentLinkedQueue[OpenSite]()
    var central = Option.empty[LoggingInCentral]
    try
      // A refused central configuration (a Wikimedia host without a contact) still closes the
      // backend below.
      central = Option.when(options.global || options.lock)(
        LoggingInCentral(credentials, config(options.central), backend)
      )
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
        Parallel.threads,
        () => Instant.now()
      )
    finally
      opened.asScala.foreach(o => (o.wiki +: o.writers).distinct.foreach(logOut))
      central.foreach(_.logOut())
      try backend.close()
      catch case NonFatal(_) => ()

  private def logOut(wiki: Wiki[Identity]): Unit =
    try wiki.session.logout
    catch case NonFatal(_) => ()

  /** The central wiki, logged in at its first use. */
  private final class LoggingInCentral(
      credentials: Credentials,
      config: WikiConfig,
      backend: Backend[Identity]
  ) extends Central[Identity]:
    private var session: Option[Wiki[Identity]] = None
    private var port: Option[WikiCentral[Identity]] = None

    private def central: WikiCentral[Identity] = port.getOrElse {
      val wiki = Wiki(config, backend)
      val _ = wiki.session.login(credentials)
      session = Some(wiki)
      val opened = WikiCentral(wiki)
      port = Some(opened)
      opened
    }

    def account(name: String): Option[GlobalAccount] = central.account(name)
    def rights: Set[String] = central.rights
    def lock(name: String, hide: Boolean, reason: String): Outcome =
      central.lock(name, hide, reason)
    def logOut(): Unit = session.foreach(Main.logOut)
