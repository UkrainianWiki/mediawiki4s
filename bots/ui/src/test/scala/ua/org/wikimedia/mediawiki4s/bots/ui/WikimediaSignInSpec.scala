package ua.org.wikimedia.mediawiki4s.bots.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.model.Uri.UriContext
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.*

class WikimediaSignInSpec extends AnyFlatSpec with Matchers:

  private given ApiRuntime[Identity] = VirtualTime[Identity]

  "The account" should "be asked with the token, as whom the wiki takes it" in {
    val backend = ScriptedBackend.sync(TestSession.login().last)
    val flow = new WikimediaSignIn(
      "example-client",
      uri"https://example.org/w/rest.php",
      Site("example", TestWiki.config.endpoint),
      TestWiki.userAgent,
      backend,
      _ => ()
    )
    flow.nameOf(Credentials.OAuth2("example-access")) shouldBe TestSession.user.user.wire
    backend.sent.head.headers.get("authorization") shouldBe Some("Bearer example-access")
    backend.assertExhausted()
  }

  "Meta" should "be the wiki that is asked, and only with a contact" in {
    val flow =
      WikimediaSignIn("example-client", UserAgent("Example/1.0"), ScriptedBackend.sync(), _ => ())
    flow.authorize(uri"http://127.0.0.1:40123/signed-in").address.toString should
      startWith("https://meta.wikimedia.org/w/rest.php/oauth2/authorize?")
    a[UsageError] should be thrownBy flow.nameOf(Credentials.OAuth2("example-access"))
  }

  "The consumer" should "be the environment's when it names one" in {
    val project = WikimediaSignIn.clientId(Map.empty)
    WikimediaSignIn.clientId(Map(WikimediaSignIn.ClientIdVariable -> " example ")) shouldBe
      Some("example")
    WikimediaSignIn.clientId(Map(WikimediaSignIn.ClientIdVariable -> " ")) shouldBe project
  }
