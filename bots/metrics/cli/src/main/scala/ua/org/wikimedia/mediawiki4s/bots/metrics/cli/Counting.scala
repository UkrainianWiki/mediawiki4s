package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.file.Path
import java.time.Instant

import scala.jdk.DurationConverters.*

import sttp.client4.Backend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{PublishedSource, ReadReport}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{
  Engine,
  Options,
  Outcome,
  RunControl,
  RunEvent
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.ReadPublished
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget.AskPublished
import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryFiles
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.replicas.{Access, Replicas}
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** One count over Wikimedia's wikis, as the command line and the page both run it. It only reads
  * them, logged in when credentials are set.
  */
private[cli] object Counting:

  /** A wiki id of the register that leads elsewhere: a slip in it must not send the credentials to
    * whoever has that address.
    */
  private final class NotAWikimediaWiki extends WikiRefused

  /** An address, which the unified accounts give for each of their wikis, that would carry the
    * credentials in the clear.
    */
  private final class NotHttps extends WikiRefused

  private val SecureScheme = "https"

  /** The User-Agent of a count, of the command line or the page: that of `env`, else one that names
    * the project's page as the contact.
    */
  def agent(env: Map[String, String]): UserAgent = BotConfig.userAgent("metrics", env)

  /** Why nothing can be counted with `env`: its User-Agent names no contact, so every wiki would be
    * refused.
    */
  def cannotCount(env: Map[String, String]): Option[String] =
    Option.when(!agent(env).hasContact)(
      "set MEDIAWIKI4S_USER_AGENT with an operator contact"
    )

  /** Counts what `options` ask for with a backend of its own, closed however the count ends. A
    * wrong use ends it with a `UsageError` before the backend is made.
    *
    * @param env
    *   the environment that the contact and the credentials are read from, and how the wikis'
    *   replicas are reached, when the count may read them
    * @param source
    *   chooses by the environment where the history files are, when the count may use them; an
    *   `IllegalArgumentException` says what is wrong with it, and nothing is then counted
    * @param tell
    *   what the count is doing; it is called from several threads at once
    * @param warn
    *   what the wikis warn of
    * @param control
    *   by which a person skips activities or puts them off, for the page
    */
  def run(
      options: Options,
      env: Map[String, String],
      source: Map[String, String] => DumpSource,
      backend: () => Backend[Identity],
      tell: RunEvent => Unit,
      warn: String => Unit,
      control: Option[RunControl]
  ): Outcome =
    // Said once, before anything is written.
    cannotCount(env).foreach(why => throw UsageError(why))
    chosen(options, env, source) match
      case Left(why) =>
        tell(RunEvent.NoHistory(why))
        Outcome.NoHistory(why)
      case Right(dumps) =>
        access(options, env) match
          case Left(why) =>
            tell(RunEvent.NoReplicas(why))
            Outcome.NoReplicas(why)
          case Right(replicas) =>
            counted(options, env, dumps, replicas, backend, tell, warn, control)

  /** Reads a published report as [[askPublished]] does. */
  def readPublished(env: Map[String, String], backend: () => Backend[Identity]): ReadPublished =
    val ask = askPublished(env, backend)
    (page, year, workbook) => ask(ReadReport.of(_, page, year, workbook))

  /** Asks for pages and sheets, each time with a backend of its own, closed however that ends. No
    * credentials are used. Without a contact in `env` no page must be asked for ([[cannotCount]]).
    */
  def askPublished(env: Map[String, String], backend: () => Backend[Identity]): AskPublished =
    new AskPublished:
      def apply[A](use: PublishedSource => A): A =
        val connected = backend()
        try use(PublishedFetch(connected, agent(env)))
        finally connected.close()

  private def access(options: Options, env: Map[String, String]): Either[String, Option[Access]] =
    if options.replicas then ReplicaChoice.of(env, Path.of(sys.props("user.home")))
    else Right(None)

  /** Where the history files are; a count without them asks nothing of the site it is given. */
  private def chosen(
      options: Options,
      env: Map[String, String],
      source: Map[String, String] => DumpSource
  ): Either[String, DumpSource] =
    if options.history == HistoryChoice.Off then Right(DumpSource.site(env))
    else
      try Right(source(env))
      catch case e: IllegalArgumentException => Left(HistorySource.misplaced(e.getMessage))

  /** Whether the history files are to come from a folder, as `source` finds it in `env`: also from
    * one that cannot be used, for which a count refuses.
    */
  def readsFolder(env: Map[String, String], source: Map[String, String] => DumpSource): Boolean =
    try
      source(env) match
        case _: DumpSource.Site   => false
        case _: DumpSource.Folder => true
    catch case _: IllegalArgumentException => true

  private def counted(
      options: Options,
      env: Map[String, String],
      dumps: DumpSource,
      replicas: Option[Access],
      backend: () => Backend[Identity],
      tell: RunEvent => Unit,
      warn: String => Unit,
      control: Option[RunControl]
  ): Outcome =
    val userAgent = agent(env)
    val credentials = Credentials.from(env)
    val connected = backend()
    try
      val http = Http(connected, userAgent, wait => Thread.sleep(wait.toMillis))
      val history = HistorySource(HistoryFiles(http, dumps), tell)
      // The wikis' own answers, below those that the bot has read into its types: a new version of
      // the bot, whose types have changed, is given them without a request.
      val answers =
        AnswerCache(
          options.cache,
          Option.unless(options.keep)(CachedReads.MaxAge.toScala),
          () => Instant.now()
        )
      val live =
        LiveReads(
          opening(credentials, userAgent, answers.over(connected), warn),
          HashtagTool(http),
          Some(answers)
        )
      val reads = replicas.fold[Wikis](live) { access =>
        tell(RunEvent.ReplicasUsed(ReplicaChoice.line(access)))
        ReplicaReads(live, Replicas(access), live.titles, live.creations, () => Instant.now())
      }
      try
        val now = () => Instant.now()
        // They tell only the page how far a count is, which alone gives a control.
        val patience = control.map(_ => Engine.SizesPatience)
        Engine(reads, history, tell, now, patience, control).run(options)
      finally live.close()
    finally connected.close()

  /** Opens a wiki to read, logged in when there are credentials; it refuses, before anything is
    * sent, a host that is not Wikimedia's and an address that is not https.
    */
  def opening(
      credentials: Option[Credentials],
      userAgent: UserAgent,
      backend: Backend[Identity],
      warn: String => Unit
  )(site: Site): ReadingSite =
    if !site.endpoint.host.exists(Site.isWikimediaHost) then throw NotAWikimediaWiki()
    if !site.endpoint.scheme.contains(SecureScheme) then throw NotHttps()
    Sites.reader(credentials, BotConfig.forSite(site, userAgent, warn), backend)
