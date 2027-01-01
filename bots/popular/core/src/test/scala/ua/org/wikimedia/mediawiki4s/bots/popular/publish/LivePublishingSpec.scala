package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, EditTesting}
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Look, Shape}
import ua.org.wikimedia.mediawiki4s.bots.popular.{CardPublish, Publish, RunFailure}
import ua.org.wikimedia.mediawiki4s.cli.{StopSignal, UsageError}
import ua.org.wikimedia.mediawiki4s.modules.{EditError, Upload}
import ua.org.wikimedia.mediawiki4s.testkit.*

/** [[LivePublishing]] on scripted wikis: the login and the rights before anything is counted, the
  * list saved between its markers guarded by its read, the cards uploaded to Commons, a dry run
  * that sends no write, and each write inside a write window.
  */
class LivePublishingSpec extends AnyFlatSpec with Matchers:

  private given ApiRuntime[Identity] = VirtualTime[Identity]

  private val config = TestWiki.config
  private val wikiSite = Site("wiki", config.endpoint)
  private val commonsSite = Site("commons", config.endpoint)

  /** The page and summary of `EditTesting`'s steps. */
  private val page = "Sandbox"
  private val summary = "s"
  private val comment = "Most read articles (mediawiki4s popular bot)"

  private val cards = CardPublish(None, "Cc-zero", Vector("Example cards"), replace = false)
  private val replacing = CardPublish(None, "Cc-zero", Vector("Example cards"), replace = true)

  private val file =
    CardFile("Example cards Blue square 2026.svg", Look.Blue, Shape.Square, "== card ==\n")
  private val svg = "<svg/>".getBytes(UTF_8)

  private val list = "{| class=\"wikitable\"\n|}\n"
  private def marked(before: String, inside: String, after: String): String =
    s"$before${ListPage.Open}\n$inside${ListPage.Close}$after"

  private val withCreate = TestSession.user.copy(rights = TestSession.user.rights + "createpage")
  private val withReupload = withCreate.copy(rights = withCreate.rights + "reupload")

  /** A backend over `scripted` that notes, for each request, whether a write window was open, and
    * runs the hooks given to [[whenSent]] on each request before its answer is given back.
    */
  private final class Windowed(scripted: ScriptedBackend[Identity], stop: StopSignal)
      extends Backend[Identity]:
    val windows: ArrayBuffer[Boolean] = ArrayBuffer.empty
    private val hooks = ArrayBuffer.empty[SentRequest => Unit]
    val monad: MonadError[Identity] = scripted.monad
    def whenSent(hook: SentRequest => Unit): Unit = hooks += hook
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      windows += stop.inWriteWindow
      val response = scripted.send(request)
      scripted.sent.lastOption.foreach(sent => hooks.foreach(_(sent)))
      response
    def close(): Unit = ()

  /** A publication scripted by `steps`, logged in with the test credentials unless `anonymous`. */
  private final class Fixture(
      publish: Publish,
      anonymous: Boolean,
      steps: Step*
  ):
    val stop: StopSignal = StopSignal()
    val scripted: ScriptedBackend[Identity] = ScriptedBackend.sync(steps*)
    val backend: Windowed = Windowed(scripted, stop)
    lazy val publishing: LivePublishing = LivePublishing.opened(
      publish,
      LivePublishing.Wikis(wikiSite, config, commonsSite, config),
      comment,
      backend,
      Option.unless(anonymous)(TestSession.credentials),
      stop
    )
    def sent: Vector[SentRequest] = scripted.sent
    def actions: Vector[String] = sent.flatMap(_.params.get("action"))
    def done(): Unit = scripted.assertExhausted()

  private def listOnly(confirm: Boolean) = Publish(Some(page), None, confirm)
  private def cardsOnly(cardPublish: CardPublish, confirm: Boolean) =
    Publish(None, Some(cardPublish), confirm)

  /** The read `open` makes of the list's page, `found` or not. */
  private def pageExists(found: Boolean): Step =
    val answer =
      if found then
        """{"batchcomplete":true,"query":{"pages":[{"pageid":7,"ns":0,"title":"Sandbox"}]}}"""
      else TestSession.missingJson(page)
    Step.user("action" -> "query", "titles" -> page)(Reply.json(answer))

  /** The read of the card's file on Commons, `found` or not. */
  private def fileExists(found: Boolean): Step =
    val title = s"File:${file.name}"
    val answer =
      if found then
        s"""{"batchcomplete":true,"query":{"pages":[{"pageid":9,"ns":6,"title":"$title"}]}}"""
      else
        s"""{"batchcomplete":true,"query":{"pages":[{"ns":6,"title":"$title","missing":true}]}}"""
    Step.user("action" -> "query", "titles" -> title)(Reply.json(answer))

  /** The logout of a session: its csrf token, then `action=logout`. */
  private val logout: Seq[Step] = Seq(
    TestSession.csrf(),
    Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))
  )

  private def upload(pairs: (String, String)*)(reply: Reply): Step =
    Step.write((("action" -> "upload") +: ("filename" -> file.name) +: pairs)*)(reply)

  private def uploadAnswer(warnings: String, key: Option[String]): Reply =
    val fileKey = key.fold("")(k => s""","filekey":"$k"""")
    Reply.json(s"""{"upload":{"result":"Warning","warnings":{$warnings}$fileKey}}""")

  private val uploaded = Reply.fixture("/upload", "success")

  private def articleExists: Reply = Reply.json(
    """{"errors":[{"code":"articleexists","text":"The page exists.","module":"edit"}]}"""
  )

  "open" should "refuse --confirm without credentials, before anything is sent" in {
    val backend = ScriptedBackend.sync()
    val refused = intercept[UsageError](
      LivePublishing.open(
        listOnly(confirm = true),
        "xx.wikipedia",
        comment,
        backend,
        TestWiki.userAgent,
        None,
        _ => (),
        StopSignal()
      )
    )
    RunFailure.of(refused) shouldBe a[RunFailure.Usage]
    refused.getMessage should include("--confirm")
    backend.sent shouldBe empty
  }

  it should "check the rights before anything is counted, naming the right and the grant" in {
    val noEdit = TestSession.user.copy(rights = TestSession.user.rights - "edit")
    val noUpload = withCreate.copy(rights = withCreate.rights - "upload")
    // Commons checks what an upload checks on the file's title: edit, createpage for a new file,
    // upload, and reupload over a file that is there.
    val cases = Vector(
      ("edit", "editpage", listOnly(confirm = true), TestSession.login(noEdit)),
      (
        "createpage",
        "createeditmovepage",
        listOnly(confirm = true),
        TestSession.login() :+ pageExists(found = false)
      ),
      ("edit", "editpage", cardsOnly(cards, confirm = true), TestSession.login(noEdit)),
      ("createpage", "createeditmovepage", cardsOnly(cards, confirm = true), TestSession.login()),
      ("upload", "uploadfile", cardsOnly(cards, confirm = true), TestSession.login(noUpload)),
      (
        "reupload",
        "uploadeditmovefile",
        cardsOnly(replacing, confirm = true),
        TestSession.login(withCreate)
      )
    )
    for ((right, grant, publish, steps), index) <- cases.zipWithIndex do
      withClue(s"case $index, $right: ") {
        val fx = Fixture(publish, anonymous = false, (steps ++ logout)*)
        val refused = intercept[UsageError](fx.publishing)
        refused.getMessage should (include(s"'$right'") and include(s"'$grant'"))
        fx.done()
        fx.actions should not contain "edit"
      }
  }

  it should "log out of the wiki when Commons' rights are lacking" in {
    val noUpload = withCreate.copy(rights = withCreate.rights - "upload")
    val both = Publish(Some(page), Some(cards), confirm = true)
    val steps = TestSession.login() ++ Seq(pageExists(found = true)) ++
      TestSession.login(noUpload) ++ logout ++ logout
    val fx = Fixture(both, anonymous = false, steps*)
    intercept[UsageError](fx.publishing).getMessage should include("'upload'")
    fx.done()
  }

  it should "give the login's account, and log out when closed" in {
    val fx = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (TestSession.login() ++ Seq(pageExists(found = true)) ++ logout)*
    )
    fx.publishing.account shouldBe Some(TestSession.user.user.wire)
    fx.publishing.close()
    fx.done()
  }

  "saveList" should "save between the markers guarded by its read" in {
    val current = marked("Intro\n", "old\n", "\nOutro\n")
    val replaced = ListPage.replaced(current, list).toOption.get
    val fx = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (TestSession.login() ++ Seq(
        pageExists(found = true),
        EditTesting.read(10, current),
        TestSession.csrf(),
        EditTesting.write(10, replaced)(EditTesting.saved)
      ))*
    )
    fx.publishing.saveList(page, list, summary) shouldBe ListSaved.Saved
    fx.done()
  }

  it should "read again after an edit conflict and keep the second read's text around the list" in {
    val first = marked("Intro\n", "old\n", "\nOutro\n")
    val second = marked("Intro, edited\n", "old\n", "\nOutro, edited\n")
    val fx = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (TestSession.login() ++ Seq(
        pageExists(found = true),
        EditTesting.read(10, first),
        TestSession.csrf(),
        EditTesting.write(10, ListPage.replaced(first, list).toOption.get)(EditTesting.conflict),
        EditTesting.read(11, second),
        EditTesting.write(11, marked("Intro, edited\n", list, "\nOutro, edited\n"))(
          EditTesting.saved
        )
      ))*
    )
    fx.publishing.saveList(page, list, summary) shouldBe ListSaved.Saved
    fx.done()
  }

  it should "create a missing page with createonly" in {
    def creation(reply: Reply): Step = Step.write(
      "action" -> "edit",
      "title" -> page,
      "text" -> ListPage.created(list),
      "summary" -> summary,
      "createonly" -> ""
    )(reply)
    val steps = TestSession.login(withCreate) ++ Seq(pageExists(found = false))
    val fx = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (steps ++ Seq(
        EditTesting.missing,
        TestSession.csrf(),
        creation(Reply.fixture("/edit", "created"))
      ))*
    )
    fx.publishing.saveList(page, list, summary) shouldBe ListSaved.Saved
    fx.done()
    val raced = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (steps ++ Seq(EditTesting.missing, TestSession.csrf(), creation(articleExists)))*
    )
    raced.publishing.saveList(page, list, summary) match
      case ListSaved.Refused(why) => why should include("articleexists")
      case other                  => fail(s"not refused: $other")
    raced.done()
  }

  it should "throw the wiki's internal error on either edit, whose outcome is not known" in {
    val internal = refusal("internal_api_error_DBQueryError")
    def thrownCode(fx: Fixture): String =
      intercept[EditError.Other](fx.publishing.saveList(page, list, summary)).error match
        case e: ApiError => e.code
        case other       => fail(s"not an ApiError: $other")
    val current = marked("Intro\n", "old\n", "\nOutro\n")
    val guarded = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (TestSession.login() ++ Seq(
        pageExists(found = true),
        EditTesting.read(10, current),
        TestSession.csrf(),
        EditTesting.write(10, ListPage.replaced(current, list).toOption.get)(internal)
      ))*
    )
    thrownCode(guarded) shouldBe "internal_api_error_DBQueryError"
    guarded.done()
    val creating = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (TestSession.login(withCreate) ++ Seq(
        pageExists(found = false),
        EditTesting.missing,
        TestSession.csrf(),
        Step.write(
          "action" -> "edit",
          "title" -> page,
          "text" -> ListPage.created(list),
          "summary" -> summary,
          "createonly" -> ""
        )(internal)
      ))*
    )
    thrownCode(creating) shouldBe "internal_api_error_DBQueryError"
    creating.done()
  }

  it should "refuse a page without the markers, sending no edit" in {
    val fx = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (TestSession.login() ++ Seq(pageExists(true), EditTesting.read(10, "No markers here\n")))*
    )
    fx.publishing.saveList(page, list, summary) shouldBe
      ListSaved.Refused(ListPage.replaced("No markers here\n", list).swap.toOption.get)
    fx.done()
    fx.actions should not contain "edit"
  }

  "a dry run" should "send no write, showing the list's change and each card" in {
    val current = marked("Intro\n", "old\n", "\nOutro\n")
    val both = Publish(Some(page), Some(cards), confirm = false)
    val fx = Fixture(
      both,
      anonymous = true,
      EditTesting.read(10, current).anonymous,
      fileExists(found = false).anonymous
    )
    fx.publishing.account shouldBe None
    fx.publishing.saveList(page, list, summary) shouldBe
      ListSaved.DryRun(Some(current), ListPage.replaced(current, list).toOption.get)
    fx.publishing.cardsExisting(Vector(file.name)) shouldBe Set.empty
    fx.publishing.uploadCard(file, svg, replace = false) shouldBe CardUploaded.DryRun
    fx.done()
    fx.actions.distinct shouldBe Vector("query")
  }

  it should "show a missing page as created, logged in too" in {
    val fx = Fixture(
      listOnly(confirm = false),
      anonymous = false,
      (TestSession.login(withCreate) ++ Seq(pageExists(found = false), EditTesting.missing))*
    )
    fx.publishing.saveList(page, list, summary) shouldBe
      ListSaved.DryRun(None, ListPage.created(list))
    fx.done()
    fx.actions.filterNot(_ == "login").distinct shouldBe Vector("query")
  }

  "uploadCard" should "upload a new card in one request, with its description and the comment" in {
    val large = Array.fill[Byte](Upload.ChunkSize + 1)('a'.toByte)
    val fx = Fixture(
      cardsOnly(cards, confirm = true),
      anonymous = false,
      (TestSession.login(withCreate) ++ Seq(
        fileExists(found = false),
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(uploaded)
      ))*
    )
    fx.publishing.cardsExisting(Vector(file.name)) shouldBe Set.empty
    fx.publishing.uploadCard(file, large, replace = false) shouldBe CardUploaded.Uploaded
    fx.done()
    fx.sent.last.files shouldBe Vector(SentFile("file", file.name, "image/svg+xml", large.length))
  }

  it should "name the cards Commons holds" in {
    val fx = Fixture(
      cardsOnly(cards, confirm = true),
      anonymous = false,
      (TestSession.login(withCreate) :+ fileExists(found = true))*
    )
    fx.publishing.cardsExisting(Vector(file.name)) shouldBe Set(file.name)
    fx.done()
  }

  it should "publish the stashed file over an existing one with --replace-cards" in {
    val fx = Fixture(
      cardsOnly(replacing, confirm = true),
      anonymous = false,
      (TestSession.login(withReupload) ++ Seq(
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(
          uploadAnswer(s""""exists":"${file.name}"""", Some("1card.abc.svg"))
        ),
        upload("filekey" -> "1card.abc.svg", "comment" -> comment, "ignorewarnings" -> "")(
          uploaded
        )
      ))*
    )
    fx.publishing.uploadCard(file, svg, replace = true) shouldBe CardUploaded.Uploaded
    fx.done()
  }

  it should "stop at a duplicate or any other warning, and give no change as unchanged" in {
    val answers = Vector(
      (s""""duplicate":["Other.svg"]""", "duplicate"),
      (s""""exists":"${file.name}","was-deleted":"${file.name}"""", "was-deleted"),
      (s""""exists":"${file.name}"""", "exists")
    )
    for (warnings, named) <- answers do
      withClue(s"$named: ") {
        val replace = named != "exists"
        val fx = Fixture(
          cardsOnly(if replace then replacing else cards, confirm = true),
          anonymous = false,
          (TestSession.login(withReupload) ++ Seq(
            TestSession.csrf(),
            upload("text" -> file.description, "comment" -> comment)(
              uploadAnswer(warnings, Some("1card.abc.svg"))
            )
          ))*
        )
        fx.publishing.uploadCard(file, svg, replace) match
          case CardUploaded.Stopped(why) => why should include(named)
          case other                     => fail(s"not stopped: $other")
        fx.done()
      }
    val same = Fixture(
      cardsOnly(replacing, confirm = true),
      anonymous = false,
      (TestSession.login(withReupload) ++ Seq(
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(
          uploadAnswer(
            s""""exists":"${file.name}","nochange":{"timestamp":"2026-01-01T00:00:00Z"}""",
            Some("1card.abc.svg")
          )
        )
      ))*
    )
    same.publishing.uploadCard(file, svg, replace = true) shouldBe CardUploaded.Unchanged
    same.done()
  }

  /** An answer refusing the upload with `code`, as MediaWiki writes an error. */
  private def refusal(code: String): Reply = Reply.json(
    s"""{"errors":[{"code":"$code","text":"Refused.","module":"upload"}]}"""
  )

  it should "stop at a refusal of the upload, naming its code, and send nothing more" in {
    val fx = Fixture(
      cardsOnly(cards, confirm = true),
      anonymous = false,
      (TestSession.login(withCreate) ++ Seq(
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(refusal("verification-error"))
      ))*
    )
    fx.publishing.uploadCard(file, svg, replace = false) shouldBe
      CardUploaded.Stopped("ApiError(verification-error)")
    fx.done()
  }

  it should "stop at a refusal of the stashed file's publication, naming its code" in {
    val fx = Fixture(
      cardsOnly(replacing, confirm = true),
      anonymous = false,
      (TestSession.login(withReupload) ++ Seq(
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(
          uploadAnswer(s""""exists":"${file.name}"""", Some("1card.abc.svg"))
        ),
        upload("filekey" -> "1card.abc.svg", "comment" -> comment, "ignorewarnings" -> "")(
          refusal("protectedpage")
        )
      ))*
    )
    fx.publishing.uploadCard(file, svg, replace = true) shouldBe
      CardUploaded.Stopped("ApiError(protectedpage)")
    fx.done()
  }

  it should "throw a failure whose outcome is not known" in {
    val fx = Fixture(
      cardsOnly(cards, confirm = true),
      anonymous = false,
      (TestSession.login(withCreate) ++ Seq(
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(Reply.json("not json"))
      ))*
    )
    intercept[DecodeError](fx.publishing.uploadCard(file, svg, replace = false))
    fx.done()
  }

  it should "throw the wiki's internal error, whose outcome is not known" in {
    val fx = Fixture(
      cardsOnly(cards, confirm = true),
      anonymous = false,
      (TestSession.login(withCreate) ++ Seq(
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(
          refusal("internal_api_error_DBQueryError")
        )
      ))*
    )
    val thrown = intercept[ApiError](fx.publishing.uploadCard(file, svg, replace = false))
    thrown.code shouldBe "internal_api_error_DBQueryError"
    fx.done()
  }

  "the writes" should "go through one paced session where the account has noratelimit" in {
    val fast = withCreate.copy(rights = withCreate.rights + "noratelimit")
    val fx = Fixture(
      cardsOnly(cards, confirm = true),
      anonymous = false,
      (TestSession.login(fast) ++ Seq(
        TestSession.csrf(),
        upload("text" -> file.description, "comment" -> comment)(uploaded),
        // The upload's csrf token serves the logout.
        logout.last
      ))*
    )
    fx.publishing.uploadCard(file, svg, replace = false) shouldBe CardUploaded.Uploaded
    fx.publishing.close()
    fx.done()
    fx.actions.count(_ == "login") shouldBe 1
  }

  "a stop" should "keep a write from being sent that had not been yet" in {
    val fx = Fixture(
      listOnly(confirm = true),
      anonymous = false,
      (TestSession.login() ++ Seq(
        pageExists(found = true),
        EditTesting.read(10, marked("", "old\n", ""))
      ) ++ logout)*
    )
    val publishing = fx.publishing
    // Asked for after the window has opened, while the page is read for the edit.
    fx.backend.whenSent(sent =>
      if sent.params.get("prop").exists(_.contains("revisions")) then fx.stop.requestStop()
    )
    publishing.saveList(page, list, summary) match
      case ListSaved.Refused(why) => why should include("stop")
      case other                  => fail(s"not refused: $other")
    // The session's end is no write, and is still sent.
    publishing.close()
    fx.done()
  }

  it should "let the write in flight finish and start no write after it" in {
    val current = marked("", "old\n", "")
    val fx = Fixture(
      Publish(Some(page), Some(cards), confirm = true),
      anonymous = false,
      (TestSession.login() ++ Seq(pageExists(found = true)) ++ TestSession.login(withCreate) ++ Seq(
        EditTesting.read(10, current),
        TestSession.csrf(),
        EditTesting.write(10, ListPage.replaced(current, list).toOption.get)(EditTesting.saved)
      ))*
    )
    val publishing = fx.publishing
    val opened = fx.backend.windows.size
    // The operator asks to stop while the edit is in flight.
    fx.backend.whenSent(sent =>
      if sent.params.get("action").contains("edit") then fx.stop.requestStop()
    )
    publishing.saveList(page, list, summary) shouldBe ListSaved.Saved
    fx.stop.requested shouldBe true
    fx.backend.windows.drop(opened) shouldBe ArrayBuffer(true, true, true)
    fx.backend.windows.take(opened).toSet shouldBe Set(false)
    fx.publishing.uploadCard(file, svg, replace = false) match
      case CardUploaded.Stopped(why) => why should include("stop")
      case other                     => fail(s"not stopped: $other")
    fx.publishing.saveList(page, list, summary) should matchPattern { case ListSaved.Refused(_) =>
    }
    fx.done()
    fx.actions.last shouldBe "edit"
  }
