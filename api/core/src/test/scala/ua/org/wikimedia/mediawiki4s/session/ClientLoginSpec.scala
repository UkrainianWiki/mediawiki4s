package ua.org.wikimedia.mediawiki4s.session

import java.net.URLDecoder

import scala.collection.mutable.ArrayBuffer
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, LoginFailed, Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, Pipeline, PipelineTesting}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Single}
import ua.org.wikimedia.mediawiki4s.testkit.*

/** The `clientlogin` model (the decoder of an answer, the next step of the login machine and the
  * two requests) and the flow the session drives with it (`clientLogin`, `login` with an account).
  * The answers are written by hand from `ApiAuthManagerHelper` of MediaWiki 1.43 and 1.47
  * (`formatAuthenticationResponse`, `formatRequests`, `formatFields`), with the keys it sets for
  * `loginmessageformat=wikitext`, and synthetic values.
  */
class ClientLoginSpec extends AnyFlatSpec with Matchers:
  import ClientLogin.*

  private def answer(json: String): ApiResponse =
    ApiResponse(ujson.read(json), Nil, None, batchComplete = false)

  private val pass = """{"clientlogin":{"status":"PASS","username":"ExampleAdmin"}}"""

  private val ui =
    """{"clientlogin":{"status":"UI","requests":[{"id":"ExampleSecondFactorRequest","metadata":{},""" +
      """"required":"required","provider":"Example second factor","account":"ExampleAdmin",""" +
      """"fields":{"OATHToken":{"type":"string","label":"Code","help":"The six digits.",""" +
      """"optional":false,"sensitive":false}}}],"message":"Enter the code.",""" +
      """"messagecode":"oathauth-auth-ui"}}"""

  private val failed =
    """{"clientlogin":{"status":"FAIL","message":"Incorrect username or password entered.",""" +
      """"messagecode":"wrongpassword","canpreservestate":false}}"""

  private val redirect =
    """{"clientlogin":{"status":"REDIRECT","redirecttarget":"https://example.org/auth",""" +
      """"requests":[]}}"""

  private val restart =
    """{"clientlogin":{"status":"RESTART","requests":[],"message":"Start again.",""" +
      """"messagecode":"authmanager-authn-no-local-user","canpreservestate":false}}"""

  private val secondFactor = AuthRequest(
    "ExampleSecondFactorRequest",
    "required",
    "Example second factor",
    "ExampleAdmin",
    Vector(
      Field("OATHToken", "string", "Code", "The six digits.", false, false, None, Vector.empty)
    )
  )

  "decode" should "read each of the five statuses" in {
    decode(answer(pass)) shouldBe Status.Pass("ExampleAdmin")
    decode(answer(ui)) shouldBe Status.Ui("Enter the code.", Vector(secondFactor))
    decode(answer(failed)) shouldBe
      Status.Fail("Incorrect username or password entered.", "wrongpassword")
    decode(answer(redirect)) shouldBe Status.Redirect("https://example.org/auth", Vector.empty)
    decode(answer(restart)) shouldBe Status.Restart("Start again.")
  }

  it should "keep the requests and their fields in the order sent, with their flags" in {
    val two =
      """{"clientlogin":{"status":"UI","message":"Change the password.","messagecode":"x",""" +
        """"requests":[""" +
        """{"id":"ExampleResetRequest","metadata":{},"required":"optional",""" +
        """"provider":"Reset","account":"ExampleAdmin","fields":{""" +
        """"password":{"type":"password","label":"New","help":"A new password.",""" +
        """"optional":false,"sensitive":true},""" +
        """"retype":{"type":"password","label":"Again","help":"The same again.",""" +
        """"optional":false,"sensitive":true},""" +
        """"skipReset":{"type":"button","label":"Skip","help":"Keep it.",""" +
        """"optional":true,"sensitive":false}}},""" +
        """{"id":"ExampleNoticeRequest","metadata":{"k":"v"},"required":"primary-required",""" +
        """"provider":"Notice","account":"ExampleAdmin","fields":{}}]}}"""
    decode(answer(two)) shouldBe Status.Ui(
      "Change the password.",
      Vector(
        AuthRequest(
          "ExampleResetRequest",
          "optional",
          "Reset",
          "ExampleAdmin",
          Vector(
            Field(
              "password",
              "password",
              "New",
              "A new password.",
              false,
              true,
              None,
              Vector.empty
            ),
            Field(
              "retype",
              "password",
              "Again",
              "The same again.",
              false,
              true,
              None,
              Vector.empty
            ),
            Field("skipReset", "button", "Skip", "Keep it.", true, false, None, Vector.empty)
          )
        ),
        AuthRequest("ExampleNoticeRequest", "primary-required", "Notice", "ExampleAdmin", Vector())
      )
    )
  }

  it should "read a field's value and options, and none for a field without them" in {
    // As ConfirmEdit asks for a captcha on a login after a wrong password: a hidden id that the
    // answer sends back, a null-type field that only shows its text, and the word to type.
    val captcha =
      """{"clientlogin":{"status":"UI","message":"Solve the captcha.","messagecode":"c",""" +
        """"requests":[{"id":"ExampleCaptchaRequest","metadata":{},"required":"required",""" +
        """"provider":"Captcha","account":"ExampleCaptchaRequest","fields":{""" +
        """"captchaId":{"type":"hidden","value":"5001","label":"Id","help":"The captcha.",""" +
        """"optional":false,"sensitive":false},""" +
        """"captchaInfo":{"type":"null","value":"Type the word you see.","label":"Info",""" +
        """"help":"How to answer.","optional":true,"sensitive":false},""" +
        """"captchaWord":{"type":"string","label":"Word","help":"The word.",""" +
        """"optional":false,"sensitive":false},""" +
        """"exampleLanguage":{"type":"select","value":"en","options":{"en":"English",""" +
        """"uk":"Ukrainian","0":"Other"},"label":"Language","help":"A language.",""" +
        """"optional":true,"sensitive":false},""" +
        """"exampleFlags":{"type":"multiselect","options":{},"label":"Flags","help":"None.",""" +
        """"optional":true,"sensitive":false},""" +
        """"exampleNull":{"type":"checkbox","value":null,"label":"Keep","help":"Stay.",""" +
        """"optional":true,"sensitive":false},""" +
        """"exampleCount":{"type":"string","value":3,"label":"Count","help":"A number.",""" +
        """"optional":true,"sensitive":false}}}]}}"""
    decode(answer(captcha)) match
      case Status.Ui(_, Vector(request)) =>
        request.fields.map(f => (f.name, f.kind, f.value, f.options)) shouldBe Vector(
          ("captchaId", "hidden", Some("5001"), Vector.empty),
          ("captchaInfo", "null", Some("Type the word you see."), Vector.empty),
          ("captchaWord", "string", None, Vector.empty),
          (
            "exampleLanguage",
            "select",
            Some("en"),
            Vector("en" -> "English", "uk" -> "Ukrainian", "0" -> "Other")
          ),
          ("exampleFlags", "multiselect", None, Vector.empty),
          ("exampleNull", "checkbox", None, Vector.empty),
          ("exampleCount", "string", Some("3"), Vector.empty)
        )
      case other => fail(s"not one UI request: $other")
  }

  it should "read the empty message and label 1.47 sends for a UI answer and a field without them" in {
    // MediaWiki 1.47's newUI may be given no message, and a null-type field may have no label:
    // formatAuthenticationResponse and formatFields then send "" (a RawMessage of '')
    val bare =
      """{"clientlogin":{"status":"UI","message":"","messagecode":"rawmessage",""" +
        """"requests":[{"id":"ExampleNoticeRequest","metadata":{},"required":"required",""" +
        """"provider":"Notice","account":"ExampleNoticeRequest","fields":{""" +
        """"notice":{"type":"null","value":"Read this.","label":"","help":"A notice.",""" +
        """"optional":false,"sensitive":false}}}]}}"""
    decode(answer(bare)) match
      case Status.Ui(message, Vector(request)) =>
        message shouldBe ""
        request.fields.map(f => (f.name, f.label)) shouldBe Vector("notice" -> "")
      case other => fail(s"not one UI request: $other")
  }

  it should "fail with DecodeError for an unknown status or a missing value the status always has" in {
    val broken = Seq(
      """{"clientlogin":{"status":"NEW"}}""",
      """{"batchcomplete":true}""",
      """{"clientlogin":{"username":"ExampleAdmin"}}""",
      """{"clientlogin":{"status":"PASS"}}""",
      """{"clientlogin":{"status":"FAIL","message":"m"}}""",
      """{"clientlogin":{"status":"FAIL","messagecode":"c"}}""",
      """{"clientlogin":{"status":"RESTART","messagecode":"c","requests":[]}}""",
      """{"clientlogin":{"status":"UI","messagecode":"c","requests":[]}}""",
      """{"clientlogin":{"status":"UI","message":"m","messagecode":"c"}}""",
      """{"clientlogin":{"status":"REDIRECT","requests":[]}}""",
      """{"clientlogin":{"status":"REDIRECT","redirecttarget":"https://example.org/auth"}}""",
      // A request without its fields, and a field without its help.
      """{"clientlogin":{"status":"UI","message":"m","messagecode":"c","requests":[""" +
        """{"id":"R","metadata":{},"required":"required","provider":"p","account":"a"}]}}""",
      """{"clientlogin":{"status":"UI","message":"m","messagecode":"c","requests":[""" +
        """{"id":"R","metadata":{},"required":"required","provider":"p","account":"a",""" +
        """"fields":{"f":{"type":"string","label":"l","optional":false,"sensitive":false}}}]}}""",
      // Options that are not an object of labels.
      """{"clientlogin":{"status":"UI","message":"m","messagecode":"c","requests":[""" +
        """{"id":"R","metadata":{},"required":"required","provider":"p","account":"a",""" +
        """"fields":{"f":{"type":"select","options":["a"],"label":"l","help":"h",""" +
        """"optional":false,"sensitive":false}}}]}}""",
      """{"clientlogin":{"status":"UI","message":"m","messagecode":"c","requests":[""" +
        """{"id":"R","metadata":{},"required":"required","provider":"p","account":"a",""" +
        """"fields":{"f":{"type":"select","options":{"a":1},"label":"l","help":"h",""" +
        """"optional":false,"sensitive":false}}}]}}"""
    )
    broken.foreach(json => withClue(json)(intercept[DecodeError](decode(answer(json)))))
  }

  "Status.name" should "be the status as the wiki spells it" in {
    Seq(
      Status.Pass("A"),
      Status.Fail("m", "c"),
      Status.Ui("m", Vector.empty),
      Status.Redirect("https://example.org/auth", Vector.empty),
      Status.Restart("m")
    ).map(_.name) shouldBe Seq("PASS", "FAIL", "UI", "REDIRECT", "RESTART")
  }

  "move" should "follow the table" in {
    move(Status.Pass("A"), 0, 0) shouldBe Move.Finish("A")
    move(Status.Fail("m", "c"), 0, 0) shouldBe Move.Stop(LoginFailed("FAIL", Some("c")))
    val u: Status.Ui = Status.Ui("m", Vector.empty)
    move(u, 0, 0) shouldBe Move.Ask(u)
    move(u, 4, 1) shouldBe Move.Ask(u)
    move(u, 5, 0) shouldBe Move.Stop(LoginFailed("UI", Some("no PASS after 5 answers")))
    val r: Status.Redirect = Status.Redirect("https://example.org/auth", Vector.empty)
    move(r, 4, 0) shouldBe Move.Ask(r)
    move(r, 5, 0) shouldBe Move.Stop(LoginFailed("REDIRECT", Some("no PASS after 5 answers")))
    move(Status.Restart("m"), 0, 0) shouldBe Move.StartOver
    move(Status.Restart("m"), 3, 0) shouldBe Move.StartOver
    move(Status.Restart("m"), 0, 1) shouldBe Move.Stop(LoginFailed("RESTART", Some("m")))
    (MaxRounds, MaxRestarts) shouldBe (5, 1)
  }

  "Answer.Submit" should "show the names of its fields, never their values" in {
    Answer
      .Submit(Map("OATHToken" -> "123456", "password" -> "not-a-real-password"))
      .toString shouldBe
      "Submit(OATHToken, password)"
  }

  "firstRequest" should "post the account on ClientLoginParams, the login token last" in {
    val r = firstRequest(
      Credentials.Account("ExampleAdmin", TestSession.Password),
      TestSession.LoginToken,
      "https://example.org/w/api.php"
    )
    (r.action, r.post, r.write, r.token) shouldBe ("clientlogin", true, false, None)
    r.params shouldBe Vector(
      "username" -> Single("ExampleAdmin"),
      "password" -> Single(TestSession.Password),
      "loginreturnurl" -> Single("https://example.org/w/api.php"),
      "loginmessageformat" -> Single("wikitext"),
      "logintoken" -> Single(TestSession.LoginToken)
    )
    r.files shouldBe empty
  }

  "continueRequest" should "post the answer's fields in key order, the login token last" in {
    val r = continueRequest(Map("b" -> "2", "OATHToken" -> "123456", "a" -> "1"), "t+\\")
    (r.action, r.post, r.write, r.token) shouldBe ("clientlogin", true, false, None)
    r.params shouldBe Vector(
      "logincontinue" -> Flag,
      "OATHToken" -> Single("123456"),
      "a" -> Single("1"),
      "b" -> Single("2"),
      "loginmessageformat" -> Single("wikitext"),
      "logintoken" -> Single("t+\\")
    )
    continueRequest(Map.empty, "t+\\").params.map((name, _) => name) shouldBe
      Vector("logincontinue", "loginmessageformat", "logintoken")
  }

  it should "refuse a field that would replace a parameter of the request itself" in {
    (ClientLoginParamsNames :+ "action").foreach { name =>
      val e = intercept[IllegalArgumentException](continueRequest(Map(name -> "x"), "t+\\"))
      e.getMessage should startWith(name + ":")
    }
    // The fields a wiki asks again, such as a new password and its repetition, are not refused.
    continueRequest(Map("username" -> "u", "password" -> "p", "retype" -> "p"), "t+\\").params
      .map((name, _) => name) should contain allOf ("username", "password", "retype")
  }

  private val ClientLoginParamsNames = Vector(
    "loginrequests",
    "loginmessageformat",
    "loginmergerequestfields",
    "loginpreservestate",
    "loginreturnurl",
    "logincontinue",
    "logintoken"
  )

  "the two requests" should "go out as session actions: posted, also in a dry run and with maxlag set" in {
    import PipelineTesting.Capturing
    val first = firstRequest(
      Credentials.Account("ExampleAdmin", TestSession.Password),
      "t+\\",
      "https://example.org/"
    )
    val next = continueRequest(Map("OATHToken" -> "123456"), "t+\\")
    val scripted = ScriptedBackend.sync(
      Step.api(
        "action" -> "clientlogin",
        "username" -> "ExampleAdmin",
        "password" -> TestSession.Password,
        "loginreturnurl" -> "https://example.org/",
        "loginmessageformat" -> "wikitext",
        "logintoken" -> "t+\\"
      )(Reply.json(ui)),
      Step.api(
        "action" -> "clientlogin",
        "logincontinue" -> "",
        "OATHToken" -> "123456",
        "loginmessageformat" -> "wikitext",
        "logintoken" -> "t+\\"
      )(Reply.json(pass))
    )
    val backend = new Capturing(scripted)
    val config = TestWiki.config.copy(dryRun = true, maxLag = Some(5))
    val pipeline = new Pipeline(config, backend, VirtualTime[Identity])
    decode(pipeline.run(first)) shouldBe Status.Ui("Enter the code.", Vector(secondFactor))
    decode(pipeline.run(next)) shouldBe Status.Pass("ExampleAdmin")
    scripted.sent.map(_.method) shouldBe Vector("POST", "POST")
    scripted.sent.foreach { s =>
      s.uri should not include "password"
      s.uri should not include "token"
      s.headers.get("promise-non-write-api-action") shouldBe None
    }
    val names = backend.requests.toVector.map(_.body).map {
      case sttp.client4.StringBody(body, _, _) =>
        body
          .split('&')
          .toVector
          .map(p => URLDecoder.decode(p.takeWhile(_ != '='), "UTF-8"))
      case other => fail(s"not a form body: $other")
    }
    // No `maxlag`: the pipeline sends none with a session action.
    val fixed = Vector("format", "formatversion", "errorformat")
    names shouldBe Vector(
      ("action" +: first.params.map((name, _) => name)) ++ fixed,
      ("action" +: next.params.map((name, _) => name)) ++ fixed
    )
    scripted.assertExhausted()
  }

  "Pipeline.SessionActions" should "be the three actions the session sends itself" in {
    Pipeline.SessionActions shouldBe Set("login", "clientlogin", "logout")
  }

  // The flow in the session: `wiki.session.clientLogin` and `login` with an account password.

  private val acct: Credentials.Account = Credentials.Account("ExampleAdmin", TestSession.Password)
  private val tokenStep = TestSession.login()(0)
  private val whoStep = TestSession.login()(2)
  private val ok = Reply.json("""{"batchcomplete":true}""")
  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")
  private val q = ApiRequest("query", "list" -> Single("allpages"))
  private val qUser = Step.user("action" -> "query", "list" -> "allpages")(ok)

  private def first(reply: Reply): Step =
    Step.api(
      "action" -> "clientlogin",
      "username" -> "ExampleAdmin",
      "password" -> TestSession.Password,
      "loginreturnurl" -> "https://example.org/w/api.php",
      "loginmessageformat" -> "wikitext",
      "logintoken" -> TestSession.LoginToken
    )(reply)

  private def cont(code: String)(reply: Reply): Step =
    Step.api(
      "action" -> "clientlogin",
      "logincontinue" -> "",
      "OATHToken" -> code,
      "loginmessageformat" -> "wikitext",
      "logintoken" -> TestSession.LoginToken
    )(reply)

  /** A wiki on `config` scripted with `steps`, and the challenges its responders were asked. */
  private final class Flow(config: WikiConfig, steps: Seq[Step]):
    val backend: ScriptedBackend[Identity] = ScriptedBackend.sync(steps*)
    val wiki: Wiki[Identity] = Wiki(config, backend)(using VirtualTime[Identity])
    val asked: ArrayBuffer[Challenge] = ArrayBuffer.empty

    /** Records each challenge and submits the next of `codes` as `OATHToken`. */
    def answer(codes: String*): Challenge => Answer =
      val next = codes.iterator
      challenge =>
        asked += challenge
        Answer.Submit(Map("OATHToken" -> next.next()))

    /** Records each challenge and aborts. */
    val aborting: Challenge => Answer = challenge =>
      asked += challenge
      Answer.Abort

  private def flow(steps: Step*): Flow = Flow(TestWiki.config, steps)

  private def fieldsOf(challenge: Challenge): Vector[String] = challenge match
    case Status.Ui(_, requests)       => requests.flatMap(_.fields.map(_.name))
    case Status.Redirect(_, requests) => requests.flatMap(_.fields.map(_.name))

  /** A wiki that has logged in with `acct` through a plain password `PASS`; `steps` follow. */
  private def accountLoggedIn(steps: Step*): Flow =
    val f = flow((Seq(tokenStep, first(Reply.json(pass)), whoStep) ++ steps)*)
    f.wiki.session.login(acct) shouldBe TestSession.user
    f

  "a plain password login" should "post the password once, without a write promise, and verify the identity" in {
    val f = flow(tokenStep, first(Reply.json(pass)), whoStep)
    f.wiki.session.login(acct) shouldBe TestSession.user
    f.backend.sent.map(_.method) shouldBe Vector("GET", "POST", "GET")
    f.backend.sent(1).uri should not include "password"
    f.backend.sent(1).headers.get("promise-non-write-api-action") shouldBe None
    f.backend.sent(1).headers("cookie") shouldBe TestSession.SessionCookie
    f.wiki.multiValueLimit shouldBe 500
    f.backend.assertExhausted()
  }

  it should "be sent in a dry run and with maxlag configured" in {
    val config = TestWiki.config.copy(dryRun = true, maxLag = Some(5))
    val f = Flow(config, Seq(tokenStep, first(Reply.json(pass)), whoStep))
    f.wiki.session.login(acct) shouldBe TestSession.user
    f.backend.assertExhausted()
  }

  it should "send a read after it with assert and assertuser" in {
    val f = accountLoggedIn(qUser)
    f.wiki.request(q).batchComplete shouldBe true
    f.backend.sent.last.params.get("assertuser") shouldBe Some("ExampleAdmin")
    f.backend.assertExhausted()
  }

  it should "also run on Future, with a responder whose answer is a Future" in {
    import scala.concurrent.{Await, ExecutionContext, Future}
    import scala.concurrent.duration.*
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(
      tokenStep,
      first(Reply.json(ui)),
      cont("123456")(Reply.json(pass)),
      whoStep
    )
    val wiki = Wiki(TestWiki.config, backend)
    val login = wiki.session.clientLogin(acct)(_ =>
      Future.successful(Answer.Submit(Map("OATHToken" -> "123456")))
    )
    Await.result(login, 10.seconds) shouldBe TestSession.user
    backend.assertExhausted()
  }

  "a wiki that answers UI twice" should "ask the responder each time and log in on PASS" in {
    val f = flow(
      tokenStep,
      first(Reply.json(ui)),
      cont("000000")(Reply.json(ui)),
      cont("111111")(Reply.json(pass)),
      whoStep
    )
    f.wiki.session.clientLogin(acct)(f.answer("000000", "111111")) shouldBe TestSession.user
    f.asked.toVector.map(fieldsOf) shouldBe Vector(Vector("OATHToken"), Vector("OATHToken"))
    f.asked.toVector shouldBe Vector.fill(2)(Status.Ui("Enter the code.", Vector(secondFactor)))
    f.backend.assertExhausted()
  }

  "a wiki that answers UI for ever" should "stop after 5 answers with LoginFailed" in {
    val f = flow(
      (Seq(tokenStep, first(Reply.json(ui))) ++ Seq.fill(5)(cont("000000")(Reply.json(ui))))*
    )
    val e = intercept[LoginFailed](
      f.wiki.session.clientLogin(acct)(f.answer(Seq.fill(5)("000000")*))
    )
    (e.result, e.reason) shouldBe ("UI", Some("no PASS after 5 answers"))
    f.asked should have size 5
    f.backend.sent should have size 7
    f.backend.assertExhausted()
  }

  it should "leave no anonymous session: later requests still assert, without the cookies" in {
    val f = flow(
      (Seq(tokenStep, first(Reply.json(ui))) ++ Seq.fill(5)(cont("000000")(Reply.json(ui))) :+
        qUser.withoutUser)*
    )
    intercept[LoginFailed](f.wiki.session.clientLogin(acct)(f.answer(Seq.fill(5)("000000")*)))
    f.wiki.request(q).batchComplete shouldBe true
    f.backend.sent.last.headers.get("cookie") shouldBe None
    f.wiki.multiValueLimit shouldBe 50
    f.backend.assertExhausted()
  }

  "login without a responder" should "abort at the first challenge" in {
    val f = flow(tokenStep, first(Reply.json(ui)))
    val e = intercept[LoginFailed](f.wiki.session.login(acct))
    (e.result, e.reason) shouldBe ("Aborted", Some("UI"))
    f.backend.sent should have size 2
    f.backend.assertExhausted()
  }

  "FAIL" should "become LoginFailed and leave the session asserting" in {
    val f = flow(tokenStep, first(Reply.json(failed)), qUser.withoutUser)
    val e = intercept[LoginFailed](f.wiki.session.login(acct))
    (e.result, e.reason) shouldBe ("FAIL", Some("wrongpassword"))
    f.wiki.request(q).batchComplete shouldBe true
    f.backend.assertExhausted()
  }

  "RESTART" should "start over once with a new token, then give up" in {
    val again =
      flow(tokenStep, first(Reply.json(restart)), tokenStep, first(Reply.json(pass)), whoStep)
    again.wiki.session.login(acct) shouldBe TestSession.user
    again.backend.assertExhausted()

    val twice =
      flow(tokenStep, first(Reply.json(restart)), tokenStep, first(Reply.json(restart)))
    val e = intercept[LoginFailed](twice.wiki.session.login(acct))
    (e.result, e.reason) shouldBe ("RESTART", Some("Start again."))
    twice.backend.assertExhausted()
  }

  "REDIRECT" should "be handed to the responder with its target" in {
    val f = flow(tokenStep, first(Reply.json(redirect)))
    val e = intercept[LoginFailed](f.wiki.session.clientLogin(acct)(f.aborting))
    f.asked.toVector shouldBe Vector(Status.Redirect("https://example.org/auth", Vector.empty))
    (e.result, e.reason) shouldBe ("Aborted", Some("REDIRECT"))
    f.backend.assertExhausted()
  }

  "a PASS that leaves an anonymous session" should "fail the identity check" in {
    val anon = whoStep.copy(reply = Reply.fixture("/session", "userinfo_anon"))
    val f = flow(tokenStep, first(Reply.json(pass)), anon)
    intercept[LoginFailed](f.wiki.session.login(acct)).result shouldBe "NoSession"
    f.backend.assertExhausted()
  }

  "a PASS for another account" should "fail the identity check" in {
    val other = """{"clientlogin":{"status":"PASS","username":"ExampleUser"}}"""
    val f = flow(tokenStep, first(Reply.json(other)), whoStep)
    val e = intercept[LoginFailed](f.wiki.session.login(acct))
    (e.result, e.reason) shouldBe ("NoSession", Some("the wiki reports ExampleAdmin"))
    f.backend.assertExhausted()
  }

  "a responder that fails" should "fail the login with its failure and forget the session" in {
    val f = flow(tokenStep, first(Reply.json(ui)), qUser.withoutUser)
    val boom = IllegalStateException("no code at hand")
    intercept[IllegalStateException](f.wiki.session.clientLogin(acct)(_ => throw boom)) shouldBe
      theSameInstanceAs(boom)
    f.wiki.request(q).batchComplete shouldBe true
    f.backend.sent.last.headers.get("cookie") shouldBe None
    f.backend.assertExhausted()
  }

  "an answer with a field named after a parameter of clientlogin" should "fail inside the effect and send nothing more" in {
    val f = flow(tokenStep, first(Reply.json(ui)))
    val e = intercept[IllegalArgumentException](
      f.wiki.session.clientLogin(acct)(_ => Answer.Submit(Map("logintoken" -> "x")))
    )
    e.getMessage should startWith("logintoken:")
    f.backend.sent should have size 2
    f.backend.assertExhausted()
  }

  "a lost session" should "not be repaired for an account login" in {
    val f =
      accountLoggedIn(Step.user("action" -> "query", "list" -> "allpages")(err("assertuserfailed")))
    intercept[ApiError](f.wiki.request(q)).code shouldBe "assertuserfailed"
    f.backend.assertExhausted()
  }

  "the session state" should "keep no account password after login or clientLogin" in {
    val plain = accountLoggedIn()
    plain.wiki.core.storedCredentials shouldBe Some(Credentials.Account("ExampleAdmin", ""))
    val f = flow(
      tokenStep,
      first(Reply.json(ui)),
      cont("000000")(Reply.json(pass)),
      whoStep
    )
    f.wiki.session.clientLogin(acct)(f.answer("000000")) shouldBe TestSession.user
    f.wiki.core.storedCredentials shouldBe Some(Credentials.Account("ExampleAdmin", ""))
  }

  "logout" should "post the csrf token after an account login" in {
    val f = accountLoggedIn(
      TestSession.csrf(),
      Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))
    )
    f.wiki.session.logout
    f.backend.sent.last.method shouldBe "POST"
    f.backend.assertExhausted()
  }

  "sameAccount" should "match two account logins by user name only" in {
    import Credentials.{Account, BotPassword, OAuth2}
    def same(a: Credentials, b: Credentials) = SessionCore.sameAccount(Some(a), Some(b))
    same(Account("ExampleAdmin", "a"), Account("ExampleAdmin", "b")) shouldBe true
    same(Account("ExampleAdmin", "a"), Account("ExampleUser", "a")) shouldBe false
    same(Account("ExampleAdmin", "a"), BotPassword("ExampleAdmin", "a")) shouldBe false
    same(BotPassword("ExampleAdmin", "a"), Account("ExampleAdmin", "a")) shouldBe false
    same(Account("ExampleAdmin", "a"), OAuth2("a")) shouldBe false
    SessionCore.sameAccount(Some(Account("ExampleAdmin", "a")), None) shouldBe false
  }

  "a read sent through the same Wiki while the responder waits" should "fail its assertion once, wait in its repair, and go out once more as the account after PASS" in {
    import scala.concurrent.{Await, ExecutionContext, Future, Promise}
    import scala.concurrent.duration.*
    given ExecutionContext = ExecutionContext.global
    def await[A](f: Future[A]): A = Await.result(f, 5.seconds)
    // Halfway through the login the session carries `assert` but no user yet, and the wiki's
    // session is not logged in, so it refuses the assertion.
    val halfway =
      Step.user("action" -> "query", "list" -> "allpages")(err("assertuserfailed")).withoutUser
    val scripted = ScriptedBackend.future(
      tokenStep,
      first(Reply.json(ui)),
      halfway,
      cont("123456")(Reply.json(pass)),
      whoStep,
      qUser
    )
    val counting = PipelineTesting.CountingLimiters(VirtualTime[Future])
    val gates = PipelineTesting.HeldGrants(counting)
    val wiki = Wiki(TestWiki.config, scripted)(using gates)
    val reading = Promise[Future[ApiResponse]]()
    val answer = Promise[Answer]()
    val login = wiki.session.clientLogin(acct) { _ =>
      reading.success(wiki.request(q))
      answer.future
    }
    val read = await(reading.future)
    // The login took the first permit, of the login limiter, which it holds while the responder
    // waits; the read, refused, waits for that limiter in its repair.
    val loginLimiter = gates.granted.head
    counting.awaitWaitingAt(loginLimiter, 1)
    scripted.sent should have size 3
    read.isCompleted shouldBe false
    answer.success(Answer.Submit(Map("OATHToken" -> "123456")))
    await(login) shouldBe TestSession.user
    await(read).batchComplete shouldBe true
    val reads = scripted.sent.filter(_.params.get("list").contains("allpages"))
    reads.map(r => (r.params.get("assert"), r.params.get("assertuser"))) shouldBe Vector(
      (Some("user"), None),
      (Some("user"), Some("ExampleAdmin"))
    )
    scripted.assertExhausted()
  }
