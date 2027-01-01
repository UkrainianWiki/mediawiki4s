package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest}
import java.net.{SocketException, URI}
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import scala.collection.mutable.ArrayBuffer
import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import sttp.model.Uri
import sttp.model.Uri.UriContext
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.session.*
import ua.org.wikimedia.mediawiki4s.{LoginFailed, UserAgent}

class SignInSpec extends AnyFlatSpec with Matchers:

  private val lifetime = 4.hours

  /** A flow that answers as its functions are set, and one thread: what the sign-in starts runs
    * when [[Fixture.run]] is called.
    */
  private final class Fixture(keeps: Boolean, started: Boolean = true):
    val flow = new ScriptedFlow
    val told = ArrayBuffer.empty[String]
    val opened = ArrayBuffer.empty[URI]
    private val waiting = ArrayBuffer.empty[() => Unit]
    private val clock = AtomicReference(Instant.parse("2026-01-01T00:00:00Z"))
    def later(by: FiniteDuration): Unit = clock.updateAndGet(_.plusSeconds(by.toSeconds)): Unit
    val takes = AtomicReference(true)
    private val keeper = new Keeper:
      def keep(refreshToken: String): Boolean =
        told += s"keep $refreshToken"
        takes.get
      def forget(): Unit = told += "forget"
    val signIn = SignIn(
      flow,
      address => opened += address,
      Option.when(keeps)(keeper),
      work => waiting += work,
      () => clock.get
    )
    if keeps && started then signIn.nothingKept()

    /** Runs what was started, one after another, on this thread. */
    def run(): Unit =
      while waiting.nonEmpty do waiting.remove(0)()

    /** The person's browser comes back with `query` and the authorisation's own state. */
    def comeBack(query: String): Int =
      val asked = Uri(opened.last).params
      val state = asked.get("state").getOrElse("")
      val address = s"${asked.get("redirect_uri").getOrElse("")}?$query&state=$state"
      val client = HttpClient.newHttpClient()
      try
        val request = HttpRequest.newBuilder(URI.create(address)).build()
        client.send(request, BodyHandlers.discarding()).statusCode
      finally client.close()

    /** A whole sign-in: the browser comes back while the wait runs. */
    def signedIn(): Unit =
      signIn.begin()
      val browser = Thread.ofVirtual().start(() => comeBack("code=example-code"): Unit)
      run()
      browser.join()

  private final class ScriptedFlow extends SignInFlow:
    private val client = OAuth2Client(
      "0123456789abcdef",
      uri"https://example.org/w/rest.php",
      UserAgent("Example/1.0 (https://example.org)"),
      SyncBackendStub
    )
    val asked = ArrayBuffer.empty[String]
    val refreshing = AtomicReference[String => OAuth2Tokens](token => tokens(s"$token+"))
    val naming = AtomicReference[() => String](() => "ExampleUser")
    def tokens(refresh: String): OAuth2Tokens =
      OAuth2Tokens(s"access of $refresh", Some(refresh), Some(lifetime))
    def authorize(redirect: Uri): OAuth2Authorization = client.authorize(redirect)
    def exchange(authorization: OAuth2Authorization, code: String): OAuth2Tokens =
      asked += s"exchange $code"
      tokens("first")
    def refresh(refreshToken: String): OAuth2Tokens =
      asked += s"refresh $refreshToken"
      refreshing.get()(refreshToken)
    def nameOf(credentials: Credentials): String = naming.get()()

  private def access(token: String): Option[Credentials] = Some(Credentials.OAuth2(token))

  "A sign-in" should "open the browser, wait, and be the account that agreed" in {
    val f = Fixture(keeps = true)
    f.signIn.state shouldBe Account.SignedOut(None)
    f.signIn.credentials() shouldBe None
    f.signIn.begin()
    f.signIn.state shouldBe Account.Waiting(f.opened.head)
    val browser = Thread.ofVirtual().start(() => f.comeBack("code=example-code"): Unit)
    f.run()
    browser.join()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Asked)
    f.flow.asked.toVector shouldBe Vector("exchange example-code")
    f.told.toVector shouldBe Vector("keep first")
    f.signIn.credentials() shouldBe access("access of first")
  }

  it should "say whether the app kept it" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.signIn.kept(true)
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Kept)
    f.signIn.kept(false)
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.NotKept)
  }

  it should "last until the bot stops where nobody keeps it" in {
    val f = Fixture(keeps = false)
    f.signedIn()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.NotKept)
    f.signIn.signOut()
    f.signIn.state shouldBe Account.SignedOut(None)
  }

  it should "open the same address again when it is begun twice" in {
    val f = Fixture(keeps = false)
    f.signIn.begin()
    f.signIn.begin()
    f.opened.toSet should have size 1
    f.opened should have size 2
    f.signIn.cancel()
  }

  it should "end with the reason when the person refuses" in {
    val f = Fixture(keeps = true)
    f.signIn.begin()
    val browser = Thread.ofVirtual().start(() => f.comeBack("error=unauthorized_client"): Unit)
    f.run()
    browser.join()
    f.signIn.state shouldBe
      Account.SignedOut(Some("the sign-in was not approved (LoginFailed(unauthorized_client))"))
    f.told shouldBe empty
  }

  it should "end when the name cannot be read, keeping nothing" in {
    val f = Fixture(keeps = true)
    f.flow.naming.set(() => throw SocketException("a secret detail"))
    f.signedIn()
    f.signIn.state shouldBe Account.SignedOut(Some("the sign-in failed (SocketException)"))
    f.told shouldBe empty
    f.signIn.credentials() shouldBe None
  }

  "Cancelling" should "end the wait and win over a code that comes later" in {
    val f = Fixture(keeps = true)
    f.signIn.begin()
    f.flow.naming.set { () =>
      f.signIn.cancel()
      "ExampleUser"
    }
    val browser = Thread.ofVirtual().start(() => f.comeBack("code=example-code"): Unit)
    f.run()
    browser.join()
    f.signIn.state shouldBe Account.SignedOut(None)
    f.signIn.credentials() shouldBe None
    f.told shouldBe empty
  }

  it should "leave a sign-in that is done alone" in {
    val f = Fixture(keeps = false)
    f.signedIn()
    f.signIn.cancel()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.NotKept)
  }

  "Signing out" should "forget the account and the kept token" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.signIn.signOut()
    f.signIn.state shouldBe Account.SignedOut(None)
    f.signIn.credentials() shouldBe None
    f.told.toVector shouldBe Vector("keep first", "forget")
    f.signIn.state shouldBe Account.SignedOut(None)
  }

  "The credentials" should "be refreshed with under an hour left, and the new token kept" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.signIn.kept(true)
    f.later(1.hour)
    f.signIn.credentials() shouldBe access("access of first")
    f.later(2.seconds)
    f.signIn.credentials() shouldBe access("access of first+")
    f.signIn.credentials() shouldBe access("access of first+")
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Asked)
    f.flow.asked.toVector shouldBe Vector("exchange example-code", "refresh first")
    f.told.toVector shouldBe Vector("keep first", "keep first+")
  }

  it should "keep the refresh token when the answer brings no other" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.flow.refreshing.set(_ => OAuth2Tokens("second", None, Some(1.minute)))
    f.later(lifetime)
    f.signIn.credentials() shouldBe access("second")
    f.signIn.credentials() shouldBe access("second")
    f.flow.asked.drop(1).toVector shouldBe Vector("refresh first", "refresh first")
    f.told.toVector shouldBe Vector("keep first")
  }

  it should "fail and stay signed in when the network fails" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.later(lifetime)
    f.flow.refreshing.set(_ => throw SocketException("reset"))
    a[SocketException] should be thrownBy f.signIn.credentials()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Asked)
    f.flow.refreshing.set(token => f.flow.tokens(token))
    f.signIn.credentials() shouldBe access("access of first")
  }

  it should "fail, sign out and forget when the wiki refuses the token" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.later(lifetime)
    f.flow.refreshing.set(_ => throw LoginFailed("invalid_grant", Some("The token is invalid")))
    val over = the[UsageError] thrownBy f.signIn.credentials()
    over.getMessage shouldBe "the sign-in is over (LoginFailed(invalid_grant)): sign in again"
    f.signIn.state shouldBe Account.SignedOut(Some(over.getMessage))
    f.told.toVector shouldBe Vector("keep first", "forget")
  }

  it should "stay with a server that is only out of order" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.later(lifetime)
    f.flow.refreshing.set(_ => throw LoginFailed("server_error", None))
    a[LoginFailed] should be thrownBy f.signIn.credentials()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Asked)
  }

  it should "not come back after a sign-out during their refresh" in {
    val f = Fixture(keeps = true)
    f.signedIn()
    f.later(lifetime)
    f.flow.refreshing.set { token =>
      f.signIn.signOut()
      f.flow.tokens(token)
    }
    f.signIn.credentials() shouldBe None
    f.signIn.state shouldBe Account.SignedOut(None)
    f.told.toVector shouldBe Vector("keep first", "forget")
  }

  "A kept sign-in" should "be taken up again with a new token" in {
    val f = Fixture(keeps = true, started = false)
    f.signIn.resume("kept")
    f.signIn.state shouldBe Account.Resuming
    f.run()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Asked)
    f.told.toVector shouldBe Vector("keep kept+")
    f.signIn.credentials() shouldBe access("access of kept+")
  }

  it should "say it is kept though the app answers before the name is read" in {
    val f = Fixture(keeps = true, started = false)
    f.flow.naming.set { () =>
      f.signIn.kept(true)
      "ExampleUser"
    }
    f.signIn.resume("kept")
    f.run()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Kept)
  }

  it should "not wait for an answer when the token could not be handed over" in {
    val f = Fixture(keeps = true, started = false)
    f.takes.set(false)
    f.signIn.resume("kept")
    f.run()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.NotKept)
  }

  it should "be forgotten when the wiki refuses it" in {
    val f = Fixture(keeps = true, started = false)
    f.flow.refreshing.set(_ => throw LoginFailed("invalid_grant", None))
    f.signIn.resume("kept")
    f.run()
    f.signIn.state shouldBe
      Account.SignedOut(
        Some("the sign-in is over (LoginFailed(invalid_grant)): sign in again")
      )
    f.told.toVector shouldBe Vector("forget")
  }

  it should "stay kept, its newest token too, when the network fails" in {
    val f = Fixture(keeps = true, started = false)
    f.flow.naming.set(() => throw SocketException("reset"))
    f.signIn.resume("kept")
    f.run()
    f.signIn.state shouldBe Account.SignedOut(
      Some("the kept sign-in could not be checked (SocketException): start the bot again")
    )
    f.told.toVector shouldBe Vector("keep kept+")
  }

  it should "be forgotten by a sign-out before it was taken up" in {
    val f = Fixture(keeps = true, started = false)
    f.signIn.resume("kept")
    f.signIn.signOut()
    f.run()
    f.signIn.state shouldBe Account.SignedOut(None)
    f.told.toVector shouldBe Vector("forget")
  }

  it should "be waited for until the app says whether there is one" in {
    val f = Fixture(keeps = true, started = false)
    f.signIn.state shouldBe Account.Resuming
    f.signIn.nothingKept()
    f.signIn.state shouldBe Account.SignedOut(None)
    Fixture(keeps = false).signIn.state shouldBe Account.SignedOut(None)
  }

  it should "change nothing when it comes too late" in {
    val early = Fixture(keeps = true, started = false)
    early.signIn.signOut()
    early.signIn.begin()
    early.signIn.resume("late")
    early.signIn.nothingKept()
    early.signIn.state shouldBe Account.Waiting(early.opened.head)
    early.signIn.close()
    val f = Fixture(keeps = true)
    f.signedIn()
    f.signIn.resume("late")
    f.signIn.nothingKept()
    f.run()
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Asked)
    f.told.toVector shouldBe Vector("keep first")
  }

  it should "be taken up once" in {
    val f = Fixture(keeps = true, started = false)
    f.signIn.resume("kept")
    f.signIn.resume("other")
    f.signIn.nothingKept()
    f.run()
    f.flow.asked.toVector shouldBe Vector("refresh kept")
    f.signIn.state shouldBe Account.SignedIn("ExampleUser", Keeping.Asked)
  }
