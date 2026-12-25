package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.io.{ByteArrayInputStream, IOException, InputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.bots.popular.cli.Pipes.Told
import ua.org.wikimedia.mediawiki4s.bots.ui.{Account, Keeping, SignIn, SignInFlow}
import ua.org.wikimedia.mediawiki4s.session.*

class PipesSpec extends AnyFlatSpec with Matchers:

  private def signIn(written: ArrayBuffer[String]): SignIn =
    val flow = new SignInFlow:
      def authorize(redirect: Uri): OAuth2Authorization = fail("not asked")
      def exchange(authorization: OAuth2Authorization, code: String): OAuth2Tokens =
        fail("not asked")
      def refresh(refreshToken: String): OAuth2Tokens =
        OAuth2Tokens("access", Some(s"$refreshToken-next"), None)
      def nameOf(credentials: Credentials): String = "ExampleUser"
    SignIn(flow, _ => (), Some(Pipes.keeper(written += _)), body => body(), () => Instant.EPOCH)

  private def input(text: String): InputStream = ByteArrayInputStream(text.getBytes(UTF_8))

  "A line" should "be read, and any other ignored" in {
    Pipes.read("sign-in example-token") shouldBe Some(Told.Resume("example-token"))
    Pipes.read("kept") shouldBe Some(Told.Kept(true))
    Pipes.read("not-kept") shouldBe Some(Told.Kept(false))
    Pipes.read("nothing-kept") shouldBe Some(Told.NothingKept)
    Pipes.read("sign-in example-token").toString should not include "example-token"
    Vector("", "sign-in", "sign-in ", "sign-in two words", "kept ", "Kept", "other thing")
      .flatMap(Pipes.read) shouldBe empty
  }

  "The keeper" should "write a line for each token and refuse one that is more than a word" in {
    val written = ArrayBuffer.empty[String]
    val keeper = Pipes.keeper(written += _)
    keeper.keep("example-token") shouldBe true
    keeper.keep("two\nlines") shouldBe false
    keeper.keep("") shouldBe false
    keeper.forget()
    written.toVector shouldBe Vector("keep example-token\n", "forget\n")
  }

  it should "say so when nobody reads any more" in {
    val keeper = Pipes.keeper(_ => throw IOException("closed"))
    keeper.keep("example-token") shouldBe false
    noException should be thrownBy keeper.forget()
  }

  "The input" should "bring the kept sign-in back and tell whether the next is kept" in {
    val written = ArrayBuffer.empty[String]
    val account = signIn(written)
    Pipes.follow(input("other\nsign-in first\r\nkept\n"), Some(account))
    account.state shouldBe Account.SignedIn("ExampleUser", Keeping.Kept)
    written.toVector shouldBe Vector("keep first-next\n")
    Pipes.follow(input("not-kept"), Some(account))
    account.state shouldBe Account.SignedIn("ExampleUser", Keeping.NotKept)
  }

  it should "tell that nothing is kept" in {
    val account = signIn(ArrayBuffer.empty)
    account.state shouldBe Account.Resuming
    Pipes.follow(input("nothing-kept\n"), Some(account))
    account.state shouldBe Account.SignedOut(None)
  }

  it should "be read to its end without a sign-in, and end when it cannot be read" in {
    Pipes.follow(input("sign-in first\nkept\n"), None)
    val broken = new InputStream:
      def read(): Int = throw IOException("broken")
    Pipes.follow(broken, None)
    succeed
  }
