package ua.org.wikimedia.mediawiki4s.session

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{DecodeError, LoginFailed}
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, Pipeline, PipelineTesting}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Single}
import ua.org.wikimedia.mediawiki4s.testkit.*

/** The `clientlogin` model: the decoder of an answer, the next step of the login machine and the
  * two requests. The answers are written by hand from `ApiAuthManagerHelper` of MediaWiki 1.43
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
      "ExampleAdmin",
      TestSession.Password,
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
    continueRequest(Map.empty, "t+\\").params.map(_._1) shouldBe
      Vector("logincontinue", "loginmessageformat", "logintoken")
  }

  it should "refuse a field that would replace a parameter of the request itself" in {
    (ClientLoginParamsNames :+ "action").foreach { name =>
      val e = intercept[IllegalArgumentException](continueRequest(Map(name -> "x"), "t+\\"))
      e.getMessage should startWith(name + ":")
    }
    // The fields a wiki asks again, such as a new password and its repetition, are not refused.
    continueRequest(Map("username" -> "u", "password" -> "p", "retype" -> "p"), "t+\\").params
      .map(_._1) should contain allOf ("username", "password", "retype")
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
    val first = firstRequest("ExampleAdmin", TestSession.Password, "t+\\", "https://example.org/")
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
          .map(p => java.net.URLDecoder.decode(p.takeWhile(_ != '='), "UTF-8"))
      case other => fail(s"not a form body: $other")
    }
    // No `maxlag`: the pipeline sends none with a session action.
    val fixed = Vector("format", "formatversion", "errorformat")
    names shouldBe Vector(
      ("action" +: first.params.map(_._1)) ++ fixed,
      ("action" +: next.params.map(_._1)) ++ fixed
    )
    scripted.assertExhausted()
  }

  "Pipeline.SessionActions" should "be the three actions the session sends itself" in {
    Pipeline.SessionActions shouldBe Set("login", "clientlogin", "logout")
  }
