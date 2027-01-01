package ua.org.wikimedia.mediawiki4s.modules

import java.net.URLDecoder
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.model.BlockResult
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{BlockId, UserId}
import ua.org.wikimedia.mediawiki4s.user.UserName

class BlockSpec extends AnyFlatSpec with Matchers:

  private val params = BlockParams(BlockParams.Target.Reblock(UserName("ExampleVandal")))
    .expiry("infinite")
    .hidename()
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

  /** Two attempts, each refused with `code`, under a policy of two attempts. */
  private def twice(code: String) =
    val config = TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))
    val fx = TestSession.loggedIn(config)(TestSession.csrf(), step(err(code)), step(err(code)))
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
          "reblock",
          "expiry",
          "hidename",
          "nocreate",
          "autoblock",
          "reason"
        )
      case other => fail(s"not a form body: $other")
  }

  it should "read the ids, the expiry and the hidden flag, not the name or reason" in {
    run(Reply.fixture("/oversight", "block-ok")) shouldBe
      BlockResult.Blocked(Some(UserId(1003)), Some(BlockId(5)), "infinite", false)
    run(Reply.fixture("/oversight", "block-hidden")) shouldBe
      BlockResult.Blocked(Some(UserId(1003)), Some(BlockId(5)), "infinite", true)
    run(
      Reply.json("""{"block":{"user":"ExampleVandal","userID":0,"expiry":"","id":""}}""")
    ) shouldBe
      BlockResult.Blocked(None, None, "", false)
  }

  it should "read a userID of 0, \"\" or none as no user id, and a number or string as one" in {
    def userId(field: String) =
      run(Reply.json(s"""{"block":{$field"expiry":"infinite"}}""")) match
        case BlockResult.Blocked(id, _, _, _) => id
        case other                            => fail(s"not blocked: $other")
    for field <- Seq(""""userID":0,""", """"userID":"",""", "") do
      withClue(field)(userId(field) shouldBe None)
    for field <- Seq(""""userID":1003,""", """"userID":"1003",""") do
      withClue(field)(userId(field) shouldBe Some(UserId(1003)))
  }

  it should "read a block id as it reads a user id, and what stands for none as none" in {
    def blockId(field: String) =
      run(Reply.json(s"""{"block":{"userID":1003,$field"expiry":"infinite"}}""")) match
        case BlockResult.Blocked(_, id, _, _) => id
        case other                            => fail(s"not blocked: $other")
    for value <- Seq("5", "\"5\"") do
      withClue(value)(blockId(s""""id":$value,""") shouldBe Some(BlockId(5)))
    for value <- Seq("0", "\"\"", "null", "-1", "\"x\"", "false") do
      withClue(value)(blockId(s""""id":$value,""") shouldBe None)
    blockId("") shouldBe None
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

  it should "map a block of the blocking account to Blocked" in {
    def failed(code: String) = intercept[BlockError](run(err(code)))
    for code <- Seq("blocked", "autoblocked", "ipbblocked", "ipbnounblockself") do
      withClue(code) {
        val error = failed(code)
        error shouldBe BlockError.Blocked(code)
        error.getCause should matchPattern { case ApiError(`code`, _, _, _, _) => }
      }
  }

  it should "report ratelimited and readonly after the retries" in {
    val limited = intercept[BlockError](twice("ratelimited"))
    limited shouldBe BlockError.RateLimited(2)
    limited.getCause should matchPattern {
      case RetriesExhausted(2, ApiError("ratelimited", _, _, _, _)) =>
    }
    val readOnly = intercept[BlockError](twice("readonly"))
    readOnly shouldBe BlockError.ReadOnly(2)
    readOnly.getCause shouldBe a[RetriesExhausted]
  }

  it should "leave failures that are not API errors alone" in {
    intercept[HttpError](run(Reply.status(403, "denied"))) shouldBe HttpError(403, None, "denied")
  }

  it should "answer a dry run without sending" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), backend)
    wiki.call(Block(params)) shouldBe BlockResult.DryRun(Block(params).request)
    backend.assertExhausted()
  }
