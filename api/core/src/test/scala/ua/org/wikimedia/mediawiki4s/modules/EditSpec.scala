package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

class EditSpec extends AnyFlatSpec with Matchers:

  private val t = Instant.parse("2026-01-01T00:00:00Z")
  private val call = Edit(EditParams(PageRef.page(PageTitle("Sandbox"))).text("new"))

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")

  private def step(reply: Reply) =
    Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "new")(reply)

  private def run(reply: Reply, config: WikiConfig = TestWiki.config) =
    val fx = TestSession.loggedIn(config)(TestSession.csrf(), step(reply))
    try fx.wiki.call(call)
    finally fx.backend.assertExhausted()

  "EditError.from" should "pass the restart error and a LoginFailed from a repair through unchanged" in {
    val restart = RetriesExhausted(
      1,
      IllegalStateException("the session changed while the request was being prepared")
    )
    val refused = LoginFailed("Failed", Some("x"))
    EditError.from(restart, Some("Sandbox")) should be theSameInstanceAs restart
    EditError.from(refused, Some("Sandbox")) should be theSameInstanceAs refused
    EditError.from(refused, None) should be theSameInstanceAs refused
  }

  "EditParams" should "yield wire names in call order" in {
    EditParams(PageRef.page(PageTitle("Sandbox")))
      .text("new")
      .summary("s")
      .baserevid(RevisionId(10))
      .starttimestamp(t)
      .nocreate()
      .minor()
      .bot()
      .tags("a", "b")
      .toParams shouldBe Vector(
      "title" -> Single("Sandbox"),
      "text" -> Single("new"),
      "summary" -> Single("s"),
      "baserevid" -> Single("10"),
      "starttimestamp" -> Single("2026-01-01T00:00:00Z"),
      "nocreate" -> Flag,
      "minor" -> Flag,
      "bot" -> Flag,
      "tags" -> Multi(Seq("a", "b"))
    )
  }

  it should "cover the remaining parameters, replace in place and omit a flag that is off" in {
    EditParams(PageRef.Id(PageId(7)))
      .section("new")
      .sectiontitle("H")
      .appendtext("a")
      .prependtext("p")
      .basetimestamp(t)
      .createonly()
      .md5("00")
      .createonly(false)
      .section("0")
      .toParams shouldBe Vector(
      "pageid" -> Single("7"),
      "section" -> Single("0"),
      "sectiontitle" -> Single("H"),
      "appendtext" -> Single("a"),
      "prependtext" -> Single("p"),
      "basetimestamp" -> Single("2026-01-01T00:00:00Z"),
      "md5" -> Single("00")
    )
  }

  "Edit" should "be a posted write that needs a csrf token" in {
    (call.request.action, call.request.post, call.request.write, call.request.token) shouldBe
      ("edit", true, true, Some("csrf"))
  }

  it should "decode a saved edit, a created page and an unchanged page" in {
    val at = Instant.parse("2026-01-02T03:04:05Z")
    run(Reply.fixture("/edit", "saved")) shouldBe
      EditResult.Saved(
        PageId(7L),
        PageTitle("Sandbox"),
        Some(RevisionId(10)),
        RevisionId(11),
        at,
        created = false
      )
    run(Reply.fixture("/edit", "created")) shouldBe
      EditResult.Saved(PageId(8L), PageTitle("New page"), None, RevisionId(12), at, created = true)
    run(Reply.fixture("/edit", "nochange")) shouldBe EditResult.Unchanged(
      PageId(7L),
      PageTitle("Sandbox")
    )
  }

  it should "read a saved edit without its old revision id" in {
    run(
      Reply.json(
        """{"edit":{"result":"Success","pageid":8,"title":"A","newrevid":12,
          |"newtimestamp":"2026-01-02T03:04:05Z"}}""".stripMargin
      )
    ) match
      case saved: EditResult.Saved => (saved.pageId, saved.oldRevId) shouldBe (PageId(8L), None)
      case other                   => fail(s"not saved: $other")
  }

  it should "turn a result other than Success into EditError.Other" in {
    val e = intercept[EditError.Other](run(Reply.fixture("/edit", "failure")))
    e.error shouldBe a[ApiError]
    e.error.asInstanceOf[ApiError].code shouldBe "edit-failure"
  }

  it should "map each API code to its EditError, keeping the API error as the cause" in {
    def failed(code: String) = intercept[EditError](run(err(code)))
    val cases = Seq[(String, EditError => Boolean)](
      "editconflict" -> (_.isInstanceOf[EditError.Conflict]),
      "pagedeleted" -> (_.isInstanceOf[EditError.Conflict]),
      "articleexists" -> (_.isInstanceOf[EditError.AlreadyExists]),
      "missingtitle" -> (_.isInstanceOf[EditError.Missing]),
      "protectedpage" -> (_.isInstanceOf[EditError.Protected]),
      "protectedtitle" -> (_.isInstanceOf[EditError.Protected]),
      "protectednamespace" -> (_.isInstanceOf[EditError.Protected]),
      "protectednamespace-interface" -> (_.isInstanceOf[EditError.Protected]),
      "blocked" -> (_.isInstanceOf[EditError.Blocked]),
      "autoblocked" -> (_.isInstanceOf[EditError.Blocked]),
      "spamblacklist" -> (_.isInstanceOf[EditError.SpamBlacklist]),
      "abusefilter-warning" -> (_.isInstanceOf[EditError.AbuseFilter]),
      "nosuchpageid" -> (_.isInstanceOf[EditError.Other]),
      "permissiondenied" -> (_.isInstanceOf[EditError.Other])
    )
    for (code, isCase) <- cases do
      val e = failed(code)
      withClue(code)(isCase(e) shouldBe true)
      withClue(code)(e.getCause should matchPattern { case ApiError(`code`, _, _, _, _) => })
    failed("missingtitle") shouldBe EditError.Missing("Sandbox")
    failed("protectedpage") shouldBe EditError.Protected("protectedpage", cascade = false)
    failed("cascadeprotected") shouldBe EditError.Protected("cascadeprotected", cascade = true)
    failed("permissiondenied") should matchPattern {
      case EditError.Other(ApiError("permissiondenied", _, _, _, _)) =>
    }
  }

  it should "keep missingtitle as EditError.Other for an edit by page id, which has no title" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      Step.write("action" -> "edit", "pageid" -> "7", "text" -> "new")(err("missingtitle"))
    )
    val e =
      try
        intercept[EditError.Other](
          fx.wiki.call(Edit(EditParams(PageRef.Id(PageId(7))).text("new")))
        )
      finally fx.backend.assertExhausted()
    e.error should matchPattern { case ApiError("missingtitle", _, _, _, _) => }
  }

  it should "read the matches of the spam blacklist and the filter of an abuse filter" in {
    val spam =
      """{"errors":[{"code":"spamblacklist","text":"blocked","data":{"spamblacklist":{"matches":["spam.example.org"]}},"module":"edit"}]}"""
    intercept[EditError](run(Reply.json(spam))) shouldBe
      EditError.SpamBlacklist("blocked", List("spam.example.org"))
    val filter =
      """{"errors":[{"code":"abusefilter-disallowed","text":"disallowed","data":{"abusefilter":{"id":3,"description":"Example filter","actions":["disallow"]}},"module":"edit"}]}"""
    intercept[EditError](run(Reply.json(filter))) shouldBe
      EditError.AbuseFilter("abusefilter-disallowed", "disallowed", Some("3"))
  }

  it should "report ratelimited and readonly after the retries" in {
    val config = TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))
    def twice(code: String) =
      val fx =
        TestSession.loggedIn(config)(TestSession.csrf(), step(err(code)), step(err(code)))
      try fx.wiki.call(call)
      finally fx.backend.assertExhausted()
    val limited = intercept[EditError.RateLimited](twice("ratelimited"))
    limited.attempts shouldBe 2
    limited.getCause should matchPattern {
      case RetriesExhausted(2, ApiError("ratelimited", _, _, _, _)) =>
    }
    val readOnly = intercept[EditError](twice("readonly"))
    readOnly shouldBe EditError.ReadOnly(2)
    readOnly.getCause shouldBe a[RetriesExhausted]
  }

  it should "leave failures that are not API errors alone" in {
    intercept[HttpError](run(Reply.status(403, "denied"))) shouldBe HttpError(403, None, "denied")
  }

  it should "decode a dry run to the would-be request" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), backend)
    wiki.call(call) shouldBe EditResult.DryRun(call.request)
    backend.assertExhausted()
  }

  "ApiCall.mapError" should "default to the error itself" in {
    ApiCall(ApiRequest("query"))(_ => 1).mapError(ApiError("x", "y")) shouldBe ApiError("x", "y")
  }
