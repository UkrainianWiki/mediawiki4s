package ua.org.wikimedia.mediawiki4s.bots.ui

import sttp.client4.Backend
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, Site}
import ua.org.wikimedia.mediawiki4s.session.*
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}

/** Signing in through an OAuth 2 server that issues for the accounts of `site`.
  *
  * @param tell
  *   takes the wiki's warnings, each a code and a module
  */
final class WikimediaSignIn(
    clientId: String,
    restEndpoint: Uri,
    site: Site,
    userAgent: UserAgent,
    backend: Backend[Identity],
    tell: String => Unit
)(using ApiRuntime[Identity])
    extends SignInFlow:

  private val client = OAuth2Client[Identity](clientId, restEndpoint, userAgent, backend)

  def authorize(redirect: Uri): OAuth2Authorization = client.authorize(redirect)

  def exchange(authorization: OAuth2Authorization, code: String): OAuth2Tokens =
    client.exchange(authorization, code)

  def refresh(refreshToken: String): OAuth2Tokens = client.refresh(refreshToken)

  def nameOf(credentials: Credentials): String =
    val wiki = Wiki(BotConfig.forSite(site, userAgent, tell), backend)
    wiki.session.login(credentials).user.wire

object WikimediaSignIn:

  /** The project's OAuth 2 consumer on Meta. It is public by its kind, and empty until the
    * organisation has registered it: then the page offers no sign-in.
    */
  private val ProjectClientId = ""

  /** The variable that names another consumer, such as one under test. */
  val ClientIdVariable: String = "MEDIAWIKI4S_OAUTH2_CLIENT_ID"

  /** The consumer to sign in with: the environment's, else the project's; none without either. */
  def clientId(env: Map[String, String]): Option[String] =
    env.get(ClientIdVariable).map(_.trim).filter(_.nonEmpty).orElse {
      Option.when(ProjectClientId.nonEmpty)(ProjectClientId)
    }

  /** Signing in with a Wikimedia account, through Meta. */
  def apply(
      clientId: String,
      userAgent: UserAgent,
      backend: Backend[Identity],
      tell: String => Unit
  )(using ApiRuntime[Identity]): WikimediaSignIn =
    new WikimediaSignIn(
      clientId,
      OAuth2Client.Wikimedia,
      Site.wikimediaWiki("meta.wikimedia"),
      userAgent,
      backend,
      tell
    )
