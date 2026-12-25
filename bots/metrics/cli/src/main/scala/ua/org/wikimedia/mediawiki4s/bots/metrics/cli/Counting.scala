package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.time.Instant

import scala.jdk.DurationConverters.*

import sttp.client4.Backend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.*
import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryFiles, HistoryStore}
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

  private val AgentVariable = "MEDIAWIKI4S_USER_AGENT"

  /** `env` for the page, whose user may have no place to set a contact or not know how: without a
    * User-Agent of their own the requests name the project's page as the contact.
    */
  def ofPage(env: Map[String, String]): Map[String, String] =
    if env.get(AgentVariable).exists(_.trim.nonEmpty) then env
    else env + (AgentVariable -> ProjectAgent)

  private def ProjectAgent: String =
    // The version is in a packaged jar only.
    val version = Option(getClass.getPackage.getImplementationVersion).getOrElse("0")
    s"mediawiki4s-metrics/$version (https://github.com/UkrainianWiki/mediawiki4s)"

  /** Why nothing can be counted with `env`: every wiki would refuse a bot without a contact. */
  def cannotCount(env: Map[String, String]): Option[String] =
    Option.when(!UserAgent.from(env).hasContact)(
      s"set $AgentVariable with an operator contact"
    )

  /** Counts what `options` ask for with a backend of its own, closed however the count ends. A
    * wrong use ends it with a `UsageError` before the backend is made.
    *
    * @param env
    *   the environment that the contact and the credentials are read from
    * @param tell
    *   what the count is doing; it is called from several threads at once
    * @param warn
    *   what the wikis warn of
    */
  def run(
      options: Options,
      env: Map[String, String],
      backend: () => Backend[Identity],
      tell: RunEvent => Unit,
      warn: String => Unit
  ): Outcome =
    // Said once, before anything is written.
    cannotCount(env).foreach(why => throw UsageError(why))
    val userAgent = UserAgent.from(env)
    val credentials = Credentials.from(env)
    val connected = backend()
    try
      val http = Http(connected, userAgent, wait => Thread.sleep(wait.toMillis))
      val store = HistoryStore(HistoryStore.defaultFolder(env))
      val history = HistorySource(HistoryFiles(http, store), store, tell)
      // The wikis' own answers, below those that the bot has read into its types: a new version of
      // the bot, whose types have changed, is given them without a request.
      val answers =
        AnswerCache(
          options.cache,
          Option.unless(options.keep)(CachedReads.MaxAge.toScala),
          () => Instant.now()
        )
      val reads =
        LiveReads(
          opening(credentials, userAgent, answers.over(connected), warn),
          HashtagTool(http),
          Some(answers)
        )
      try Engine(reads, history, tell, () => Instant.now()).run(options)
      finally reads.close()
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
