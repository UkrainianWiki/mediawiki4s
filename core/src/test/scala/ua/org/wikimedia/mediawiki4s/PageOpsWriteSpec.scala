package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.IOException
import java.time.Instant
import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import scala.util.Failure
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.EditTesting.*
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.modules.EditError
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** `wiki.pages.save`, `edit` and `addSection` on a logged-in scripted wiki. Every case scripts the
  * exact parameters of each request, counts the edits sent and ends with `assertExhausted()`.
  */
class PageOpsWriteSpec extends AnyFlatSpec with Matchers:

  private val csrf = TestSession.csrf()

  private def logged(steps: Step*): LoggedIn = TestSession.loggedIn(steps*)

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")

  private val NoLogin =
    "a write needs a login: no credentials are set (WikiConfig.anonymousWrites allows anonymous writes)"

  /** A wiki on `config` that never logged in, over `steps`. */
  private def anonymous(config: WikiConfig, steps: Step*) =
    val backend = ScriptedBackend.sync(steps*)
    (Wiki(config, backend)(using VirtualTime[sttp.shared.Identity]), backend)

  "a write on a wiki that never logged in" should "be refused after the read, sending no token request and no edit" in {
    val (wiki, backend) =
      anonymous(TestWiki.config, read(10, "old").anonymous, read(10, "old").anonymous)
    intercept[IllegalStateException](
      wiki.pages.save(PageTitle("Sandbox"), "new", "s")
    ).getMessage shouldBe
      NoLogin
    intercept[IllegalStateException](
      wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")
    ).getMessage shouldBe NoLogin
    // Each read was sent; no token request and no edit.
    backend.sent.map(_.params("action")) shouldBe Vector("query", "query")
    backend.sent.flatMap(_.params.get("meta")) shouldBe empty
    backend.assertExhausted()
  }

  it should "be sent without assert when anonymous writes are allowed" in {
    val (wiki, backend) = anonymous(
      TestWiki.config.copy(anonymousWrites = true),
      read(10, "old").anonymous,
      csrf.anonymous,
      write(10, "new")(saved).anonymous
    )
    wiki.pages.save(PageTitle("Sandbox"), "new", "s") shouldBe a[EditResult.Saved]
    backend.sent.foreach(_.params.get("assert") shouldBe None)
    backend.assertExhausted()
  }

  it should "be refused again after a logout" in {
    val fx = logged(
      csrf,
      Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}")),
      read(10, "old").anonymous
    )
    fx.wiki.session.logout
    exhausted(fx) {
      intercept[IllegalStateException](
        fx.wiki.pages.save(PageTitle("Sandbox"), "new", "s")
      ).getMessage
    } shouldBe NoLogin
    edits(fx) shouldBe 0
  }

  "save" should "guard an existing page with baserevid, starttimestamp and nocreate" in {
    val fx = logged(read(10, "old"), csrf, write(10, "new")(saved))
    exhausted(fx)(fx.wiki.pages.save(PageTitle("Sandbox"), "new", "s")) shouldBe EditResult.Saved(
      PageId(7L),
      PageTitle("Sandbox"),
      Some(RevisionId(10)),
      RevisionId(11),
      Instant.parse("2026-01-02T03:04:05Z"),
      created = false
    )
  }

  it should "create a missing page with createonly" in {
    val fx = logged(
      missing,
      csrf,
      Step.write(
        "action" -> "edit",
        "title" -> "Sandbox",
        "text" -> "new",
        "summary" -> "s",
        "createonly" -> ""
      )(Reply.fixture("/edit", "created"))
    )
    val result = exhausted(fx)(fx.wiki.pages.save(PageTitle("Sandbox"), "new", "s"))
    result should matchPattern { case EditResult.Saved(_, _, _, _, _, true) => }
  }

  it should "fail with EditError.Conflict and not try again" in {
    val fx = logged(read(10, "old"), csrf, write(10, "new")(conflict))
    exhausted(fx) {
      an[EditError.Conflict] should be thrownBy fx.wiki.pages.save(PageTitle("Sandbox"), "new", "s")
    }
    edits(fx) shouldBe 1
  }

  "edit" should "read, transform and save" in {
    val fx = logged(read(10, "old"), csrf, write(10, "old!")(saved))
    exhausted(fx)(fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")) shouldBe a[
      EditResult.Saved
    ]
  }

  it should "send nothing and say so when the transform returns the same text" in {
    val fx = logged(read(10, "old"))
    exhausted(fx)(fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(identity)) shouldBe
      EditResult.Unchanged(PageId(7L), PageTitle("Sandbox"))
    fx.sent should have size 1
  }

  it should "fail with EditError.Missing for a page that does not exist" in {
    val fx = logged(missing)
    exhausted(fx) {
      an[EditError.Missing] should be thrownBy fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(
        _ + "!"
      )
    }
    edits(fx) shouldBe 0
  }

  it should "read again and apply the transform to the fresh text after a conflict" in {
    val seen = ListBuffer.empty[String]
    val fx = logged(
      read(10, "old"),
      csrf,
      write(10, "old!")(conflict),
      read(11, "other"),
      write(11, "other!")(saved)
    )
    val result = exhausted(fx)(fx.wiki.pages.edit(PageTitle("Sandbox"), "s") { text =>
      seen += text
      text + "!"
    })
    result shouldBe a[EditResult.Saved]
    seen.toList shouldBe List("old", "other")
  }

  it should "give up with EditError.Conflict after 3 retries" in {
    val seen = ListBuffer.empty[String]
    val pairs = (1 to 4).flatMap { i =>
      val r = read(9 + i, s"v$i")
      val w = write(9 + i, s"v$i!")(conflict)
      if i == 1 then Seq(r, csrf, w) else Seq(r, w)
    }
    val fx = logged(pairs*)
    exhausted(fx) {
      an[EditError.Conflict] should be thrownBy fx.wiki.pages.edit(PageTitle("Sandbox"), "s") {
        text =>
          seen += text
          text + "!"
      }
    }
    PageOps.ConflictRetries shouldBe 3
    edits(fx) shouldBe 4
    seen.toList shouldBe List("v1", "v2", "v3", "v4")
    fx.time.slept shouldBe Vector.fill(3)(10.seconds)
  }

  it should "not send the edit again, nor read again, when the response is lost" in {
    val fx = logged(
      read(10, "old"),
      csrf,
      write(10, "old!")(Reply.fail(new IOException("read timed out")))
    )
    exhausted(fx) {
      a[SttpClientException] should be thrownBy fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(
        _ + "!"
      )
    }
    edits(fx) shouldBe 1
    fx.sent should have size 3
  }

  it should "surface any failure but a conflict at once, reading and sending nothing more" in {
    val failures = Seq[(Reply, Throwable => Boolean)](
      err("protectedpage") -> (_.isInstanceOf[EditError.Protected]),
      err("missingtitle") -> (_ == EditError.Missing("Sandbox")),
      Reply.status(503, "unavailable") -> (_.isInstanceOf[HttpError]),
      Reply.json("not json") -> (_.isInstanceOf[DecodeError])
    )
    for (reply, expected) <- failures do
      val fx = logged(read(10, "old"), csrf, write(10, "old!")(reply))
      val e =
        exhausted(fx)(intercept[Throwable](fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!")))
      withClue(e.toString)(expected(e) shouldBe true)
      edits(fx) shouldBe 1
      fx.sent should have size 3
  }

  it should "return Unchanged, sending nothing more, when the read after a conflict has the change" in {
    val fx = logged(read(10, "old"), csrf, write(10, "old!")(conflict), read(11, "old!"))
    val result = exhausted(fx) {
      fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(text =>
        if text.endsWith("!") then text else text + "!"
      )
    }
    result shouldBe EditResult.Unchanged(PageId(7L), PageTitle("Sandbox"))
    edits(fx) shouldBe 1
  }

  it should "read again and save after a conflict on Future too" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(
      Seq(
        read(10, "old"),
        csrf,
        write(10, "old!")(conflict),
        read(11, "other"),
        write(11, "other!")(saved)
      ).map(_.anonymous)*
    )
    val time = VirtualTime[Future]
    val wiki = Wiki(TestWiki.config.copy(anonymousWrites = true), backend)(using time)
    val seen = ListBuffer.empty[String]
    val result = wiki.pages.edit(PageTitle("Sandbox"), "s") { text =>
      synchronized(seen += text)
      text + "!"
    }
    Await.result(result, 10.seconds) shouldBe a[EditResult.Saved]
    synchronized(seen.toList) shouldBe List("old", "other")
    Await.result(time.slept, 10.seconds) shouldBe Vector(10.seconds)
    backend.assertExhausted()
  }

  it should "fail with EditError.Missing when the page is gone at the read after a conflict" in {
    val fx = logged(read(10, "old"), csrf, write(10, "old!")(conflict), missing)
    exhausted(fx) {
      an[EditError.Missing] should be thrownBy fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(
        _ + "!"
      )
    }
    edits(fx) shouldBe 1
  }

  it should "fail inside F when the transform throws, sending no edit" in {
    val fx = logged(read(10, "old"))
    exhausted(fx) {
      an[IllegalStateException] should be thrownBy
        fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(_ => throw new IllegalStateException("x"))
    }
    edits(fx) shouldBe 0
  }

  it should "fail the Future, not the call, when the transform throws" in {
    given ExecutionContext = ExecutionContext.global
    val step = read(10, "old")
    val backend = ScriptedBackend.future(step.anonymous)
    val wiki = Wiki(TestWiki.config, backend)
    val result =
      wiki.pages.edit(PageTitle("Sandbox"), "s")(_ => throw new IllegalStateException("x"))
    Await.ready(result, 10.seconds).value should matchPattern {
      case Some(Failure(_: IllegalStateException)) =>
    }
    backend.assertExhausted()
  }

  "a failure of the session" should "pass through edit unchanged: a refused re-login of the repair, the conflict loop not continuing" in {
    val fx = logged((Seq(read(10, "old"), csrf, write(10, "old!")(lost)) ++ refusedLogin)*)
    exhausted(fx) {
      intercept[LoginFailed](fx.wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!"))
    } shouldBe refused
    edits(fx) shouldBe 1
    fx.sent should have size 5
  }

  it should "pass the restart error through edit unchanged, sending no edit" in {
    val (wiki, backend) = loggedOutDuringToken(read(10, "old"), csrf)
    val failure = intercept[RetriesExhausted](wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!"))
    isRestartError(failure) shouldBe true
    failure.attempts shouldBe 1
    edits(backend.sent) shouldBe 0
    backend.sent should have size 3
    backend.assertExhausted()
  }

  "addSection" should "send one request with section=new and no read" in {
    val fx = logged(
      csrf,
      Step.write(
        "action" -> "edit",
        "title" -> "Talk:Sandbox",
        "section" -> "new",
        "sectiontitle" -> "Heading",
        "text" -> "body",
        "summary" -> "s"
      )(saved)
    )
    exhausted(fx)(
      fx.wiki.pages.addSection(PageTitle("Talk:Sandbox"), "Heading", "body", "s")
    ) shouldBe
      a[EditResult.Saved]
    fx.sent should have size 2
  }

  "two saves" should "be spaced by writeInterval while reads are not" in {
    val fx = logged(
      read(10, "old"),
      csrf,
      write(10, "a")(saved),
      read(11, "a"),
      write(11, "b")(saved)
    )
    exhausted(fx) {
      fx.wiki.pages.save(PageTitle("Sandbox"), "a", "s")
      fx.wiki.pages.save(PageTitle("Sandbox"), "b", "s")
    }
    fx.time.slept shouldBe Vector(10.seconds)
  }

  "a dry run" should "read, send no edit, fetch no token and return the would-be request" in {
    val seen = ListBuffer.empty[ApiRequest]
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))(
      read(10, "old")
    )
    val result = exhausted(fx)(fx.wiki.pages.save(PageTitle("Sandbox"), "new", "s"))
    val r = result match
      case EditResult.DryRun(request) => request
      case other                      => fail(s"not a dry run: $other")
    r.params should contain("baserevid" -> Single("10"))
    r.params.map((name, _) => name) should not contain "token"
    seen.toList shouldBe List(r)
    fx.time.slept shouldBe empty
  }

  it should "apply the transform once and not loop for edit" in {
    val seen = ListBuffer.empty[ApiRequest]
    val calls = ListBuffer.empty[String]
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))(
      read(10, "old")
    )
    val result = exhausted(fx)(fx.wiki.pages.edit(PageTitle("Sandbox"), "s") { text =>
      calls += text
      text + "!"
    })
    result should matchPattern { case EditResult.DryRun(_) => }
    seen.toList.flatMap(_.params) should contain allOf (
      "text" -> Single("old!"),
      "baserevid" -> Single("10")
    )
    calls.toList shouldBe List("old")
    edits(fx) shouldBe 0
  }

  it should "send nothing for addSection and return the would-be request" in {
    val seen = ListBuffer.empty[ApiRequest]
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))()
    val result =
      exhausted(fx)(fx.wiki.pages.addSection(PageTitle("Talk:Sandbox"), "Heading", "body", "s"))
    val r = result match
      case EditResult.DryRun(request) => request
      case other                      => fail(s"not a dry run: $other")
    r.params should contain allOf (
      "title" -> Single("Talk:Sandbox"),
      "section" -> Single("new"),
      "sectiontitle" -> Single("Heading")
    )
    seen.toList shouldBe List(r)
    fx.sent shouldBe empty
  }
