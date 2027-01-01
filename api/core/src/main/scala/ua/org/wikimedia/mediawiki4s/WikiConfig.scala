package ua.org.wikimedia.mediawiki4s

import java.util.Locale

import scala.concurrent.duration.*

import sttp.client4.*
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, RetryPolicy}

/** The User-Agent of a wiki's requests. */
final case class UserAgent(value: String):

  /** Whether the text names an operator: not the default, with an address, a URL or a user page. */
  def hasContact: Boolean =
    this != UserAgent.Default && Seq("@", "://", "User:").exists(value.contains)

object UserAgent:

  /** Names the project page only. A contact (a bot page or an address, as the Wikimedia User-Agent
    * policy asks) comes from MEDIAWIKI4S_USER_AGENT, never from the code, e.g.
    * `ExampleBot/1.0 (https://example.org/ExampleBot; bot@example.org)`.
    */
  val Default: UserAgent =
    UserAgent("mediawiki4s/0.1 (https://github.com/UkrainianWiki/mediawiki4s)")

  def from(env: Map[String, String]): UserAgent =
    env.get("MEDIAWIKI4S_USER_AGENT").filter(_.trim.nonEmpty).fold(Default)(UserAgent(_))

  def fromEnv: UserAgent = from(sys.env)

/** What a logged-in session asserts on every request: that it is logged in (`user`), or also that
  * the account has the `bot` right (`bot`). The wiki refuses a request whose assertion fails.
  */
enum AssertAs(val value: String):
  case User extends AssertAs("user")
  case Bot extends AssertAs("bot")

/** The configuration of one wiki.
  *
  * @param dryRun
  *   a write (`write = true`) is not sent: the pipeline passes it to `onDryRun` and answers with a
  *   marker that `ApiResponse.isDryRun` recognises, without taking a permit or waiting. Reads are
  *   sent as usual.
  * @param onDryRun
  *   receives each write a dry run does not send; by default it is logged by `logDryRun`.
  * @param assertAs
  *   the `assert` value every request carries while the wiki's session has credentials, also after
  *   a failed login.
  * @param anonymousWrites
  *   whether a write may be sent while no credentials are set. When `false` (the default), a
  *   request with `write = true` issued before any `login` or after `logout` fails inside `F` with
  *   `IllegalStateException` before a token is fetched or anything is sent, so a bot whose
  *   credentials are missing never edits anonymously (which would publish the host's address). A
  *   dry-run write is not affected, nor are the session's own requests.
  * @param readTimeout
  *   how long each attempt waits for the wiki's answer. An attempt that ends so counts as a failed
  *   connection: it is made again when `retry` allows, except a write, which the wiki may have
  *   done. The backend does the waiting: those on Java's `HttpClient` wait so for the headers and
  *   without a limit for the rest of the body.
  */
final case class WikiConfig(
    endpoint: Uri,
    userAgent: UserAgent = UserAgent.fromEnv,
    maxLag: Option[Int] = Some(WikiConfig.DefaultMaxLag),
    retry: RetryPolicy = RetryPolicy(),
    maxConcurrent: Int = 1,
    writeInterval: FiniteDuration = WikiConfig.DefaultWriteInterval,
    dryRun: Boolean = false,
    onWarning: ApiMessage => Unit = WikiConfig.logWarning,
    onDryRun: ApiRequest => Unit = WikiConfig.logDryRun,
    assertAs: AssertAs = AssertAs.User,
    anonymousWrites: Boolean = false,
    readTimeout: FiniteDuration = WikiConfig.DefaultReadTimeout
):
  require(
    maxConcurrent >= 1 && maxConcurrent <= WikiConfig.MostConcurrent,
    s"maxConcurrent must be 1 to ${WikiConfig.MostConcurrent}: $maxConcurrent"
  )
  require(readTimeout > Duration.Zero, s"readTimeout must be positive: $readTimeout")

object WikiConfig:

  private val DefaultMaxLag = 5

  private val DefaultWriteInterval = 10.seconds

  private val DefaultReadTimeout = 1.minute

  /** The most requests of one wiki in flight at once. */
  private val MostConcurrent = 3

  /** The configuration of a wiki whose API is at `https://{host}/w/api.php`. */
  def forHost(host: String): WikiConfig = WikiConfig(uri"https://$host/w/api.php")

  /** The name of the library's `System.Logger`. */
  private[mediawiki4s] val LoggerName = "ua.org.wikimedia.mediawiki4s"

  /** Logs a warning of the API through `System.Logger`. */
  val logWarning: ApiMessage => Unit = message =>
    System
      .getLogger(LoggerName)
      .log(System.Logger.Level.WARNING, s"${message.code}: ${message.text}")

  /** Logs `dryRunNotice` at level `INFO` through the logger of `logWarning`. */
  val logDryRun: ApiRequest => Unit = request =>
    System.getLogger(LoggerName).log(System.Logger.Level.INFO, dryRunNotice(request))

  /** The line `logDryRun` logs: the action and the names of the parameters and file parts. It
    * carries no value, because a value may be a token, a password or the text of an edit.
    */
  private[mediawiki4s] def dryRunNotice(request: ApiRequest): String =
    val (names, _) = request.params.unzip
    val shown = names ++ request.files.map(_.name)
    s"dry run: action=${request.action} was not sent; parameters: ${shown.mkString(", ")}"

  val WikimediaDomains: Set[String] = Set(
    "wikipedia.org",
    "wikimedia.org",
    "wiktionary.org",
    "wikibooks.org",
    "wikinews.org",
    "wikiquote.org",
    "wikisource.org",
    "wikiversity.org",
    "wikivoyage.org",
    "wikidata.org",
    "wikifunctions.org",
    "mediawiki.org"
  )

  /** Whether the host is a Wikimedia domain or a subdomain of one. */
  def isWikimediaHost(host: String): Boolean =
    val h = host.toLowerCase(Locale.ROOT)
    WikimediaDomains.exists(d => h == d || h.endsWith("." + d))
