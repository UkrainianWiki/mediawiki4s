package ua.org.wikimedia.mediawiki4s.bots.oversight

import scala.concurrent.duration.Duration
import sttp.client4.Backend
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{ContainerWiki, Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

/** One of the disposable wikis that `MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh
  * up` starts: wiki `n` (1 to 3), the bot's `Site` (id `w{n}`) and the credentials of the accounts
  * `setup.sh` creates there, read from the variables `scripts/mediawiki-container.sh env` exports
  * (those of [[ContainerWiki]], with the suffix `_{n}` for `n` of 2 or more). Its text shows the
  * wiki's number only.
  */
final class ContainerSite private[oversight] (val n: Int):
  private val suffix = if n == 1 then "" else s"_$n"

  /** `ExampleWiki`, `ExampleWiki2`, `ExampleWiki3`. */
  val siteName: String = ContainerWiki.SiteName + (if n == 1 then "" else n.toString)

  /** `MEDIAWIKI4S_CONTAINER_URL{suffix}`: for wiki 1 by default `http://localhost:8080/api.php`
    * ([[ContainerWiki.endpoint]]); for the others required, so a wiki that was not started fails at
    * once, naming the variable. A host that is not a loopback host is refused
    * ([[ContainerWiki.requireLoopback]]).
    */
  val endpoint: Uri =
    if n == 1 then ContainerWiki.endpoint
    else
      ContainerWiki.requireLoopback(Uri.unsafeParse(required("MEDIAWIKI4S_CONTAINER_URL" + suffix)))

  val site: Site = Site(s"w$n", endpoint)

  /** No `maxlag` and no pause between writes, as [[ContainerWiki.config]]: for staging and reading.
    */
  def config: WikiConfig =
    WikiConfig(endpoint, TestWiki.userAgent, maxLag = None, writeInterval = Duration.Zero)

  /** The oversighter `ExampleAdmin`'s bot password, the one the bot runs with. */
  def bot: Credentials.BotPassword =
    botPassword(ContainerWiki.BotUserVariable, ContainerWiki.BotPasswordVariable)

  /** `ExampleVandal`, without rights beyond a user's. */
  def vandal: Credentials.BotPassword =
    botPassword(ContainerWiki.VandalUserVariable, ContainerWiki.VandalPasswordVariable)

  /** The sysop `ExamplePatroller`. */
  def patroller: Credentials.BotPassword =
    botPassword(ContainerWiki.PatrollerUserVariable, ContainerWiki.PatrollerPasswordVariable)

  /** A wiki on this endpoint that has not logged in. */
  def anonymous(backend: Backend[Identity]): Wiki[Identity] = Wiki(config, backend)

  /** Fails unless the endpoint answers with [[siteName]]; call it before the first login or write.
    */
  def requireSiteName(backend: Backend[Identity]): Unit =
    ContainerWiki.requireSiteName(anonymous(backend), siteName)

  /** A wiki logged in with `credentials`, once the endpoint has answered with [[siteName]]. */
  def loggedIn(credentials: Credentials, backend: Backend[Identity]): Wiki[Identity] =
    val wiki = anonymous(backend)
    ContainerWiki.requireSiteName(wiki, siteName)
    wiki.session.login(credentials)
    wiki

  private def botPassword(user: String, password: String): Credentials.BotPassword =
    Credentials.BotPassword(required(user + suffix), required(password + suffix))

  /** The value of `name`; an `IllegalStateException` names a variable that is unset or blank, never
    * a value.
    */
  private def required(name: String): String =
    sys.env
      .get(name)
      .filterNot(_.isBlank)
      .getOrElse(throw IllegalStateException(s"$name is not set"))

  override def toString: String = s"ContainerSite($n)"

/** The three container wikis. */
object ContainerSites:

  /** How many wikis `MEDIAWIKI4S_CONTAINER_WIKIS=3` starts. */
  val Count: Int = 3

  /** Whether the third wiki's environment is set (`scripts/mediawiki-container.sh env` after
    * `MEDIAWIKI4S_CONTAINER_WIKIS=3 ... up`).
    */
  def started: Boolean = sys.env.get(s"MEDIAWIKI4S_CONTAINER_$Count").contains("1")

  /** Wiki `n`, 1 to [[Count]]. */
  def apply(n: Int): ContainerSite =
    require(n >= 1 && n <= Count, s"a container wiki is numbered 1 to $Count")
    new ContainerSite(n)

  /** The three wikis, each endpoint checked to be on a loopback host. */
  def all: Vector[ContainerSite] = (1 to Count).toVector.map(apply)
