package ua.org.wikimedia.mediawiki4s.wikimedia

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.{PipelineTesting, RetryPolicy}
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.wikimedia.SetGlobalAccountStatusParams.{Hidden, Locked}
import ua.org.wikimedia.mediawiki4s.wikimedia.model.{
  GlobalAccountState,
  GlobalStatusResult,
  HiddenLevel
}

import java.net.URLDecoder

/** `action=setglobalaccountstatus` (CentralAuth), scripted on answers built from
  * `ApiSetGlobalAccountStatus::execute` and `CentralAuthUser::adminLockHide`.
  */
class SetGlobalAccountStatusSpec extends AnyFlatSpec with Matchers:

  private val params = SetGlobalAccountStatusParams("ExampleVandal")
    .locked(Locked.Lock)
    .hidden(Hidden.Suppressed)
    .reason("Cross-wiki abuse")

  private val Token = "gas-1+\\"

  private val tokenStep =
    Step.user("action" -> "query", "meta" -> "tokens", "type" -> "setglobalaccountstatus")(
      Reply.json(
        ujson.write(
          ujson.Obj(
            "batchcomplete" -> true,
            "query" -> ujson.Obj("tokens" -> ujson.Obj("setglobalaccountstatustoken" -> Token))
          )
        )
      )
    )

  private def step(reply: Reply) =
    Step.write(
      "action" -> "setglobalaccountstatus",
      "user" -> "ExampleVandal",
      "locked" -> "lock",
      "hidden" -> "suppressed",
      "reason" -> "Cross-wiki abuse",
      "token" -> Token
    )(reply)

  private def run(reply: Reply): GlobalStatusResult = run(TestWiki.config)(step(reply))

  private def run(config: WikiConfig)(steps: Step*): GlobalStatusResult =
    val fx = TestSession.loggedIn(config)((tokenStep +: steps)*)
    try fx.wiki.call(SetGlobalAccountStatus(params))
    finally fx.backend.assertExhausted()

  private def err(code: String, module: String = "setglobalaccountstatus") =
    Reply.json(s"""{"errors":[{"code":"$code","text":"text of $code","module":"$module"}]}""")

  /** The answer of a lock or hide that `adminLockHide` refused: the status's errors under `error`
    * (`ApiResult::addValue('error', null, ...)` of `arrayFromStatus`), and the account's state
    * after the refusal, without `reason`, in an HTTP 200 answer without `errors`.
    */
  private def refused(code: String, locked: Boolean = false, hidden: String = "") =
    Reply.json(
      s"""{"error":[[{"code":"$code","text":"text of $code"}]],""" +
        s""""setglobalaccountstatus":{"user":"ExampleVandal","locked":$locked,"hidden":"$hidden"}}"""
    )

  private val untouched = Some(GlobalAccountState(false, None))

  private def answer(locked: Boolean, hidden: String) =
    Reply.json(
      s"""{"setglobalaccountstatus":{"user":"ExampleVandal","locked":$locked,"hidden":"$hidden","reason":"Cross-wiki abuse"}}"""
    )

  "SetGlobalAccountStatus" should "post its parameters with a token of its own type, last" in {
    val scripted = ScriptedBackend.sync(
      (TestSession.login() ++ Seq(
        tokenStep,
        step(Reply.fixture("/wikimedia", "setglobalaccountstatus"))
      ))*
    )
    val backend = new PipelineTesting.Capturing(scripted)
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    wiki.session.login(TestSession.credentials)
    wiki.call(SetGlobalAccountStatus(params)) shouldBe
      GlobalStatusResult.Changed(true, Some(HiddenLevel.Suppressed))
    scripted.assertExhausted()
    val request = SetGlobalAccountStatus(params).request
    (request.action, request.post, request.write, request.token) shouldBe
      ("setglobalaccountstatus", true, true, Some("setglobalaccountstatus"))
    val sent = backend.requests.last
    sent.method.method shouldBe "POST"
    sent.body match
      case sttp.client4.StringBody(body, _, _) =>
        val names =
          body.split('&').toVector.map(p => URLDecoder.decode(p.takeWhile(_ != '='), "UTF-8"))
        names.last shouldBe "token"
        names.take(5) shouldBe Vector("action", "user", "locked", "hidden", "reason")
      case other => fail(s"not a form body: $other")
  }

  it should "read the account's state after the call, an empty hidden level as None" in {
    run(answer(true, "")) shouldBe GlobalStatusResult.Changed(true, None)
    run(answer(false, "lists")) shouldBe
      GlobalStatusResult.Changed(false, Some(HiddenLevel.Lists))
    run(answer(true, "suppressed")) shouldBe
      GlobalStatusResult.Changed(true, Some(HiddenLevel.Suppressed))
  }

  it should "fail loudly on an answer it cannot read" in {
    val unknown = intercept[DecodeError](run(answer(true, "erased")))
    unknown.getMessage should include("erased")
    val noLocked = intercept[DecodeError](
      run(Reply.json("""{"setglobalaccountstatus":{"user":"ExampleVandal","hidden":""}}"""))
    )
    noLocked.getMessage should include("locked")
    val noCode = intercept[DecodeError](
      run(
        Reply.json(
          """{"error":[[{"text":"x"}]],"setglobalaccountstatus":{"user":"ExampleVandal","locked":false,"hidden":""}}"""
        )
      )
    )
    noCode.getMessage should include("error")
  }

  it should "fail with the typed error of a refusal answered beside the account's state" in {
    def failed(code: String) = intercept[GlobalStatusError](run(refused(code)))
    failed("centralauth-admin-too-many-edits") shouldBe
      GlobalStatusError.TooManyEdits("text of centralauth-admin-too-many-edits", untouched)
    failed("centralauth-state-mismatch") shouldBe
      GlobalStatusError.StateMismatch("text of centralauth-state-mismatch", untouched)
    for code <- Seq(
        "centralauth-admin-not-authorized",
        "centralauth-admin-cannot-lock-self",
        "centralauth-admin-cannot-lock-temporary-account"
      )
    do
      withClue(code)(
        failed(code) shouldBe GlobalStatusError.NotAllowed(code, s"text of $code", untouched)
      )
    val other = failed("centralauth-something-else")
    other shouldBe a[GlobalStatusError.Other]
    other.stateAfter shouldBe untouched
    for code <- Seq("centralauth-admin-too-many-edits", "centralauth-something-else") do
      withClue(code)(failed(code).getCause should matchPattern {
        case ApiError(`code`, _, Some("setglobalaccountstatus"), _, Nil) =>
      })
  }

  it should "carry the state sent beside a refusal, also one that looks like success" in {
    // REL1_43 locks and suppresses before it reports the failed hide; master's rollback of a lock
    // is not checked: a refusal may have left part of the change applied.
    val error = intercept[GlobalStatusError](
      run(refused("centralauth-state-mismatch", locked = true, hidden = "suppressed"))
    )
    error shouldBe GlobalStatusError.StateMismatch(
      "text of centralauth-state-mismatch",
      Some(GlobalAccountState(true, Some(HiddenLevel.Suppressed)))
    )
    error.stateAfter shouldBe Some(GlobalAccountState(true, Some(HiddenLevel.Suppressed)))
    val lists = intercept[GlobalStatusError](
      run(refused("centralauth-admin-too-many-edits", hidden = "lists"))
    )
    lists.stateAfter shouldBe Some(GlobalAccountState(false, Some(HiddenLevel.Lists)))
    val unreadable = intercept[GlobalStatusError](
      run(Reply.json("""{"error":[[{"code":"centralauth-state-mismatch","text":"t"}]]}"""))
    )
    unreadable shouldBe GlobalStatusError.StateMismatch("t", None)
  }

  it should "keep every message of a refusal, the first as the error" in {
    val reply = Reply.json(
      """{"error":[[{"code":"centralauth-admin-not-authorized","text":"a"},""" +
        """{"code":"centralauth-admin-too-many-edits","text":"b","data":{"n":1000}}]],""" +
        """"setglobalaccountstatus":{"user":"ExampleVandal","locked":false,"hidden":""}}"""
    )
    val error = intercept[GlobalStatusError](run(reply))
    error shouldBe GlobalStatusError.NotAllowed("centralauth-admin-not-authorized", "a", untouched)
    error.getCause shouldBe ApiError(
      "centralauth-admin-not-authorized",
      "a",
      Some("setglobalaccountstatus"),
      ujson.Null,
      List(
        ApiMessage(
          "centralauth-admin-too-many-edits",
          "b",
          Some("setglobalaccountstatus"),
          ujson.Obj("n" -> 1000)
        )
      )
    )
  }

  it should "map the codes the module dies with, keeping the API error as the cause" in {
    def failed(code: String) = intercept[GlobalStatusError](run(err(code)))
    failed("nosuchuser") shouldBe GlobalStatusError.NoSuchAccount("text of nosuchuser")
    failed("editconflict") shouldBe GlobalStatusError.StateMismatch("text of editconflict", None)
    for code <- Seq("permissiondenied", "badaccess-groups") do
      withClue(code)(
        failed(code) shouldBe GlobalStatusError.NotAllowed(code, s"text of $code", None)
      )
    failed("missingparam") shouldBe a[GlobalStatusError.Other]
    for code <- Seq("nosuchuser", "editconflict", "permissiondenied", "missingparam") do
      withClue(code)(failed(code).stateAfter shouldBe None)
    for code <- Seq("nosuchuser", "editconflict", "permissiondenied", "missingparam") do
      withClue(code)(failed(code).getCause should matchPattern {
        case ApiError(`code`, _, _, _, _) =>
      })
  }

  it should "report ratelimited and readonly after the retries" in {
    val config = TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))
    def twice(code: String) = run(config)(step(err(code)), step(err(code)))
    val limited = intercept[GlobalStatusError](twice("ratelimited"))
    limited shouldBe GlobalStatusError.RateLimited(2)
    limited.getCause should matchPattern {
      case RetriesExhausted(2, ApiError("ratelimited", _, _, _, _)) =>
    }
    val readOnly = intercept[GlobalStatusError](twice("readonly"))
    readOnly shouldBe GlobalStatusError.ReadOnly(2)
    readOnly.getCause shouldBe a[RetriesExhausted]
    (limited.stateAfter, readOnly.stateAfter) shouldBe (None, None)
  }

  it should "leave failures that are not API errors alone" in {
    intercept[HttpError](run(Reply.status(403, "denied"))) shouldBe HttpError(403, None, "denied")
  }

  it should "fail with ModuleUnavailable when the wiki does not know the action" in {
    val unknown = intercept[ModuleUnavailable](run(err("badvalue", "main")))
    unknown shouldBe ModuleUnavailable("setglobalaccountstatus")
    unknown.getCause should matchPattern { case ApiError("badvalue", _, Some("main"), _, _) => }
    intercept[GlobalStatusError](run(err("badvalue"))) shouldBe a[GlobalStatusError.Other]
  }

  it should "answer a dry run without sending" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), backend)
    wiki.call(SetGlobalAccountStatus(params)) shouldBe
      GlobalStatusResult.DryRun(SetGlobalAccountStatus(params).request)
    backend.assertExhausted()
  }
