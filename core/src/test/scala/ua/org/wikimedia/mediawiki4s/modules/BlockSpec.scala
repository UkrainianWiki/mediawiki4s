package ua.org.wikimedia.mediawiki4s.modules

import java.net.URLDecoder
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.BlockResult
import ua.org.wikimedia.mediawiki4s.testkit.*

class BlockSpec extends AnyFlatSpec with Matchers:

  private val params = BlockParams()
    .user("ExampleVandal")
    .expiry("infinite")
    .hidename()
    .reblock()
    .nocreate()
    .autoblock()
    .reason("Abuse")

  private def step(reply: Reply) =
    Step.write(
      "action" -> "block",
      "user" -> "ExampleVandal",
      "expiry" -> "infinite",
      "hidename" -> "",
      "reblock" -> "",
      "nocreate" -> "",
      "autoblock" -> "",
      "reason" -> "Abuse"
    )(reply)

  private def run(reply: Reply) =
    val fx = TestSession.loggedIn(TestSession.csrf(), step(reply))
    try fx.wiki.call(Block(params))
    finally fx.backend.assertExhausted()

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"block"}]}""")

  "Block" should "send its parameters in the order set with the token last" in {
    val scripted = ScriptedBackend.sync(
      (TestSession.login() ++ Seq(
        TestSession.csrf(),
        step(Reply.fixture("/oversight", "block-ok"))
      ))*
    )
    val backend = new PipelineTesting.Capturing(scripted)
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    wiki.session.login(TestSession.credentials)
    wiki.call(Block(params))
    scripted.assertExhausted()
    val request = Block(params).request
    (request.action, request.post, request.write, request.token) shouldBe
      ("block", true, true, Some("csrf"))
    backend.requests.last.body match
      case sttp.client4.StringBody(body, _, _) =>
        val names =
          body.split('&').toVector.map(p => URLDecoder.decode(p.takeWhile(_ != '='), "UTF-8"))
        names.last shouldBe "token"
        names.take(8) shouldBe Vector(
          "action",
          "user",
          "expiry",
          "hidename",
          "reblock",
          "nocreate",
          "autoblock",
          "reason"
        )
      case other => fail(s"not a form body: $other")
  }

  it should "read the ids, the expiry and the hidden flag, not the name or reason" in {
    run(Reply.fixture("/oversight", "block-ok")) shouldBe
      BlockResult.Blocked(Some(1003L), Some(5L), "infinite", false)
    run(Reply.fixture("/oversight", "block-hidden")) shouldBe
      BlockResult.Blocked(Some(1003L), Some(5L), "infinite", true)
    run(
      Reply.json("""{"block":{"user":"ExampleVandal","userID":0,"expiry":"","id":""}}""")
    ) shouldBe
      BlockResult.Blocked(None, None, "", false)
  }

  it should "map its error codes, keeping the API error as the cause" in {
    def failed(code: String) = intercept[BlockError](run(err(code)))
    failed("canthide") shouldBe a[BlockError.CannotHide]
    failed("ipb_hide_invalid") shouldBe a[BlockError.HideTooManyEdits]
    failed("ipb_expiry_temp") shouldBe a[BlockError.HideNotInfinite]
    failed("ipb_hide_partial") shouldBe a[BlockError.HideNotSitewide]
    failed("alreadyblocked") shouldBe a[BlockError.AlreadyBlocked]
    failed("nosuchuser") shouldBe a[BlockError.NoSuchUser]
    failed("permissiondenied") should matchPattern {
      case BlockError.NotAllowed("permissiondenied", _) =>
    }
    failed("badaccess-groups") should matchPattern {
      case BlockError.NotAllowed("badaccess-groups", _) =>
    }
    for code <- Seq("canthide", "alreadyblocked", "permissiondenied", "badparams") do
      withClue(code)(failed(code).getCause should matchPattern {
        case ApiError(`code`, _, _, _, _) =>
      })
    failed("badparams") shouldBe a[BlockError.Other]
  }

  it should "answer a dry run without sending" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), backend)
    wiki.call(Block(params)) shouldBe BlockResult.DryRun(Block(params).request)
    backend.assertExhausted()
  }
