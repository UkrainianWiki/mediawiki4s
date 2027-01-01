package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.net.URLDecoder
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.id.{FileArchiveId, LogId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.{RevDelItem, RevisionDeleteResult}
import ua.org.wikimedia.mediawiki4s.modules.RevisionDelete.ItemId
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteParams.{Hide, Items, Suppress}
import ua.org.wikimedia.mediawiki4s.title.{FileName, FileTitle}
import ua.org.wikimedia.mediawiki4s.testkit.*
import scala.compiletime.testing.typeCheckErrors

class RevisionDeleteSpec extends AnyFlatSpec with Matchers:

  private val params = RevisionDeleteParams(
    Items.Revisions(Seq(RevisionId(7001), RevisionId(7002)), Some(PageTitle("Example page")))
  )
    .hide(Hide.Content, Hide.Comment)
    .suppress(Suppress.Yes)
    .reason("Personal data")

  private def step(reply: Reply) =
    Step.write(
      "action" -> "revisiondelete",
      "type" -> "revision",
      "ids" -> "7001|7002",
      "target" -> "Example page",
      "hide" -> "content|comment",
      "suppress" -> "yes",
      "reason" -> "Personal data"
    )(reply)

  private def run(reply: Reply) =
    val fx = TestSession.loggedIn(TestSession.csrf(), step(reply))
    try fx.wiki.call(RevisionDelete(params))
    finally fx.backend.assertExhausted()

  /** Two attempts, each refused with `code`, under a policy of two attempts. */
  private def twice(code: String) =
    val config = TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))
    val fx = TestSession.loggedIn(config)(TestSession.csrf(), step(err(code)), step(err(code)))
    try fx.wiki.call(RevisionDelete(params))
    finally fx.backend.assertExhausted()

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"revisiondelete"}]}""")

  "RevisionDelete" should "send type, target, ids, hide and suppress with the token last" in {
    val scripted = ScriptedBackend.sync(
      (TestSession.login() ++ Seq(
        TestSession.csrf(),
        step(Reply.fixture("/oversight", "revisiondelete-ok"))
      ))*
    )
    val backend = new PipelineTesting.Capturing(scripted)
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    wiki.session.login(TestSession.credentials)
    wiki.call(RevisionDelete(params))
    scripted.assertExhausted()
    val request = RevisionDelete(params).request
    (request.action, request.post, request.write, request.token) shouldBe
      ("revisiondelete", true, true, Some("csrf"))
    val sent = backend.requests.last
    sent.method.method shouldBe "POST"
    sent.body match
      case sttp.client4.StringBody(body, _, _) =>
        val names =
          body.split('&').toVector.map(p => URLDecoder.decode(p.takeWhile(_ != '='), "UTF-8"))
        names.last shouldBe "token"
        names.take(7) shouldBe Vector(
          "action",
          "type",
          "ids",
          "target",
          "hide",
          "suppress",
          "reason"
        )
      case other => fail(s"not a form body: $other")
  }

  it should "read each item's outcome" in {
    run(Reply.fixture("/oversight", "revisiondelete-partial")) shouldBe
      RevisionDeleteResult.Done(
        Vector(
          RevDelItem(ItemId.Revision(RevisionId(7001)), true, Vector(), true, true, false),
          RevDelItem(
            ItemId.Revision(RevisionId(7003)),
            false,
            Vector("revdelete-hide-current"),
            false,
            false,
            false
          )
        )
      )
    run(Reply.fixture("/oversight", "revisiondelete-ok")) shouldBe
      RevisionDeleteResult.Done(
        Vector(
          RevDelItem(ItemId.Revision(RevisionId(7002)), true, Vector(), true, true, false),
          RevDelItem(ItemId.Revision(RevisionId(7001)), true, Vector(), true, true, false)
        )
      )
  }

  private def runAs(items: Items, sent: Vector[(String, String)], reply: Reply) =
    val params = RevisionDeleteParams(items).hide(Hide.Content)
    val step =
      Step.write((("action" -> "revisiondelete") +: sent :+ ("hide" -> "content"))*)(reply)
    val fx = TestSession.loggedIn(TestSession.csrf(), step)
    try fx.wiki.call(RevisionDelete(params))
    finally fx.backend.assertExhausted()

  private val file = FileName("Example.png").title
  private val replaced = Instant.parse("2026-12-01T00:00:00Z")
  private val oldFile = Items.OldFiles(file, Seq(replaced))
  private val oldFileSent =
    Vector("type" -> "oldimage", "target" -> "File:Example.png", "ids" -> "20261201000000")

  it should "read a file version's hidden file as textHidden" in {
    runAs(oldFile, oldFileSent, Reply.fixture("/oversight", "revisiondelete-oldimage")) shouldBe
      RevisionDeleteResult.Done(
        Vector(RevDelItem(ItemId.OldFile(replaced), true, Vector.empty, true, true, true))
      )
  }

  it should "read a log entry's hidden action as textHidden" in {
    runAs(
      Items.Logging(Seq(LogId(9001))),
      Vector("type" -> "logging", "ids" -> "9001"),
      Reply.fixture("/oversight", "revisiondelete-logging")
    ) shouldBe
      RevisionDeleteResult.Done(
        Vector(RevDelItem(ItemId.Log(LogId(9001)), true, Vector.empty, true, false, false))
      )
  }

  it should "read each kind's ids as its type" in {
    def answer(id: String) = Reply.json(
      s"""{"revisiondelete":{"status":"Success","items":[{"id":$id,"texthidden":true}]}}"""
    )
    def one(items: Items, sent: Vector[(String, String)], id: String) =
      runAs(items, sent, answer(id)) match
        case RevisionDeleteResult.Done(Vector(item)) => item.id
        case other                                   => fail(s"not one item: $other")
    val at = Instant.parse("2026-12-01T12:00:00Z")
    one(
      Items.Revisions(Seq(RevisionId(7)), None),
      Vector("type" -> "revision", "ids" -> "7"),
      "7"
    ) shouldBe ItemId.Revision(RevisionId(7))
    one(
      Items.Archived(PageTitle("Example"), Seq(at)),
      Vector("type" -> "archive", "target" -> "Example", "ids" -> "20261201120000"),
      "\"20261201120000\""
    ) shouldBe ItemId.Archived(at)
    one(oldFile, oldFileSent, "20261201000000") shouldBe ItemId.OldFile(replaced)
    one(
      Items.FileArchive(file, Seq(FileArchiveId(5))),
      Vector("type" -> "filearchive", "target" -> "File:Example.png", "ids" -> "5"),
      "5"
    ) shouldBe ItemId.FileArchive(FileArchiveId(5))
    one(Items.Logging(Seq(LogId(9))), Vector("type" -> "logging", "ids" -> "9"), "9") shouldBe
      ItemId.Log(LogId(9))
  }

  it should "read no hidden flag of a refused item as false" in {
    runAs(oldFile, oldFileSent, Reply.fixture("/oversight", "revisiondelete-refused")) shouldBe
      RevisionDeleteResult.Done(
        Vector(
          RevDelItem(
            ItemId.OldFile(replaced),
            false,
            Vector("revdelete-hide-current"),
            false,
            false,
            false
          )
        )
      )
  }

  private def written(step: Step)(call: ApiCall[RevisionDeleteResult[?]]) =
    val fx = TestSession.loggedIn(TestSession.csrf(), step)
    try fx.wiki.call(call)
    finally fx.backend.assertExhausted()

  "RevisionDelete.revisions" should "send type=revision and give revision ids" in {
    val call = RevisionDelete.revisions(
      Some(PageTitle("Example page")),
      Seq(RevisionId(7001), RevisionId(7002)),
      Seq(Hide.Content, Hide.Comment),
      Seq.empty,
      Suppress.Yes,
      "Personal data"
    )
    written(step(Reply.fixture("/oversight", "revisiondelete-ok")))(call) shouldBe
      RevisionDeleteResult.Done(
        Vector(
          RevDelItem(RevisionId(7002), true, Vector(), true, true, false),
          RevDelItem(RevisionId(7001), true, Vector(), true, true, false)
        )
      )
  }

  it should "leave out the target when none is given" in {
    val call = RevisionDelete.revisions(
      None,
      Seq(RevisionId(7001)),
      Seq.empty,
      Seq(RevisionDeleteParams.Show.Comment),
      Suppress.Nochange,
      "r"
    )
    call.request.params.map((name, _) => name) shouldBe
      Vector("type", "ids", "show", "suppress", "reason")
  }

  "RevisionDelete.archived" should "send timestamps and read the items back as instants" in {
    val at = Instant.parse("2026-12-01T12:00:00Z")
    val archiveStep = Step.write(
      "action" -> "revisiondelete",
      "type" -> "archive",
      "ids" -> "20261201120000",
      "target" -> "Example page",
      "hide" -> "content|comment",
      "suppress" -> "yes",
      "reason" -> "Personal data"
    )(Reply.fixture("/oversight", "revisiondelete-archive"))
    val call = RevisionDelete.archived(
      PageTitle("Example page"),
      Seq(at),
      Seq(Hide.Content, Hide.Comment),
      Seq.empty,
      Suppress.Yes,
      "Personal data"
    )
    written(archiveStep)(call) shouldBe
      RevisionDeleteResult.Done(Vector(RevDelItem(at, true, Vector(), true, true, false)))
  }

  "RevisionDelete.logEntries" should "send type=logging without a target and give log ids" in {
    val logStep = Step.write(
      "action" -> "revisiondelete",
      "type" -> "logging",
      "ids" -> "43|44",
      "hide" -> "content|user",
      "suppress" -> "yes",
      "reason" -> "Personal data"
    )(
      Reply.json(
        """{"revisiondelete":{"status":"Success","type":"logging","items":[""" +
          """{"id":43,"actionhidden":true,"userhidden":true},""" +
          """{"id":"44","actionhidden":true,"userhidden":true}]}}"""
      )
    )
    val call = RevisionDelete.logEntries(
      Seq(LogId(43), LogId(44)),
      Seq(Hide.Content, Hide.User),
      Seq.empty,
      Suppress.Yes,
      "Personal data"
    )
    written(logStep)(call) shouldBe
      RevisionDeleteResult.Done(
        Vector(
          RevDelItem(LogId(43), true, Vector(), true, false, true),
          RevDelItem(LogId(44), true, Vector(), true, false, true)
        )
      )
  }

  it should "send no hide when nothing is hidden" in {
    val call =
      RevisionDelete.logEntries(Seq(LogId(43)), Seq.empty, Seq.empty, Suppress.Nochange, "r")
    call.request.params.map((name, _) => name) shouldBe Vector("type", "ids", "suppress", "reason")
  }

  it should "refuse plain numbers and revision ids where log ids belong" in {
    typeCheckErrors(
      "RevisionDelete.logEntries(Seq(43L), Nil, Nil, Suppress.Yes, \"r\")"
    ) should not be empty
    typeCheckErrors(
      "RevisionDelete.logEntries(Seq(RevisionId(43)), Nil, Nil, Suppress.Yes, \"r\")"
    ) should not be empty
  }

  private val fraction = Instant.parse("2026-12-01T12:00:00.500Z")

  private def archivedFraction =
    RevisionDelete.archived(PageTitle("Example"), Seq(fraction), Nil, Nil, Suppress.Yes, "r")

  it should "refuse an instant with a fraction of a second inside F, sending nothing" in {
    val fx = TestSession.loggedIn()
    val error = intercept[IllegalArgumentException](fx.wiki.call(archivedFraction))
    error.getMessage should include("2026-12-01T12:00:00.500Z")
    error.getMessage should include("whole second")
    fx.backend.assertExhausted()
  }

  it should "refuse a fraction of a second in a lazy sequence before sending, a dry run too" in {
    def lazyFraction =
      RevisionDelete.archived(PageTitle("Example"), LazyList(fraction), Nil, Nil, Suppress.Yes, "r")
    val fx = TestSession.loggedIn()
    intercept[IllegalArgumentException](fx.wiki.call(lazyFraction))
    fx.backend.assertExhausted()
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), backend)
    intercept[IllegalArgumentException](wiki.call(lazyFraction))
    backend.assertExhausted()
  }

  private def response(json: String) = ApiResponse(ujson.read(json), Nil, None, true)

  "RevisionDelete.oldFiles" should "send type=oldimage and read the items back as instants" in {
    val call = RevisionDelete.oldFiles(
      FileName("Example.png"),
      Seq(replaced),
      Seq(Hide.Content),
      Seq.empty,
      Suppress.Nochange,
      "r"
    )
    call.request.params shouldBe Vector(
      "type" -> ParamValue.Single("oldimage"),
      "target" -> ParamValue.Single("File:Example.png"),
      "ids" -> ParamValue.Multi(Seq("20261201000000")),
      "hide" -> ParamValue.Multi(Seq("content")),
      "suppress" -> ParamValue.Single("nochange"),
      "reason" -> ParamValue.Single("r")
    )
    call.decode(
      response("""{"revisiondelete":{"items":[{"id":"20261201000000","contenthidden":true}]}}""")
    ) shouldBe RevisionDeleteResult.Done(
      Vector(RevDelItem(replaced, true, Vector(), true, false, false))
    )
  }

  it should "refuse an old file's instant with a fraction of a second inside F, sending nothing" in {
    val fx = TestSession.loggedIn()
    val error = intercept[IllegalArgumentException](
      fx.wiki.call(RevisionDelete.oldFiles(file, LazyList(fraction), Nil, Nil, Suppress.Yes, "r"))
    )
    error.getMessage should include("whole second")
    fx.backend.assertExhausted()
  }

  "RevisionDelete.fileArchives" should "send type=filearchive and give file archive ids" in {
    val call = RevisionDelete.fileArchives(
      file,
      Seq(FileArchiveId(5), FileArchiveId(6)),
      Seq(Hide.Content),
      Seq.empty,
      Suppress.Yes,
      "r"
    )
    call.request.params.take(3) shouldBe Vector(
      "type" -> ParamValue.Single("filearchive"),
      "target" -> ParamValue.Single("File:Example.png"),
      "ids" -> ParamValue.Multi(Seq("5", "6"))
    )
    call.decode(response("""{"revisiondelete":{"items":[{"id":6}]}}""")) shouldBe
      RevisionDeleteResult.Done(
        Vector(RevDelItem(FileArchiveId(6), true, Vector(), false, false, false))
      )
  }

  it should "not throw when a call with a fraction of a second is only built" in {
    noException should be thrownBy archivedFraction
  }

  it should "refuse revision ids where timestamps belong" in {
    typeCheckErrors(
      "RevisionDelete.archived(\"Example\", Seq(RevisionId(1)), Nil, Nil, Suppress.Yes, \"r\")"
    ) should not be empty
  }

  it should "map its error codes, keeping the API error as the cause" in {
    def failed(code: String) = intercept[RevisionDeleteError](run(err(code)))
    failed("needtarget") shouldBe a[RevisionDeleteError.NeedTarget]
    failed("revdel-needtarget") shouldBe a[RevisionDeleteError.NeedTarget]
    failed("revdelete-only-restricted") shouldBe a[RevisionDeleteError.OnlyRestricted]
    failed("permissiondenied") should matchPattern {
      case RevisionDeleteError.NotAllowed("permissiondenied", _) =>
    }
    failed("badaccess-groups") should matchPattern {
      case RevisionDeleteError.NotAllowed("badaccess-groups", _) =>
    }
    for code <- Seq("needtarget", "revdelete-only-restricted", "permissiondenied", "badparams") do
      withClue(code)(failed(code).getCause should matchPattern {
        case ApiError(`code`, _, _, _, _) =>
      })
    failed("badparams") shouldBe a[RevisionDeleteError.Other]
  }

  it should "map a block of the account to Blocked" in {
    for code <- Seq("blocked", "autoblocked") do
      withClue(code) {
        val error = intercept[RevisionDeleteError](run(err(code)))
        error shouldBe RevisionDeleteError.Blocked(code)
        error.getCause should matchPattern { case ApiError(`code`, _, _, _, _) => }
      }
  }

  it should "report ratelimited and readonly after the retries" in {
    val limited = intercept[RevisionDeleteError](twice("ratelimited"))
    limited shouldBe RevisionDeleteError.RateLimited(2)
    limited.getCause should matchPattern {
      case RetriesExhausted(2, ApiError("ratelimited", _, _, _, _)) =>
    }
    val readOnly = intercept[RevisionDeleteError](twice("readonly"))
    readOnly shouldBe RevisionDeleteError.ReadOnly(2)
    readOnly.getCause shouldBe a[RetriesExhausted]
  }

  it should "leave failures that are not API errors alone" in {
    intercept[HttpError](run(Reply.status(403, "denied"))) shouldBe HttpError(403, None, "denied")
  }

  it should "answer a dry run without sending" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), backend)
    wiki.call(RevisionDelete(params)) shouldBe RevisionDeleteResult.DryRun(
      RevisionDelete(params).request
    )
    backend.assertExhausted()
  }
