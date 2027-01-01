package ua.org.wikimedia.mediawiki4s.modules

import java.io.IOException

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.*
import ua.org.wikimedia.mediawiki4s.testkit.*

import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageRef, PageTitle}

/** The page-management writes `move`, `delete`, `undelete`, `protect` and `purge`, scripted. */
class PageManagementSpec extends AnyFlatSpec with Matchers:

  private val mv = Move(PageTitle("Example one"), PageTitle("Example two"), "r")
  private val del = Delete(PageTitle("Example one"), "r")
  private val undel = Undelete(PageTitle("Example one"), "r")
  private val prot = Protect(PageTitle("Example one"), Seq("edit" -> "sysop"), "infinite", "r")
  private val purgeTitles = Seq(
    "<bad>",
    "Special:Nothing here",
    "Special:Version",
    "Missing page",
    "MediaWiki:Mainpage",
    "other:Example",
    "Example one",
    "Example two"
  )
  private val purge = Purge.titles(purgeTitles.map(PageTitle(_)))

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"text of $code","module":"main"}]}""")

  private def mvStep(reply: Reply) =
    Step.write("action" -> "move", "to" -> "Example two", "from" -> "Example one", "reason" -> "r")(
      reply
    )

  private def delStep(reply: Reply) =
    Step.write("action" -> "delete", "title" -> "Example one", "reason" -> "r")(reply)

  private def undelStep(reply: Reply) =
    Step.write("action" -> "undelete", "title" -> "Example one", "reason" -> "r")(reply)

  private def protStep(reply: Reply) =
    Step.write(
      "action" -> "protect",
      "protections" -> "edit=sysop",
      "title" -> "Example one",
      "expiry" -> "infinite",
      "reason" -> "r"
    )(reply)

  private def purgeStep(reply: Reply) =
    Step.user("action" -> "purge", "titles" -> purgeTitles.mkString("|"))(reply)

  private def run[R](call: ApiCall[R], step: Step, config: WikiConfig = TestWiki.config): R =
    val fx = TestSession.loggedIn(config)(TestSession.csrf(), step)
    try fx.wiki.call(call)
    finally fx.backend.assertExhausted()

  /** As [[run]] for `purge`, which takes no token: no csrf token is fetched. */
  private def runPurge(call: ApiCall[PurgeResult], step: Step): PurgeResult =
    val fx = TestSession.loggedIn(step)
    try fx.wiki.call(call)
    finally fx.backend.assertExhausted()

  private def sentOf(fx: LoggedIn, action: String): Int =
    fx.sent.count(_.params.get("action").contains(action))

  private def json(body: String) = Reply.json(body)

  "the four token writes" should "be POSTed writes that need a csrf token" in {
    for call <- Seq[ApiCall[?]](mv, del, undel, prot) do
      withClue(call.request.action)(
        (call.request.post, call.request.write, call.request.token) shouldBe
          (true, true, Some("csrf"))
      )
  }

  "Move" should "decode a move with its talk page" in {
    run(mv, mvStep(Reply.fixture("/manage", "move"))) shouldBe MoveResult.Moved(
      PageTitle("Example one"),
      PageTitle("Example two"),
      redirectCreated = true,
      overRedirect = false,
      talk = Some(
        TalkMove
          .Moved(PageTitle("Talk:Example one"), PageTitle("Talk:Example two"), overRedirect = false)
      ),
      subpages = SubpageMoves.NotAttempted,
      talkSubpages = SubpageMoves.NotAttempted
    )
  }

  it should "read the talk subpages as not attempted when the target has no talk namespace" in {
    // ApiMove sends subpages-talk only with movetalk and a talk page of the target
    val call = Move(
      MoveParams(PageRef.page(PageTitle("Example one")), PageTitle("Example two"))
        .movetalk()
        .movesubpages()
    )
    val step = Step.write(
      "action" -> "move",
      "to" -> "Example two",
      "from" -> "Example one",
      "movetalk" -> "",
      "movesubpages" -> ""
    )(
      json(
        """{"move":{"from":"Example one","to":"Example two","reason":"r",""" +
          """"redirectcreated":true,"moveoverredirect":false,"subpages":[]}}"""
      )
    )
    val moved = run(call, step).asInstanceOf[MoveResult.Moved]
    (moved.talk, moved.subpages, moved.talkSubpages) shouldBe
      (None, SubpageMoves.Done(Vector.empty), SubpageMoves.NotAttempted)
  }

  it should "decode a move without a talk page" in {
    // ApiMove sets talkfrom and talkto only when it moved a talk page
    val reply =
      """{"move":{"from":"Example one","to":"Example two","reason":"r",""" +
        """"redirectcreated":false,"moveoverredirect":false}}"""
    run(mv, mvStep(json(reply))) should matchPattern {
      case MoveResult.Moved(
            PageTitle("Example one"),
            PageTitle("Example two"),
            false,
            false,
            None,
            _,
            _
          ) =>
    }
  }

  it should "decode a failed talk move and the outcome of each subpage" in {
    val call = Move(
      MoveParams(PageRef.page(PageTitle("Example one")), PageTitle("Example two"))
        .movetalk()
        .movesubpages()
    )
    val step = Step.write(
      "action" -> "move",
      "to" -> "Example two",
      "from" -> "Example one",
      "movetalk" -> "",
      "movesubpages" -> ""
    )(Reply.fixture("/manage", "move-subpages"))
    val moved = run(call, step).asInstanceOf[MoveResult.Moved]
    (moved.redirectCreated, moved.overRedirect) shouldBe (false, true)
    moved.talk should matchPattern {
      case Some(TalkMove.Failed(List(ApiMessage("articleexists", _, Some("move"), _)))) =>
    }
    moved.subpages should matchPattern {
      case SubpageMoves.Done(
            Vector(
              SubpageMove.Moved(PageTitle("Example one/A"), PageTitle("Example two/A")),
              SubpageMove.Failed(
                PageTitle("Example one/B"),
                List(ApiMessage("protectedpage", _, _, _))
              )
            )
          ) =>
    }
    moved.talkSubpages should matchPattern {
      case SubpageMoves.Refused(List(ApiMessage("namespace-nosubpages", _, _, _))) =>
    }
  }

  it should "fail loudly, naming the key, on an answer without a required key" in {
    val reply = """{"move":{"from":"Example one","reason":"r","redirectcreated":true}}"""
    val e = intercept[DecodeError](run(mv, mvStep(json(reply))))
    e.getMessage should include("move: key to is absent in {\"from\":\"Example one\"")
  }

  it should "name the module, the key's path and the row for a mistyped value, a subpage's too" in {
    val title = intercept[DecodeError](run(mv, mvStep(json("""{"move":{"from":{},"to":"B"}}"""))))
    title.getMessage should (include("move: key from: ") and include("""in {"from":{},"to":"B"}"""))
    val subpage = intercept[DecodeError](
      run(mv, mvStep(json("""{"move":{"from":"A","to":"B","subpages":[{"from":"A/x"}]}}""")))
    )
    subpage.getMessage should include("""move: key subpages[].to is absent in {"from":"A/x"}""")
  }

  it should "map each API code to its MoveError" in {
    def failed(code: String) = intercept[MoveError](run(mv, mvStep(err(code))))
    val cases = Seq[(String, MoveError => Boolean)](
      "missingtitle" -> (_ == MoveError.Missing("Example one")),
      "articleexists" -> (_ == MoveError.TargetExists("text of articleexists")),
      "selfmove" -> (_ == MoveError.SelfMove("text of selfmove")),
      "protectedpage" -> (_ == MoveError.Protected("text of protectedpage")),
      "cascadeprotected" -> (_.isInstanceOf[MoveError.Protected]),
      "protectedtitle" -> (_.isInstanceOf[MoveError.Protected]),
      "cantmove" -> (_ == MoveError.NotAllowed("cantmove", "text of cantmove")),
      "cantmove-anon" -> (_.isInstanceOf[MoveError.NotAllowed]),
      "cantmovefile" -> (_.isInstanceOf[MoveError.NotAllowed]),
      "immobilenamespace" -> (_.isInstanceOf[MoveError.NotAllowed]),
      "permissiondenied" -> (_.isInstanceOf[MoveError.NotAllowed]),
      "protectednamespace" -> (_.isInstanceOf[MoveError.NotAllowed]),
      "blocked" -> (_ == MoveError.Blocked("text of blocked")),
      "autoblocked" -> (_.isInstanceOf[MoveError.Blocked]),
      "unknownerror" -> (_.isInstanceOf[MoveError.Other])
    )
    for (code, isCase) <- cases do
      val e = failed(code)
      withClue(s"$code: $e")(isCase(e) shouldBe true)
      withClue(code)(e.getCause should matchPattern { case ApiError(`code`, _, _, _, _) => })
  }

  it should "keep missingtitle and nosuchpageid as Other for a move by page id" in {
    val call = Move(MoveParams(PageRef.Id(PageId(7)), PageTitle("Example two")))
    for code <- Seq("missingtitle", "nosuchpageid") do
      val step = Step.write("action" -> "move", "to" -> "Example two", "fromid" -> "7")(err(code))
      val e = intercept[MoveError.Other](run(call, step))
      e.error should matchPattern { case ApiError(`code`, _, _, _, _) => }
  }

  "a move whose response is lost" should "surface the failure and not be sent again" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      mvStep(Reply.fail(new IOException("read timed out")))
    )
    val e = intercept[Throwable](fx.wiki.call(mv))
    e shouldBe a[SttpClientException]
    e should not be a[MoveError]
    sentOf(fx, "move") shouldBe 1
    fx.backend.assertExhausted()
  }

  "a delete whose response is lost" should "surface the failure and not be sent again" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      delStep(Reply.fail(new IOException("read timed out")))
    )
    val e = intercept[Throwable](fx.wiki.call(del))
    e shouldBe a[SttpClientException]
    e should not be a[DeleteError]
    sentOf(fx, "delete") shouldBe 1
    fx.backend.assertExhausted()
  }

  "Delete" should "decode a deletion and a queued one" in {
    run(del, delStep(Reply.fixture("/manage", "delete"))) shouldBe
      DeleteResult.Deleted(PageTitle("Example one"), LogId(21))
    run(del, delStep(Reply.fixture("/manage", "delete-scheduled"))) shouldBe
      DeleteResult.Scheduled(PageTitle("Example one"))
  }

  it should "fail with DeleteError.Other on an answer with neither a log id nor scheduled" in {
    // ApiDelete sends logid = null when the deletion status is OK but not good (nothing deleted)
    val reply = """{"delete":{"title":"Example one","reason":"r","logid":null}}"""
    val e = intercept[DeleteError.Other](run(del, delStep(json(reply))))
    e.error should matchPattern { case ApiError("delete-failure", _, Some("delete"), _, _) => }
  }

  it should "fail loudly, naming the key, on an answer without a title" in {
    val e = intercept[DecodeError](run(del, delStep(json("""{"delete":{"logid":21}}"""))))
    e.getMessage should include("title")
  }

  it should "map missingtitle, bigdelete and permissiondenied" in {
    def failed(code: String) = intercept[DeleteError](run(del, delStep(err(code))))
    failed("missingtitle") shouldBe DeleteError.Missing("Example one")
    failed("bigdelete") shouldBe DeleteError.TooBig("text of bigdelete")
    failed("permissiondenied") shouldBe
      DeleteError.NotAllowed("permissiondenied", "text of permissiondenied")
    failed("protectedpage") shouldBe DeleteError.NotAllowed(
      "protectedpage",
      "text of protectedpage"
    )
    failed("cantdelete") shouldBe DeleteError.NotAllowed("cantdelete", "text of cantdelete")
    failed("blocked") shouldBe DeleteError.Blocked("text of blocked")
    failed("articleexists") shouldBe a[DeleteError.Other]
    failed("selfmove") shouldBe a[DeleteError.Other]
    for code <- Seq("missingtitle", "bigdelete", "permissiondenied", "articleexists") do
      withClue(code)(failed(code).getCause should matchPattern {
        case ApiError(`code`, _, _, _, _) =>
      })
  }

  it should "keep nosuchpageid as Other for a deletion by page id" in {
    val call = Delete(DeleteParams(PageRef.Id(PageId(7))))
    val step = Step.write("action" -> "delete", "pageid" -> "7")(err("nosuchpageid"))
    intercept[DeleteError.Other](run(call, step)).error should matchPattern {
      case ApiError("nosuchpageid", _, _, _, _) =>
    }
  }

  it should "report ratelimited and readonly after the retries" in {
    val config = TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))
    def twice(code: String) =
      val fx = TestSession.loggedIn(config)(
        TestSession.csrf(),
        delStep(err(code)),
        delStep(err(code))
      )
      try fx.wiki.call(del)
      finally fx.backend.assertExhausted()
    val limited = intercept[DeleteError.RateLimited](twice("ratelimited"))
    limited.attempts shouldBe 2
    limited.getCause should matchPattern {
      case RetriesExhausted(2, ApiError("ratelimited", _, _, _, _)) =>
    }
    val readOnly = intercept[DeleteError](twice("readonly"))
    readOnly shouldBe DeleteError.ReadOnly(2)
    readOnly.getCause shouldBe a[RetriesExhausted]
  }

  it should "leave failures that are not API errors alone" in {
    intercept[HttpError](run(del, delStep(Reply.status(403, "denied")))) shouldBe
      HttpError(403, None, "denied")
  }

  "Undelete" should "decode a restoration and map undelete-no-results and cantundelete" in {
    run(undel, undelStep(Reply.fixture("/manage", "undelete"))) shouldBe
      UndeleteResult.Restored(PageTitle("Example one"), 2, 0)
    // What the container answers for a page with nothing in the deletion archive: the status's
    // non-fatal undelete-no-results, then the cantundelete that ApiUndelete fails with.
    val nothing = json(
      """{"errors":[{"code":"undelete-no-results","text":"text of undelete-no-results",""" +
        """"module":"undelete"},{"code":"cantundelete","text":"text of cantundelete",""" +
        """"module":"undelete"}]}"""
    )
    val e = intercept[UndeleteError](run(undel, undelStep(nothing)))
    e shouldBe UndeleteError.NothingToRestore("text of undelete-no-results")
    e.getCause should matchPattern {
      case ApiError("undelete-no-results", _, _, _, List(ApiMessage("cantundelete", _, _, _))) =>
    }
    intercept[UndeleteError](run(undel, undelStep(err("cantundelete")))) shouldBe
      UndeleteError.NothingToRestore("text of cantundelete")
  }

  it should "map the permission, protection and block codes, and Other for the rest" in {
    def failed(code: String) = intercept[UndeleteError](run(undel, undelStep(err(code))))
    failed("permissiondenied") shouldBe
      UndeleteError.NotAllowed("permissiondenied", "text of permissiondenied")
    failed("protectedtitle") shouldBe
      UndeleteError.NotAllowed("protectedtitle", "text of protectedtitle")
    failed("blocked") shouldBe UndeleteError.Blocked("text of blocked")
    failed("missingtitle") shouldBe a[UndeleteError.Other]
    failed("articleexists") shouldBe a[UndeleteError.Other]
  }

  it should "fail loudly, naming the key, on an answer without the counts" in {
    val reply = """{"undelete":{"title":"Example one","fileversions":0,"reason":"r"}}"""
    intercept[DecodeError](run(undel, undelStep(json(reply)))).getMessage should
      include("revisions")
  }

  "Protect" should "send action=level pairs and decode the applied protections" in {
    val call =
      Protect(PageTitle("Example one"), Seq("edit" -> "sysop", "move" -> "all"), "infinite", "r")
    val step = Step.write(
      "action" -> "protect",
      "protections" -> "edit=sysop|move=all",
      "title" -> "Example one",
      "expiry" -> "infinite",
      "reason" -> "r"
    )(Reply.fixture("/manage", "protect"))
    run(call, step) shouldBe ProtectResult.Protected(
      PageTitle("Example one"),
      Vector(
        AppliedProtection("edit", Some("sysop"), "infinite"),
        AppliedProtection("move", None, "infinite")
      )
    )
  }

  it should "fail loudly on a protection without an action or without an expiry" in {
    def answer(protection: String) =
      s"""{"protect":{"title":"Example one","reason":"r","protections":[$protection]}}"""
    intercept[DecodeError](
      run(prot, protStep(json(answer("""{"expiry":"infinite"}"""))))
    ).getMessage should include("protections")
    intercept[DecodeError](
      run(prot, protStep(json(answer("""{"edit":"sysop"}"""))))
    ).getMessage should include("expiry")
  }

  it should "map an invalid level and an invalid expiry" in {
    def failed(code: String) = intercept[ProtectError](run(prot, protStep(err(code))))
    failed("protect-invalidlevel") shouldBe
      ProtectError.InvalidLevel("protect-invalidlevel", "text of protect-invalidlevel")
    failed("protect-invalidaction") shouldBe a[ProtectError.InvalidLevel]
    failed("pastexpiry") shouldBe ProtectError.InvalidExpiry("pastexpiry", "text of pastexpiry")
    failed("invalidexpiry") shouldBe a[ProtectError.InvalidExpiry]
    failed("toofewexpiries") shouldBe a[ProtectError.InvalidExpiry]
    failed("missingtitle") shouldBe ProtectError.Missing("Example one")
    // ApiProtect answers missingtitle-createonly for a missing page, unless it protects `create`
    failed("missingtitle-createonly") shouldBe ProtectError.Missing("Example one")
    failed("cascadeprotected") shouldBe
      ProtectError.NotAllowed("cascadeprotected", "text of cascadeprotected")
    failed("autoblocked") shouldBe ProtectError.Blocked("text of autoblocked")
    failed("articleexists") shouldBe a[ProtectError.Other]
    failed("protect-invalidlevel").getCause should matchPattern {
      case ApiError("protect-invalidlevel", _, _, _, _) =>
    }
  }

  "Purge" should "be a paced write without a token and decode each page" in {
    (purge.request.post, purge.request.write, purge.request.token) shouldBe (true, true, None)
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      delStep(Reply.fixture("/manage", "delete")),
      purgeStep(Reply.fixture("/manage", "purge"))
    )
    fx.wiki.call(del)
    fx.wiki.call(purge) shouldBe PurgeResult.Purged(
      Vector(
        PurgedPage.Invalid(
          PageTitle("<bad>"),
          ApiMessage(
            "title-invalid-characters",
            "The requested page title contains invalid characters: \"<\".",
            None,
            ujson.Null
          )
        ),
        PurgedPage.Special(PageTitle("Special:Nothing here")),
        PurgedPage.Special(PageTitle("Special:Version")),
        PurgedPage.Missing(Namespace.Main, PageTitle("Missing page")),
        PurgedPage.Missing(Namespace.MediaWiki, PageTitle("MediaWiki:Mainpage")),
        PurgedPage.Interwiki(PageTitle("other:Example"), "other"),
        PurgedPage
          .Found(Namespace.Main, PageTitle("Example one"), purged = true, linkUpdate = true),
        PurgedPage.Found(
          Namespace.Main,
          PageTitle("Example two"),
          purged = false,
          linkUpdate = false
        )
      )
    )
    fx.time.slept shouldBe Vector(10.seconds)
    fx.backend.assertExhausted()
  }

  it should "decode a missing page id and a missing revision id" in {
    val call = Purge(PurgeParams().pages(PageSelection.Ids(Seq(PageId(101)))))
    val step = Step.user("action" -> "purge", "pageids" -> "101")(
      json("""{"batchcomplete":true,"purge":[{"pageid":101,"missing":true}]}""")
    )
    runPurge(call, step) shouldBe PurgeResult.Purged(Vector(PurgedPage.MissingId(PageId(101L))))
    val byRev = Purge(PurgeParams().pages(PageSelection.Revisions(Seq(RevisionId(5001)))))
    val revStep = Step.user("action" -> "purge", "revids" -> "5001")(
      json("""{"batchcomplete":true,"purge":[{"revid":5001,"missing":true}]}""")
    )
    runPurge(byRev, revStep) shouldBe PurgeResult.Purged(
      Vector(PurgedPage.MissingRevision(RevisionId(5001)))
    )
  }

  it should "fail loudly, naming the key, on a page without a title" in {
    val reply = """{"batchcomplete":true,"purge":[{"ns":0,"purged":true}]}"""
    intercept[DecodeError](runPurge(purge, purgeStep(json(reply)))).getMessage should include(
      "title"
    )
  }

  it should "fail loudly on an invalid title whose reason is not a message object" in {
    val reply =
      """{"batchcomplete":true,"purge":[{"title":"<bad>","invalidreason":"bad","invalid":true}]}"""
    intercept[DecodeError](runPurge(purge, purgeStep(json(reply)))).getMessage should
      include("invalidreason")
  }

  it should "show at most 200 characters of a value it cannot read" in {
    val long = "x" * 500
    val reason =
      s"""{"batchcomplete":true,"purge":[{"title":"<bad>","invalidreason":"$long","invalid":true}]}"""
    val message = intercept[DecodeError](runPurge(purge, purgeStep(json(reason)))).getMessage
    message should include("x" * 150)
    message should not include ("x" * 250)
    val noArray = s"""{"batchcomplete":true,"other":"$long"}"""
    val body = intercept[DecodeError](runPurge(purge, purgeStep(json(noArray)))).getMessage
    body should include("no purge array")
    body should not include ("x" * 250)
  }

  it should "fail with the ApiError itself, having no typed errors" in {
    intercept[ApiError](runPurge(purge, purgeStep(err("blocked")))).code shouldBe "blocked"
  }

  "a dry run" should "send none of the five and return the would-be request" in {
    val seen = Vector.newBuilder[ApiRequest]
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))()
    fx.wiki.call(mv) shouldBe MoveResult.DryRun(mv.request)
    fx.wiki.call(del) shouldBe DeleteResult.DryRun(del.request)
    fx.wiki.call(undel) shouldBe UndeleteResult.DryRun(undel.request)
    fx.wiki.call(prot) shouldBe ProtectResult.DryRun(prot.request)
    fx.wiki.call(purge) shouldBe PurgeResult.DryRun(purge.request)
    seen.result().map(_.action) shouldBe Vector("move", "delete", "undelete", "protect", "purge")
    fx.sent shouldBe empty
    fx.backend.assertExhausted()
  }

  "the convenience forms" should "build the requests of their params" in {
    mv.request shouldBe
      Move(
        MoveParams(PageRef.page(PageTitle("Example one")), PageTitle("Example two")).reason("r")
      ).request
    del.request shouldBe Delete(
      DeleteParams(PageRef.page(PageTitle("Example one"))).reason("r")
    ).request
    undel.request shouldBe Undelete(UndeleteParams(PageTitle("Example one")).reason("r")).request
    prot.request shouldBe Protect(
      ProtectParams(PageRef.page(PageTitle("Example one")), Seq("edit=sysop"))
        .expiry("infinite")
        .reason("r")
    ).request
    purge.request shouldBe
      Purge(PurgeParams().pages(PageSelection.Titles(purgeTitles.map(PageTitle(_))))).request
  }
