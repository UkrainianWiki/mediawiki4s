package ua.org.wikimedia.mediawiki4s.session

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.{
  ApiCall,
  ApiRequest,
  ApiRuntime,
  Cell,
  Limiter,
  PagedCall,
  PipelineTesting
}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class SessionSpec extends AnyFlatSpec with Matchers:

  private val ok = Reply.json("""{"batchcomplete":true}""")
  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")

  private val q = ApiRequest("query", "list" -> Single("allpages"))
  private val qUser = Step.user("action" -> "query", "list" -> "allpages")(ok)
  private val qAnon = Step.api("action" -> "query", "list" -> "allpages")(ok)

  private def userInfoStep(reply: Reply): Step =
    Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
      reply
    )

  private final class Fixture(config: WikiConfig, steps: Seq[Step]):
    val backend: ScriptedBackend[Identity] = ScriptedBackend.sync(steps*)
    val wiki: Wiki[Identity] = Wiki(config, backend)(using VirtualTime[Identity])

  private def wiki(steps: Step*): Fixture = Fixture(TestWiki.config, steps)

  /** The three login steps with the second answering `reply`. */
  private def loginAnswering(reply: String): Seq[Step] =
    val steps = TestSession.login()
    Seq(steps(0), steps(1).copy(reply = Reply.json(reply)), steps(2))

  private val badPassword =
    """{"login":{"result":"Failed","reason":{"code":"wrongpassword","text":"Incorrect username or password entered."}}}"""

  private val oauth = Credentials.OAuth2("example-access-token")

  private def encoded(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8)

  "login" should "fetch a login token, post the bot password with the session cookie and verify the identity" in {
    val w = wiki(TestSession.login()*)
    w.wiki.session.login(TestSession.credentials) shouldBe TestSession.user
    w.backend.sent.map(_.method) shouldBe Vector("GET", "POST", "GET")
    w.backend.sent(1).headers("cookie") shouldBe TestSession.SessionCookie
    w.backend.sent(1).uri should not include "lgpassword"
    w.backend.sent(1).headers.get("promise-non-write-api-action") shouldBe None
    w.backend.assertExhausted()
  }

  it should "send no maxlag on any of its three requests" in {
    val w = Fixture(TestWiki.config.copy(maxLag = Some(5)), TestSession.login())
    w.wiki.session.login(TestSession.credentials) shouldBe TestSession.user
    w.backend.assertExhausted()
  }

  it should "fail with LoginFailed on a result other than Success, in both shapes of reason" in {
    def failed(reply: String): (String, Option[String]) =
      val w = wiki(loginAnswering(reply).take(2)*)
      val e = intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
      w.backend.sent should have size 2
      w.backend.assertExhausted()
      (e.result, e.reason)

    failed(badPassword) shouldBe ("Failed", Some("Incorrect username or password entered."))
    failed("""{"login":{"result":"Aborted","reason":"Not allowed"}}""") shouldBe
      ("Aborted", Some("Not allowed"))
    failed("""{"login":{"result":"NeedToken","token":"x"}}""") shouldBe ("NeedToken", None)
  }

  it should "fail when the wiki still reports an anonymous user" in {
    val steps = TestSession.login()
    val w = wiki(steps(0), steps(1), userInfoStep(Reply.fixture("/session", "userinfo_anon")))
    intercept[LoginFailed](
      w.wiki.session.login(TestSession.credentials)
    ).result shouldBe "NoSession"
    w.backend.assertExhausted()
  }

  it should "say an anonymous user, never the address the wiki reports for it" in {
    val steps = TestSession.login()
    val w = wiki(steps(0), steps(1), userInfoStep(Reply.fixture("/session", "userinfo_anon")))
    val e = intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
    e.reason shouldBe Some("the wiki reports an anonymous user")
    for text <- Seq(e.getMessage, e.toString) do text should not include "192.0.2.1"
    w.backend.assertExhausted()
  }

  it should "forget the cookies, the bearer and the tokens again when the identity check fails after a successful login" in {
    val steps = TestSession.login()
    val w = wiki(
      steps(0),
      steps(1),
      userInfoStep(Reply.status(403, "forbidden")),
      qUser.withoutUser
    )
    intercept[HttpError](w.wiki.session.login(TestSession.credentials)).status shouldBe 403
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent(1).headers.get("cookie") shouldBe Some(TestSession.SessionCookie)
    w.backend.sent.last.headers.get("cookie") shouldBe None
    w.backend.assertExhausted()
  }

  it should "fail when the wiki reports another user than the one logged in" in {
    val steps = TestSession.login()
    val other =
      TestSession.userInfoJson(
        TestSession.user.copy(id = Some(UserId(2)), user = UserTarget.Name(UserName("ExampleUser")))
      )
    val w = wiki(steps(0), steps(1), userInfoStep(Reply.json(other)))
    val e = intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
    (e.result, e.reason) shouldBe ("NoSession", Some("the wiki reports ExampleUser"))
    w.wiki.multiValueLimit shouldBe 50
    w.backend.assertExhausted()
  }

  it should "keep asserting after a failed login" in {
    val w = wiki((loginAnswering(badPassword).take(2) :+ qUser.withoutUser)*)
    intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.assertExhausted()
  }

  it should "keep asserting and forget the stored user when a second login fails" in {
    val fx = TestSession.loggedIn(
      (loginAnswering(badPassword).take(2) :+
        Step
          .user(
            "action" -> "query",
            "meta" -> "userinfo",
            "uiprop" -> "groups|rights|ratelimits"
          )(Reply.json(TestSession.userInfoJson()))
          .withoutUser)*
    )
    intercept[LoginFailed](fx.wiki.session.login(TestSession.credentials))
    fx.wiki.multiValueLimit shouldBe 50
    fx.wiki.session.userInfo shouldBe TestSession.user
    fx.sent should have size 3
    fx.backend.assertExhausted()
  }

  it should "run the whole flow again when someone is logged in, replacing the user" in {
    val other = TestSession.user.copy(rights = Set("read", "edit"))
    val fx = TestSession.loggedIn(TestSession.login(other)*)
    fx.wiki.multiValueLimit shouldBe 500
    fx.wiki.session.login(TestSession.credentials) shouldBe other
    fx.wiki.multiValueLimit shouldBe 50
    fx.sent.map(_.params("action")) shouldBe Vector("query", "login", "query")
    fx.sent.foreach(_.params.get("assert") shouldBe None)
    fx.backend.assertExhausted()
  }

  /** Another account's bot password, and the two requests of its login. */
  private val other: Credentials.BotPassword =
    Credentials.BotPassword("ExampleUser@ExampleBot", "another-fake-password")
  private val otherToken =
    Step.api("action" -> "query", "meta" -> "tokens", "type" -> "login")(
      Reply.json("""{"batchcomplete":true,"query":{"tokens":{"logintoken":"login-2+\\"}}}""")
    )
  private def otherLogin(reply: Reply): Step =
    Step.api(
      "action" -> "login",
      "lgname" -> other.user,
      "lgpassword" -> other.password,
      "lgtoken" -> "login-2+\\"
    )(reply)

  it should "send none of the earlier account's cookies once a switch to another account fails" in {
    val fx =
      TestSession.loggedIn(otherToken, otherLogin(Reply.json(badPassword)), qUser.withoutUser)
    intercept[LoginFailed](fx.wiki.session.login(other))
    fx.wiki.request(q).batchComplete shouldBe true
    fx.sent.map(_.headers.get("cookie")) shouldBe Vector(None, None, None)
    fx.backend.assertExhausted()
  }

  it should "send the identity request of an OAuth 2 login with the bearer and no earlier cookie" in {
    val fx = TestSession.loggedIn(userInfoStep(Reply.json(TestSession.userInfoJson())))
    fx.wiki.session.login(oauth) shouldBe TestSession.user
    fx.sent.head.headers("authorization") shouldBe "Bearer example-access-token"
    fx.sent.head.headers.get("cookie") shouldBe None
    fx.backend.assertExhausted()
  }

  it should "send the cookies a new login sets on its own requests and after it" in {
    val steps = TestSession.login()
    val fresh = steps(0).copy(reply =
      Reply.jsonWithCookies(
        """{"batchcomplete":true,"query":{"tokens":{"logintoken":"login-1+\\"}}}""",
        "examplewiki_session=s2; path=/; HttpOnly"
      )
    )
    val fx = TestSession.loggedIn(fresh, steps(1), steps(2), qUser)
    fx.wiki.session.login(TestSession.credentials) shouldBe TestSession.user
    fx.wiki.request(q).batchComplete shouldBe true
    fx.sent.map(_.headers.get("cookie")) shouldBe
      Vector(None) ++ Vector.fill(3)(Some("examplewiki_session=s2"))
    fx.backend.assertExhausted()
  }

  it should "change the generation when a login starts, also when it fails" in {
    val w = wiki(loginAnswering(badPassword).take(2)*)
    val before = w.wiki.core.generation
    intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
    w.wiki.core.generation should not be before
    w.backend.assertExhausted()
  }

  /** A runtime whose cells record, in one log shared by all of them, which cell each `modify`
    * changed: `bearer`, `cookies`, `wallet` or `state`. Everything else is `underlying`'s.
    */
  private final class SpyCells[F[_]](underlying: ApiRuntime[F]) extends ApiRuntime[F]:
    private val log = new ConcurrentLinkedQueue[String]()
    private val cookiesMade = AtomicBoolean(false)

    def modified: Vector[String] =
      import scala.jdk.CollectionConverters.*
      log.asScala.toVector

    def sleep(duration: FiniteDuration): F[Unit] = underlying.sleep(duration)
    def monotonic: F[FiniteDuration] = underlying.monotonic
    def unsafeLimiter(permits: Int): Limiter[F] = underlying.unsafeLimiter(permits)
    def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B] = underlying.loop(initial)(step)

    def unsafeCell[A](initial: A): Cell[F, A] =
      // The pipeline makes the bearer cell right after the cookie jar's.
      val label = initial match
        case _: CookieJar                                    => cookiesMade.set(true); "cookies"
        case _: SessionCore.State                            => "state"
        case w if w.toString.startsWith("TokenWallet.State") => "wallet"
        case None if cookiesMade.get                         => "bearer"
        case _                                               => "other"
      val cell = underlying.unsafeCell(initial)
      new Cell[F, A]:
        def get: F[A] = cell.get
        def modify[B](f: A => (A, B)): F[B] = cell.modify { a =>
          val result = f(a)
          log.add(label)
          result
        }

  /** The order in which a second login changes the cells, up to its state install. */
  private def firstChanges[F[_]](spy: SpyCells[F], before: Int): Vector[String] =
    spy.modified.drop(before).takeWhile(_ != "state") :+ "state"

  "a login" should "forget the bearer, the cookies and the tokens before it installs the new state, on Identity" in {
    val spy = SpyCells(VirtualTime[Identity])
    val backend = ScriptedBackend.sync((TestSession.login() ++ TestSession.login())*)
    val wiki = Wiki(TestWiki.config, backend)(using spy)
    wiki.session.login(TestSession.credentials)
    val before = spy.modified.size
    wiki.session.login(TestSession.credentials)
    firstChanges(spy, before).filter(_ != "other") shouldBe
      Vector("bearer", "cookies", "wallet", "state")
    backend.assertExhausted()
  }

  it should "do so on Future" in {
    given ExecutionContext = ExecutionContext.global
    val spy = SpyCells(VirtualTime[Future])
    val backend = ScriptedBackend.future((TestSession.login() ++ TestSession.login())*)
    val wiki = Wiki(TestWiki.config, backend)(using spy)
    Await.result(wiki.session.login(TestSession.credentials), 5.seconds)
    val before = spy.modified.size
    Await.result(wiki.session.login(TestSession.credentials), 5.seconds)
    firstChanges(spy, before).filter(_ != "other") shouldBe
      Vector("bearer", "cookies", "wallet", "state")
    backend.assertExhausted()
  }

  it should "keep asserting and drop the bearer when the login token request fails" in {
    val w = wiki(
      userInfoStep(Reply.json(TestSession.userInfoJson())),
      TestSession.login().head.copy(reply = err("readonly-like")),
      qUser.withoutUser
    )
    w.wiki.session.login(oauth)
    intercept[ApiError](w.wiki.session.login(TestSession.credentials)).code shouldBe "readonly-like"
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent.last.headers.get("authorization") shouldBe None
    w.backend.assertExhausted()
  }

  it should "keep asserting and drop the bearer when the login request fails with an HTTP error" in {
    val steps = TestSession.login()
    val w = wiki(
      userInfoStep(Reply.json(TestSession.userInfoJson())),
      steps(0),
      steps(1).copy(reply = Reply.status(403, "forbidden")),
      qUser.withoutUser
    )
    w.wiki.session.login(oauth)
    intercept[HttpError](w.wiki.session.login(TestSession.credentials)).status shouldBe 403
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent.last.headers.get("authorization") shouldBe None
    w.backend.assertExhausted()
  }

  it should "forget the cached tokens when a login fails" in {
    val fx = TestSession.loggedIn(
      (TestSession.csrf() +: loginAnswering(badPassword).take(2) :+
        TestSession.csrf("csrf-2+\\").withoutUser)*
    )
    fx.wiki.session.token("csrf") shouldBe TestSession.CsrfToken
    intercept[LoginFailed](fx.wiki.session.login(TestSession.credentials))
    fx.wiki.session.token("csrf") shouldBe "csrf-2+\\"
    fx.backend.assertExhausted()
  }

  it should "send every secret in a POST body, never in the URL" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))
    )
    fx.wiki.session.logout
    val all = fx.backend.sent
    val secrets = Seq(TestSession.Password, TestSession.LoginToken, TestSession.CsrfToken)
    for request <- all; secret <- secrets do
      request.uri should not include secret
      request.uri should not include encoded(secret)
    val login = all(1)
    (login.method, login.params("lgpassword"), login.params("lgtoken")) shouldBe
      ("POST", TestSession.Password, TestSession.LoginToken)
    val logout = all.last
    (logout.method, logout.params("action"), logout.params("token")) shouldBe
      ("POST", "logout", TestSession.CsrfToken)
    logout.headers.get("promise-non-write-api-action") shouldBe None
    fx.backend.assertExhausted()
  }

  it should "keep the password out of the state's text and of LoginFailed" in {
    val state = SessionCore.State(Some(TestSession.credentials), Some(TestSession.user), 1)
    state.toString should not include TestSession.Password
    val w = wiki(loginAnswering(badPassword).take(2)*)
    val e = intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
    for text <- Seq(e.getMessage, e.toString) do
      text should not include TestSession.Password
      text should not include TestSession.LoginToken
    w.backend.assertExhausted()
  }

  "the session requests" should "be built as POSTs where they carry a secret" in {
    SessionCore.loginRequest("u", "p", "t").post shouldBe true
    SessionCore.logoutRequest("t").post shouldBe true
    SessionCore.loginTokenRequest shouldBe SessionCore.tokenRequest("login")
    SessionCore.loginRequest("u", "p", "t").write shouldBe false
    SessionCore.logoutRequest("t").write shouldBe false
  }

  "a logged-in wiki" should "add assert=user to its requests" in {
    val fx = TestSession.loggedIn(qUser)
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "add assertuser with the stored user's name next to assert" in {
    val fx = TestSession.loggedIn(
      Step.api(
        "action" -> "query",
        "list" -> "allpages",
        "assert" -> "user",
        "assertuser" -> "ExampleAdmin"
      )(ok)
    )
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "leave a caller's own assertuser alone, adding no assert" in {
    val fx = TestSession.loggedIn(
      Step.api("action" -> "query", "list" -> "allpages", "assertuser" -> "ExampleUser")(ok)
    )
    fx.wiki.request(q.param("assertuser", Single("ExampleUser"))).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "send only assert after a failed login, which stores no user" in {
    val w = wiki(
      (loginAnswering(badPassword).take(2) :+
        Step.api("action" -> "query", "list" -> "allpages", "assert" -> "user")(ok))*
    )
    intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent.last.params.get("assertuser") shouldBe None
    w.backend.assertExhausted()
  }

  it should "send assert=bot when configured" in {
    val fx = TestSession.loggedIn(TestWiki.config.copy(assertAs = AssertAs.Bot))(
      Step.user("action" -> "query", "list" -> "allpages", "assert" -> "bot")(ok)
    )
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "leave a caller's own assert alone" in {
    val fx = TestSession.loggedIn(Step.api("action" -> "query", "assert" -> "anon")(ok))
    fx.wiki.request(ApiRequest("query", "assert" -> Single("anon"))).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "add assert to call and to both pagers" in {
    val fx = TestSession.loggedIn(qUser, qUser, qUser)
    fx.wiki.call(ApiCall(q)(_.batchComplete)) shouldBe true
    fx.wiki.pager(q).all should have size 1
    fx.wiki.pager(PagedCall(q)(_ => Vector(1))).all shouldBe Vector(1)
    fx.backend.assertExhausted()
  }

  "an anonymous wiki" should "add no assert" in {
    val w = wiki(qAnon)
    w.wiki.request(q).batchComplete shouldBe true
    w.wiki.multiValueLimit shouldBe 50
    w.backend.assertExhausted()
  }

  it should "refuse a raw write inside F, before a token fetch, but not a dry-run write or a session action" in {
    val purge = ApiRequest("purge", Vector("titles" -> Single("A")), write = true, token = None)
    val edit = purge.copy(action = "edit", token = Some("csrf"))
    val w = wiki(Step.api("action" -> "logout", "token" -> "+\\")(Reply.json("{}")))
    for request <- Seq(purge, edit) do
      intercept[IllegalStateException](w.wiki.request(request)).getMessage shouldBe
        "a write needs a login: no credentials are set (WikiConfig.anonymousWrites allows anonymous writes)"
    // A session action is not a write, whatever its flag says.
    w.wiki
      .request(
        ApiRequest("logout", Vector("token" -> Single("+\\")), write = true)
      )
      .batchComplete shouldBe false
    w.backend.assertExhausted()
    val dryRun = Fixture(TestWiki.config.copy(dryRun = true), Nil)
    api.Pipeline.isDryRun(dryRun.wiki.request(edit)) shouldBe true
    dryRun.backend.assertExhausted()
  }

  it should "send nothing when constructed" in {
    val w = wiki()
    w.backend.sent shouldBe empty
    w.backend.assertExhausted()
  }

  "login with OAuth 2" should "send the bearer header on every request, return cookies and verify the identity" in {
    val w = wiki(
      userInfoStep(Reply.jsonWithCookies(TestSession.userInfoJson(), "example-uniq=u1")),
      qUser
    )
    w.wiki.session.login(oauth) shouldBe TestSession.user
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent.map(_.headers("authorization")) shouldBe
      Vector.fill(2)("Bearer example-access-token")
    w.backend.sent(1).headers("cookie") shouldBe "example-uniq=u1"
    w.backend.assertExhausted()
  }

  it should "fail with LoginFailed when the token gives an anonymous user, and drop the bearer" in {
    val w = wiki(userInfoStep(Reply.fixture("/session", "userinfo_anon")), qUser.withoutUser)
    intercept[LoginFailed](w.wiki.session.login(oauth)).result shouldBe "NoSession"
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent(1).headers.get("authorization") shouldBe None
    w.backend.assertExhausted()
  }

  it should "keep the access token out of every URL and of LoginFailed" in {
    val w = wiki(userInfoStep(Reply.fixture("/session", "userinfo_anon")))
    val e = intercept[LoginFailed](w.wiki.session.login(oauth))
    for text <- Seq(e.getMessage, e.toString) do text should not include "example-access-token"
    w.backend.sent.foreach(_.uri should not include "example-access-token")
    w.backend.assertExhausted()
  }

  "userInfo" should "return the stored identity without a request when logged in" in {
    val fx = TestSession.loggedIn()
    fx.wiki.session.userInfo shouldBe TestSession.user
    fx.sent shouldBe empty
    fx.backend.assertExhausted()
  }

  it should "ask the wiki when anonymous" in {
    val w = wiki(userInfoStep(Reply.fixture("/session", "userinfo_anon")))
    w.wiki.session.userInfo.user.account shouldBe None
    w.backend.assertExhausted()
  }

  "multiValueLimit" should "be 500 with apihighlimits and 50 without" in {
    val fx = TestSession.loggedIn()
    fx.wiki.multiValueLimit shouldBe 500
    fx.backend.assertExhausted()
    val w = wiki(TestSession.login(TestSession.user.copy(rights = Set("read", "edit")))*)
    w.wiki.session.login(TestSession.credentials)
    w.wiki.multiValueLimit shouldBe 50
    w.backend.assertExhausted()
  }

  "token" should "fetch once and return the cached token" in {
    val fx = TestSession.loggedIn(TestSession.csrf())
    fx.wiki.session.token("csrf") shouldBe TestSession.CsrfToken
    fx.wiki.session.token("csrf") shouldBe TestSession.CsrfToken
    fx.sent should have size 1
    fx.sent.head.method shouldBe "GET"
    fx.backend.assertExhausted()
  }

  it should "fail with DecodeError when the wiki returns no token of that type" in {
    val fx = TestSession.loggedIn(
      Step.user("action" -> "query", "meta" -> "tokens", "type" -> "nosuch")(ok)
    )
    a[DecodeError] should be thrownBy fx.wiki.session.token("nosuch")
    fx.backend.assertExhausted()
  }

  "logout" should "post the csrf token without assert, then forget the user, the token and the cookies" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}")),
      qAnon
    )
    fx.wiki.session.logout
    fx.wiki.request(q).batchComplete shouldBe true
    fx.sent(1).method shouldBe "POST"
    fx.sent(2).headers.get("cookie") shouldBe None
    fx.wiki.multiValueLimit shouldBe 50
    fx.backend.assertExhausted()
  }

  it should "send nothing with OAuth 2 and when not logged in, and drop the bearer header" in {
    val w = wiki(userInfoStep(Reply.json(TestSession.userInfoJson())), qAnon)
    w.wiki.session.login(oauth)
    w.wiki.session.logout
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent(1).headers.get("authorization") shouldBe None
    w.backend.assertExhausted()

    val fresh = wiki()
    fresh.wiki.session.logout
    fresh.backend.sent shouldBe empty
    fresh.backend.assertExhausted()
  }

  it should "send nothing after a failed login, which stored no user, and still forget the session" in {
    val w = wiki((loginAnswering(badPassword).take(2) :+ qAnon)*)
    intercept[LoginFailed](w.wiki.session.login(TestSession.credentials))
    w.wiki.session.logout
    w.wiki.request(q).batchComplete shouldBe true
    w.backend.sent should have size 3
    w.backend.assertExhausted()
  }

  it should "forget the session even when the logout request fails" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(err("permissiondenied")),
      qAnon
    )
    an[ApiError] should be thrownBy fx.wiki.session.logout
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "forget the session when the csrf token cannot be fetched" in {
    val fx = TestSession.loggedIn(
      Step.user("action" -> "query", "meta" -> "tokens", "type" -> "csrf")(
        err("assertuserfailed")
      ),
      qAnon
    )
    intercept[ApiError](fx.wiki.session.logout).code shouldBe "assertuserfailed"
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "not take back the earlier account's cookie from an answer that lands after a failed switch" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(
        Step.user("action" -> "query", "list" -> "allpages")(
          Reply.jsonWithCookies("""{"batchcomplete":true}""", "examplewiki_session=s1; path=/")
        ),
        otherToken,
        otherLogin(Reply.json(badPassword)),
        qUser.withoutUser
      ))*
    )
    val held = PipelineTesting.Held(scripted)
    val gate = held.hold(4)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    def await[A](f: Future[A]): A = Await.result(f, 5.seconds)
    await(wiki.session.login(TestSession.credentials))
    val inFlight = wiki.request(q)
    while held.nextSend() != 4 do ()
    intercept[LoginFailed](await(wiki.session.login(other)))
    gate.success(())
    await(inFlight)
    await(wiki.request(q)).batchComplete shouldBe true
    scripted.sent.last.params.get("assert") shouldBe Some("user")
    scripted.sent.last.headers.get("cookie") shouldBe None
    scripted.assertExhausted()
  }

  it should "use a fresh token when a login happened while its csrf fetch was answered" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ (TestSession.csrf() +: TestSession.login()) ++ Seq(
        TestSession.csrf("csrf-2+\\"),
        Step.api("action" -> "logout", "token" -> "csrf-2+\\")(Reply.json("{}"))
      ))*
    )
    val held = PipelineTesting.Held(scripted)
    val gate = held.hold(4)
    val config = TestWiki.config.copy(maxConcurrent = 2)
    val wiki = Wiki(config, held)(using VirtualTime[Future])
    def await[A](f: Future[A]): A = Await.result(f, 5.seconds)
    await(wiki.session.login(TestSession.credentials))
    val loggingOut = wiki.session.logout
    while held.nextSend() != 4 do ()
    await(wiki.session.login(TestSession.credentials))
    gate.success(())
    await(loggingOut)
    scripted.sent.last.params("token") shouldBe "csrf-2+\\"
    scripted.assertExhausted()
  }

  it should "fetch a fresh csrf token after a new login" in {
    val fx = TestSession.loggedIn(
      (TestSession.csrf() +:
        Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}")) +:
        (TestSession.login() :+ TestSession.csrf("csrf-2+\\")))*
    )
    fx.wiki.session.token("csrf") shouldBe TestSession.CsrfToken
    fx.wiki.session.logout
    fx.wiki.session.login(TestSession.credentials)
    fx.wiki.session.token("csrf") shouldBe "csrf-2+\\"
    fx.backend.assertExhausted()
  }
