package ua.org.wikimedia.mediawiki4s.session

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.model.Uri
import sttp.model.Uri.UriContext
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.testkit.{Reply, ScriptedBackend, Step}
import ua.org.wikimedia.mediawiki4s.{DecodeError, HttpError, LoginFailed, UserAgent}

/** The authorisation-code flow of a public client. The answers are written by hand from
  * `BearerTokenResponse` and `OAuthServerException` of league/oauth2-server 9.5.0, which
  * MediaWiki's extension OAuth answers through, with synthetic values.
  */
class OAuth2ClientSpec extends AnyFlatSpec with Matchers:

  private val clientId = "0123456789abcdef0123456789abcdef"
  private val rest = uri"https://example.org/w/rest.php"
  private val redirect = uri"http://127.0.0.1:40123/signed-in"
  private val agent = UserAgent("Example/1.0 (https://example.org)")

  // RFC 7636, appendix B.
  private val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
  private val challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
  private val authorization =
    OAuth2Authorization(clientId, rest, redirect, "example-state", verifier)

  private val tokens =
    """{"token_type":"Bearer","expires_in":14400,"access_token":"example.access",""" +
      """"refresh_token":"example-refresh"}"""

  private def client(backend: ScriptedBackend[Identity]): OAuth2Client[Identity] =
    OAuth2Client(clientId, rest, agent, backend)

  private def exchanged(reply: Reply): ScriptedBackend[Identity] =
    ScriptedBackend.sync(
      Step.exact(
        "grant_type" -> "authorization_code",
        "client_id" -> clientId,
        "code" -> "example-code",
        "redirect_uri" -> "http://127.0.0.1:40123/signed-in",
        "code_verifier" -> verifier
      )(reply)
    )

  "an authorisation" should "ask for a code with the challenge of its verifier" in {
    val address = authorization.address
    address.copy(querySegments = Nil).toString shouldBe
      "https://example.org/w/rest.php/oauth2/authorize"
    address.params.toMap shouldBe Map(
      "response_type" -> "code",
      "client_id" -> clientId,
      "redirect_uri" -> "http://127.0.0.1:40123/signed-in",
      "state" -> "example-state",
      "code_challenge" -> challenge,
      "code_challenge_method" -> "S256"
    )
  }

  it should "be another one each time" in {
    val asked = client(ScriptedBackend.sync())
    def made(name: String): Set[Option[String]] =
      Vector.fill(20)(asked.authorize(redirect).address.params.get(name)).toSet
    made("state") should have size 20
    made("code_challenge") should have size 20
  }

  it should "read a redirect's code only with its own state" in {
    authorization.read(Map("code" -> "example-code", "state" -> "example-state")) shouldBe
      OAuth2Answer.Code("example-code")
    authorization.read(Map("code" -> "example-code", "state" -> "other")) shouldBe
      OAuth2Answer.NotOurs
    authorization.read(Map("code" -> "example-code")) shouldBe OAuth2Answer.NotOurs
    authorization.read(Map("state" -> "example-state")) shouldBe OAuth2Answer.NotOurs
    authorization.read(Map.empty) shouldBe OAuth2Answer.NotOurs
  }

  it should "read a refusal with its state or, as MediaWiki sends a cancelled one, without" in {
    val refused = OAuth2Answer.Refused(LoginFailed("unauthorized_client", Some("Not approved")))
    val sent = Map("error" -> "unauthorized_client", "error_description" -> "Not approved")
    authorization.read(sent) shouldBe refused
    authorization.read(sent + ("state" -> "example-state")) shouldBe refused
    authorization.read(sent + ("state" -> "other")) shouldBe OAuth2Answer.NotOurs
  }

  "exchange" should "post the code with the verifier and no secret, and give the tokens" in {
    val backend = exchanged(Reply.json(tokens))
    val found = client(backend).exchange(authorization, "example-code")
    found.accessToken shouldBe "example.access"
    found.refreshToken shouldBe Some("example-refresh")
    found.expiresIn shouldBe Some(4.hours)
    found.credentials shouldBe Credentials.OAuth2("example.access")
    backend.assertExhausted()
    val sent = backend.sent.head
    sent.method shouldBe "POST"
    sent.uri shouldBe "https://example.org/w/rest.php/oauth2/access_token"
    sent.headers("content-type") should startWith("application/x-www-form-urlencoded")
    sent.headers("user-agent") shouldBe agent.value
    sent.followRedirects shouldBe false
  }

  it should "give tokens without a refresh token or a lifetime where the wiki sends none" in {
    val backend = exchanged(Reply.json("""{"token_type":"Bearer","access_token":"a"}"""))
    val found = client(backend).exchange(authorization, "example-code")
    found.refreshToken shouldBe None
    found.expiresIn shouldBe None
  }

  "refresh" should "post the refresh token with the client's id alone" in {
    val backend = ScriptedBackend.sync(
      Step.exact(
        "grant_type" -> "refresh_token",
        "client_id" -> clientId,
        "refresh_token" -> "example-old"
      )(Reply.json(tokens))
    )
    client(backend).refresh("example-old").refreshToken shouldBe Some("example-refresh")
    backend.assertExhausted()
  }

  it should "fail with the server's reason when it refuses" in {
    val body =
      """{"error":"invalid_grant","error_description":"The refresh token is invalid.",""" +
        """"hint":"Token has been revoked","message":"The refresh token is invalid."}"""
    val failed = the[LoginFailed] thrownBy refused(Reply.status(400, body))
    failed.result shouldBe "invalid_grant"
    failed.reason shouldBe Some("The refresh token is invalid.")
  }

  it should "tell an answer that is not the token endpoint's by its status" in {
    val down = the[HttpError] thrownBy
      refused(Reply.status(503, "<p>down</p>", Seq("Retry-After" -> "7")))
    down.status shouldBe 503
    down.retryAfter shouldBe Some(7.seconds)
    val moved = Reply.status(302, "", Seq("Location" -> "https://example.org/?token=example"))
    val redirected = the[HttpError] thrownBy refused(moved)
    redirected.status shouldBe 302
    redirected.toString should not include "example.org"
  }

  it should "tell an answer it cannot read without a word of it" in {
    Seq("""{"access_token":7}""", """{"token_type":"Bearer"}""", "secret-token", "[]").foreach {
      body =>
        val failed = the[DecodeError] thrownBy refused(Reply.json(body))
        s"${failed.toString} ${failed.getCause}" should not include "secret"
    }
  }

  private def refused(reply: Reply): OAuth2Tokens =
    val backend = ScriptedBackend.sync(
      Step.exact(
        "grant_type" -> "refresh_token",
        "client_id" -> clientId,
        "refresh_token" -> "example-old"
      )(reply)
    )
    client(backend).refresh("example-old")

  "the flow's values" should "show no secret" in {
    val found = client(exchanged(Reply.json(tokens))).exchange(authorization, "example-code")
    val shown = s"$found $authorization ${OAuth2Answer.Code("example-code")}"
    Seq("example.access", "example-refresh", "example-code", "example-state", verifier, challenge)
      .foreach(secret => shown should not include secret)
  }

  "the Wikimedia endpoint" should "be Meta's" in {
    OAuth2Client.Wikimedia shouldBe uri"https://meta.wikimedia.org/w/rest.php"
  }
