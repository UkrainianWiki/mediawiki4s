package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.time.Instant

import scala.util.control.NonFatal

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.*
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryFiles, HistoryStore}
import ua.org.wikimedia.mediawiki4s.dumps.{CacheFolder, Http}
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** The entry point. Everything it says goes to the standard error; the report goes to `--out`. It
  * only reads the wikis, logged in when credentials are set.
  */
object Main:

  /** A wiki id of the register that leads elsewhere: a slip in it must not send the credentials to
    * whoever has that address.
    */
  private final class NotAWikimediaWiki extends IllegalArgumentException

  /** An address, which the unified accounts give for each of their wikis, that would carry the
    * credentials in the clear.
    */
  private final class NotHttps extends IllegalArgumentException

  private val SecureScheme = "https"
  private val CacheName = "metrics"

  def main(args: Array[String]): Unit =
    // The texts of the report are read here, before anything is counted.
    val parsed =
      try CommandLine.parse(args.toVector, CacheFolder.of(CacheName, sys.env))
      catch
        case e: MessagesNotRead =>
          tell(e.getMessage)
          sys.exit(ExitStatus.Failed.code)
    parsed match
      case Left(stop) =>
        tell(stop.text)
        sys.exit((if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage).code)
      case Right(options) =>
        sys.exit(run(options, sys.env, () => DefaultSyncBackend(), tell).code)

  private def tell(line: String): Unit = System.err.print(line + "\n")

  /** A run with the environment and the backend given, telling through `tell`, and its exit status:
    * 0 when done, 1 when the report is incomplete or the run failed, 2 when it was refused.
    */
  private[cli] def run(
      options: Options,
      env: Map[String, String],
      backend: () => Backend[Identity],
      tell: String => Unit
  ): ExitStatus =
    try
      val userAgent = UserAgent.from(env)
      // Every wiki would refuse it, so it is said once and nothing is written.
      if !userAgent.hasContact then
        throw UsageError("set MEDIAWIKI4S_USER_AGENT with an operator contact")
      val credentials = Credentials.from(env)
      val connected = backend()
      try
        val http = Http(connected, userAgent, wait => Thread.sleep(wait.toMillis))
        val tool = HashtagTool(http)
        val store = HistoryStore(HistoryStore.defaultFolder(env))
        val events: RunEvent => Unit = _.line.foreach(tell)
        val history = HistorySource(HistoryFiles(http, store), store, events)
        val reads = LiveReads(opening(credentials, userAgent, connected, tell), tool)
        try status(Engine(reads, history, events, () => Instant.now()).run(options))
        finally reads.close()
      finally connected.close()
    catch
      case e: UsageError =>
        tell(e.getMessage)
        ExitStatus.Usage
      case NonFatal(e) =>
        tell(SafeError.describe(e))
        ExitStatus.Failed

  /** Opens a wiki to read, logged in when there are credentials; it refuses, before anything is
    * sent, a host that is not Wikimedia's and an address that is not https.
    */
  private[cli] def opening(
      credentials: Option[Credentials],
      userAgent: UserAgent,
      backend: Backend[Identity],
      tell: String => Unit
  )(site: Site): ReadingSite =
    if !site.endpoint.host.exists(Site.isWikimediaHost) then throw NotAWikimediaWiki()
    if !site.endpoint.scheme.contains(SecureScheme) then throw NotHttps()
    Sites.reader(credentials, BotConfig.forSite(site, userAgent, tell), backend)

  private def status(outcome: Outcome): ExitStatus = outcome match
    case Outcome.Done                              => ExitStatus.Ok
    case Outcome.Incomplete                        => ExitStatus.Failed
    case Outcome.Refused(_) | Outcome.NoHistory(_) => ExitStatus.Usage
