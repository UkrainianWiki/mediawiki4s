package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.{RevDelItem, RevisionDeleteResult}
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteParams.{Hide, Suppress, Type}
import ua.org.wikimedia.mediawiki4s.testkit.*

class RevisionDeleteSpec extends AnyFlatSpec with Matchers:

  private val params = RevisionDeleteParams(Type.Revision, Seq("7001", "7002"))
    .target("Example page")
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

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"revisiondelete"}]}""")

  "RevisionDelete" should "send type, target, ids, hide and suppress with the token last" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      step(Reply.fixture("/oversight", "revisiondelete-ok"))
    )
    fx.wiki.call(RevisionDelete(params))
    fx.backend.assertExhausted()
    val request = RevisionDelete(params).request
    (request.action, request.post, request.write, request.token) shouldBe
      ("revisiondelete", true, true, Some("csrf"))
    fx.sent.last.method shouldBe "POST"
    fx.sent.last.params.get("token") shouldBe Some(TestSession.CsrfToken)
  }

  it should "read each item's outcome" in {
    run(Reply.fixture("/oversight", "revisiondelete-partial")) shouldBe
      RevisionDeleteResult.Done(
        Vector(
          RevDelItem(7001, true, Vector(), true, true, false, true),
          RevDelItem(7003, false, Vector("revdelete-hide-current"), false, false, false, false)
        )
      )
    run(Reply.fixture("/oversight", "revisiondelete-ok")) shouldBe
      RevisionDeleteResult.Done(
        Vector(
          RevDelItem(7002, true, Vector(), true, true, false, true),
          RevDelItem(7001, true, Vector(), true, true, false, true)
        )
      )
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

  it should "answer a dry run without sending" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), backend)
    wiki.call(RevisionDelete(params)) shouldBe RevisionDeleteResult.DryRun(
      RevisionDelete(params).request
    )
    backend.assertExhausted()
  }
