package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.UriContext
import sttp.client4.testing.SyncBackendStub
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.DisplayName
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.*
import ua.org.wikimedia.mediawiki4s.bots.ui.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.session.*

/** The account's and the Publish step's routes, as the page asks them. */
class PublishPagesSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val folder: Path = Files.createTempDirectory("publish-pages")
  private val page = "User:ExampleBot/Popular"

  private final class Fixture(
      canSignIn: Boolean,
      own: Boolean,
      kept: Boolean = false
  ):
    val writes = ArrayBuffer.empty[String]
    val asked = ArrayBuffer.empty[Publish]
    val publications = ArrayBuffer.empty[() => Unit]
    val signIns = ArrayBuffer.empty[() => Unit]
    val opened = ArrayBuffer.empty[URI]
    private val sources = FakeSources(Map(PageId(1) -> DisplayName("First", None)))
    private val workspace = Workspace(tell => Engine(sources, tell), body => body())
    private val client = OAuth2Client(
      "example-client",
      uri"https://example.org/rest.php",
      UserAgent("example (https://example.org)"),
      SyncBackendStub
    )
    private val flow = new SignInFlow:
      def authorize(redirect: Uri): OAuth2Authorization = client.authorize(redirect)
      def exchange(authorization: OAuth2Authorization, code: String): OAuth2Tokens =
        fail("no code is exchanged")
      def refresh(refreshToken: String): OAuth2Tokens =
        OAuth2Tokens("example-access", None, None)
      def nameOf(credentials: Credentials): String = "Example <User>"
    private val keeper = new Keeper:
      def keep(refreshToken: String): Boolean = false
      def forget(): Unit = ()
    val signIn: SignIn =
      SignIn(flow, opened += _, Some(keeper), body => signIns += body, () => Instant.EPOCH)
    if !kept then signIn.nothingKept()
    private val publisher = Publisher(
      workspace,
      (tell, port) => Engine(sources, tell, Some(port), () => today),
      (publish, _, _, _, _) =>
        asked += publish
        new Publishing with AutoCloseable:
          val account: Option[String] = Some("ExampleUser")
          def saveList(title: String, list: String, summary: String): ListSaved =
            if publish.confirm then
              writes += title
              ListSaved.Saved
            else ListSaved.DryRun(None, "a line & <markup>")
          def cardsExisting(names: Vector[String]): Set[String] = Set.empty
          def uploadCard(file: CardFile, svg: Array[Byte], replace: Boolean): CardUploaded =
            CardUploaded.DryRun
          def close(): Unit = ()
      ,
      body => publications += body
    )
    val routes: Handlers = Handlers(
      workspace,
      () => today,
      folder,
      Some(Desk(Option.when(canSignIn)(signIn), own, publisher))
    )

    def get(path: String*): Response = routes(Sent.get(path))
    def post(path: String*)(fields: (String, String)*): Response =
      routes(Sent.post(fields.toVector, path))

    def count(): Response = post("count")(
      "language" -> "xx.wiki",
      "period" -> "dates",
      "from" -> "2026-01-01",
      "to" -> "2026-02-01",
      "selection" -> "top",
      "top" -> "1",
      "spare" -> "1",
      "card-rows" -> "1",
      "review" -> folder.resolve(s"r${System.nanoTime.toString}.tsv").toString
    )

    def publish(): Unit = while publications.nonEmpty do publications.remove(0)()

    def signedIn(): Unit =
      signIn.resume("example-refresh")
      while signIns.nonEmpty do signIns.remove(0)()

  private def text(response: Response): String = String(response.body.toArray, UTF_8)

  "The page" should "hold neither the account nor the step where nothing can publish" in {
    val f = Fixture(canSignIn = true, own = false)
    val bare = Handlers(
      Workspace(tell => Engine(FakeSources(Map.empty), tell), _ => ()),
      () => today,
      folder
    )
    val shown = Markup.parse(text(bare(Sent.get(Vector.empty))))
    shown.byId("account") shouldBe None
    shown.byId("publish") shouldBe None
    bare(Sent.post("", Vector("sign-in"))).status shouldBe 404
    val whole = Markup.parse(text(f.get()))
    whole.byId("account").isDefined shouldBe true
    whole.byId("publish").map(_.getTextContent).getOrElse("") should include(PublishPage.NoRun)
  }

  it should "offer no sign-in without a consumer, and say what publishing takes" in {
    val f = Fixture(canSignIn = false, own = false)
    f.count().status shouldBe 200
    val shown = Markup.parse(text(f.get()))
    shown.byId("account") shouldBe None
    shown.byId("publish").map(_.getTextContent).getOrElse("") should include(PublishPage.NoSignIn)
    f.post("sign-in")().status shouldBe 404
    f.post("publish", "list")("page" -> page).status shouldBe 409
    f.asked shouldBe empty
  }

  it should "publish with the credentials the bot was started with" in {
    val f = Fixture(canSignIn = false, own = true)
    f.count().status shouldBe 200
    Markup.parse(text(f.get())).byId("publish-list-form").isDefined shouldBe true
  }

  "Signing in" should "show the address, poll, and be given up" in {
    val f = Fixture(canSignIn = true, own = false)
    val waiting = f.post("sign-in")()
    waiting.status shouldBe 200
    f.opened should have size 1
    val shown = Markup.parse(text(waiting))
    shown.byId("sign-in-address").map(_.getAttribute("value")) shouldBe
      Some(f.opened.head.toString)
    shown.byId("account").map(_.getAttribute("hx-trigger")) shouldBe Some("every 1s")
    shown.byId("publish") shouldBe None
    val over = Markup.parse(text(f.post("sign-in", "cancel")()))
    over.byId("account").map(_.hasAttribute("hx-trigger")) shouldBe Some(false)
    f.signIn.close()
  }

  it should "open the Publish step, and signing out close it" in {
    val f = Fixture(canSignIn = true, own = false, kept = true)
    f.count().status shouldBe 200
    Markup.parse(text(f.get())).byId("publish-list-form") shouldBe None
    f.post("publish", "list")("page" -> page).status shouldBe 409
    f.signedIn()
    val account = Markup.parse(text(f.get("account")))
    account.byId("account").map(_.getTextContent).getOrElse("") should include("Example <User>")
    account.byId("publish-list-form").isDefined shouldBe true
    val out = Markup.parse(text(f.post("sign-out")()))
    out.byId("publish-list-form") shouldBe None
    f.post("publish", "list")("page" -> page).status shouldBe 409
    f.asked shouldBe empty
  }

  it should "look at the account now and then, and touch the step only when it is over" in {
    val f = Fixture(canSignIn = true, own = false, kept = true)
    f.count().status shouldBe 200
    val checking = Markup.parse(text(f.get("account")))
    checking.byId("account").map(_.getAttribute("hx-get")) shouldBe Some("account")
    f.signedIn()
    val shown = Markup.parse(text(f.get("account"))).byId("account")
    shown.map(_.getAttribute("hx-get")) shouldBe Some("account/not-kept")
    shown.map(_.getAttribute("hx-trigger")) shouldBe Some("every 5s")
    // Nothing to swap: the form may have been typed in, and the button may have the focus.
    f.get("account", "not-kept").status shouldBe 204
    val changed = f.get("account", "kept")
    changed.status shouldBe 200
    Markup.parse(text(changed)).byId("publish") shouldBe None
    f.signIn.signOut()
    val over = Markup.parse(text(f.get("account", "not-kept")))
    over.byId("account").map(_.getAttribute("hx-get")).filter(_.nonEmpty) shouldBe None
    over.byId("publish").isDefined shouldBe true
    f.get("account", "other").status shouldBe 404
  }

  "Publishing" should "show first, then write on the second click, once" in {
    val f = Fixture(canSignIn = true, own = false, kept = true)
    f.count().status shouldBe 200
    f.signedIn()
    val started = f.post("publish", "list")("page" -> page)
    started.status shouldBe 200
    Markup.parse(text(started)).byId("publication").map(_.getAttribute("hx-get")) shouldBe
      Some("publication")
    f.publish()
    val preview = text(f.get("publication"))
    preview should include("a line &amp; &lt;markup&gt;")
    preview should include("""action="publish/confirm/1"""")
    f.writes shouldBe empty
    f.post("publish", "confirm", "1")().status shouldBe 200
    f.post("publish", "confirm", "1")().status shouldBe 200
    f.publish()
    f.writes.toVector shouldBe Vector(page)
    text(f.get("publication")) should include(s"saved $page")
    f.post("publish", "confirm", "1")().status shouldBe 409
    f.writes should have size 1
  }

  it should "give no button for a preview once signed out" in {
    val f = Fixture(canSignIn = true, own = false, kept = true)
    f.count().status shouldBe 200
    f.signedIn()
    f.post("publish", "list")("page" -> page).status shouldBe 200
    f.publish()
    f.post("sign-out")().status shouldBe 200
    f.post("publish", "confirm", "1")().status shouldBe 409
    f.publish()
    f.writes shouldBe empty
  }

  it should "tell a refused setting at its field and keep what was typed" in {
    val f = Fixture(canSignIn = false, own = true)
    f.count().status shouldBe 200
    val refused = f.post("publish", "cards")(
      "prefix" -> "a/b",
      "licence" -> "Cc-zero",
      "categories" -> "One | Two",
      "replace" -> "on"
    )
    refused.status shouldBe 422
    val shown = Markup.parse(text(refused))
    shown.byId("field-prefix").map(_.getAttribute("class")).getOrElse("") should
      include("cdx-field--status-error")
    shown.byId("input-licence").map(_.getAttribute("value")) shouldBe Some("Cc-zero")
    f.asked shouldBe empty
  }

  it should "read the cards' settings" in {
    PublishPage.read(
      PublishPage.Part.Cards,
      Vector(
        "prefix" -> " ",
        "licence" -> "Cc-zero",
        "categories" -> "One | Two|",
        "replace" -> "on"
      )
    ) shouldBe PublishAsked.Cards(CardPublish(None, "Cc-zero", Vector("One", "Two"), true))
  }

  "A route" should "name its method" in {
    val f = Fixture(canSignIn = true, own = false)
    f.get("sign-in").status shouldBe 405
    f.get("publish", "confirm", "1").status shouldBe 405
    f.post("account")().status shouldBe 405
    f.get("publish").status shouldBe 404
  }
