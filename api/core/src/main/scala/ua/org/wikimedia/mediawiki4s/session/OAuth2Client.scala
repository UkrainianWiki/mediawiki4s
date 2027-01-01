package ua.org.wikimedia.mediawiki4s.session

import java.nio.charset.StandardCharsets.{US_ASCII, UTF_8}
import java.security.{MessageDigest, SecureRandom}
import java.time.Instant
import java.util.Base64

import scala.concurrent.duration.{FiniteDuration, SECONDS}
import scala.util.Try
import scala.util.control.NonFatal

import sttp.client4.*
import sttp.model.Uri
import sttp.model.Uri.UriContext
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.{DecodeError, HttpError, LoginFailed, UserAgent}

/** The OAuth 2 authorisation-code flow with PKCE (RFC 7636) for a public client: a program that
  * people run themselves and that therefore holds no secret, registered without "Client is
  * confidential". The wiki needs the extension OAuth.
  *
  * The program sends the person to the [[OAuth2Authorization.address]] of [[authorize]], receives
  * the redirect ([[OAuth2Authorization.read]]) and trades its code for tokens with [[exchange]];
  * [[OAuth2Tokens.credentials]] then logs in any wiki the client is registered for. An access token
  * expires (after 4 hours on Wikimedia); [[refresh]] gives the next ones, which MediaWiki answers
  * to a public client since 1.46.
  *
  * Nothing is sent twice: a request that fails in transport may be made again by the caller, a
  * refused one not.
  *
  * @param clientId
  *   the client application key, which is public
  * @param restEndpoint
  *   the `rest.php` of the wiki the client is registered on ([[OAuth2Client.Wikimedia]])
  */
final class OAuth2Client[F[_]](
    clientId: String,
    restEndpoint: Uri,
    userAgent: UserAgent,
    backend: Backend[F]
):
  import OAuth2Client.*

  private given sttp.monad.MonadError[F] = backend.monad

  /** A new authorisation, with a state and a verifier of its own. The server accepts `redirect`
    * when it is the registered address; one on `http://127.0.0.1` may differ from it in the port,
    * which a program that listens for the redirect picks as it starts.
    */
  def authorize(redirect: Uri): OAuth2Authorization =
    OAuth2Authorization(clientId, restEndpoint, redirect, random(), random())

  /** The tokens for the `code` that the redirect of `authorization` brought. A refusal fails with
    * `LoginFailed`, its `result` the server's code (`invalid_grant` for a code that is used or too
    * old).
    */
  def exchange(authorization: OAuth2Authorization, code: String): F[OAuth2Tokens] =
    tokens(
      "grant_type" -> "authorization_code",
      "client_id" -> clientId,
      "code" -> code,
      "redirect_uri" -> authorization.redirect.toString,
      "code_verifier" -> authorization.verifier
    )

  /** New tokens for a refresh token. They bring a new refresh token, which is to be kept in place
    * of this one: MediaWiki takes the old one for ten minutes more. One that has expired or was
    * revoked fails with `LoginFailed("invalid_grant", …)`: the person has to sign in again.
    */
  def refresh(refreshToken: String): F[OAuth2Tokens] =
    tokens(
      "grant_type" -> "refresh_token",
      "client_id" -> clientId,
      "refresh_token" -> refreshToken
    )

  private def tokens(form: (String, String)*): F[OAuth2Tokens] =
    val request = basicRequest
      .header("User-Agent", userAgent.value)
      .response(asStringAlways)
      .body(form, "utf-8")
      .post(restEndpoint.addPath("oauth2", "access_token"))
      .followRedirects(false)
    for
      response <- backend.send(request)
      found <- read(response).fold(backend.monad.error, backend.monad.unit)
    yield found

object OAuth2Client:

  /** The endpoint of Wikimedia's wikis, whose clients are registered on Meta. */
  val Wikimedia: Uri = uri"https://meta.wikimedia.org/w/rest.php"

  /** 256 bits, the length RFC 7636 recommends for a verifier. */
  private val RandomBytes = 32
  private val source = SecureRandom()

  private[session] def base64(bytes: Array[Byte]): String =
    Base64.getUrlEncoder.withoutPadding.encodeToString(bytes)

  private def random(): String =
    val bytes = new Array[Byte](RandomBytes)
    source.nextBytes(bytes)
    base64(bytes)

  private def read(response: Response[String]): Either[Throwable, OAuth2Tokens] =
    val json = Try(ujson.read(response.body).obj).toOption
    if response.code.isSuccess then
      try
        val body = json.getOrElse(throw IllegalArgumentException("not a JSON object"))
        Right(
          OAuth2Tokens(
            body("access_token").str,
            body.get("refresh_token").map(_.str),
            body.get("expires_in").map(seconds => FiniteDuration(seconds.num.toLong, SECONDS))
          )
        )
      catch
        // Neither the answer nor what the reader says of it, which may quote a token.
        case NonFatal(e) =>
          val cause = IllegalArgumentException(e.getClass.getSimpleName)
          Left(DecodeError("the token endpoint's answer cannot be read", cause))
    else
      val refusal =
        for
          body <- json
          error <- body.get("error").flatMap(_.strOpt)
        yield LoginFailed(error, body.get("error_description").flatMap(_.strOpt))
      Left(refusal.getOrElse(notAnswered(response)))

  private def notAnswered(response: Response[String]): HttpError =
    val retryAfter =
      response.header("Retry-After").flatMap(HttpError.parseRetryAfter(_, Instant.now()))
    HttpError(response.code.code, retryAfter, "")

/** One request for a person's authorisation, made by [[OAuth2Client.authorize]]. Its text shows
  * neither its state nor its verifier.
  *
  * @param redirect
  *   where the wiki sends the person back to
  */
final class OAuth2Authorization private[session] (
    clientId: String,
    restEndpoint: Uri,
    val redirect: Uri,
    state: String,
    private[session] val verifier: String
):

  /** The page to open in the person's browser. */
  val address: Uri =
    val digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(US_ASCII))
    restEndpoint
      .addPath("oauth2", "authorize")
      .addParams(
        "response_type" -> "code",
        "client_id" -> clientId,
        "redirect_uri" -> redirect.toString,
        "state" -> state,
        "code_challenge" -> OAuth2Client.base64(digest),
        "code_challenge_method" -> "S256"
      )

  /** What the decoded query `parameters` of a request to [[redirect]] say. A code counts only with
    * this authorisation's state. A refusal also counts without any state, since MediaWiki sends
    * none when the person cancels; another's state never counts.
    */
  def read(parameters: Map[String, String]): OAuth2Answer =
    val sent = parameters.get("state")
    val ours = sent.exists(s => MessageDigest.isEqual(s.getBytes(UTF_8), state.getBytes(UTF_8)))
    (parameters.get("error"), parameters.get("code")) match
      case (Some(error), _) if ours || sent.isEmpty =>
        OAuth2Answer.Refused(LoginFailed(error, parameters.get("error_description")))
      case (None, Some(code)) if ours => OAuth2Answer.Code(code)
      case _                          => OAuth2Answer.NotOurs

  override def toString: String = "OAuth2Authorization(***)"

/** What a request to the redirect's address says ([[OAuth2Authorization.read]]). */
enum OAuth2Answer:

  /** The person agreed: the code to give to [[OAuth2Client.exchange]], once. */
  case Code(value: String)

  /** The person or the wiki refused. */
  case Refused(error: LoginFailed)

  /** It does not belong to the authorisation, which goes on waiting. */
  case NotOurs

  override def toString: String = this match
    case Code(_)        => "Code(***)"
    case Refused(error) => s"Refused($error)"
    case NotOurs        => "NotOurs"

/** The tokens of a person who agreed. Its text shows none of them.
  *
  * @param refreshToken
  *   gives the next tokens ([[OAuth2Client.refresh]]); it lets its holder act as the person for as
  *   long as it lives, so it is kept like a password
  * @param expiresIn
  *   how long the access token lives, when the wiki says it
  */
final class OAuth2Tokens(
    val accessToken: String,
    val refreshToken: Option[String],
    val expiresIn: Option[FiniteDuration]
):

  /** What logs a session in with the access token. */
  def credentials: Credentials.OAuth2 = Credentials.OAuth2(accessToken)

  override def toString: String = "OAuth2Tokens(***)"
