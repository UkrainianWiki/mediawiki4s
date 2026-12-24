package ua.org.wikimedia.mediawiki4s.session

import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.logging.{Handler, LogRecord, Logger}

import scala.annotation.tailrec
import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, ExecutionContext, Future, Promise}
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response, StringBody, SttpClientException}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.EditTesting.edits
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, Pacing, Pipeline, PipelineTesting}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Token resolution and the two repairs of `SessionCore.execute`: a new token after `badtoken`, a
  * new login after a failed assertion, each at most once per request. Every case counts what was
  * sent and ends with `assertExhausted()`; the concurrent ones run on `Future` with held answers,
  * never on timing.
  */
class SessionRepairSpec extends AnyFlatSpec with Matchers:

  private val ok = Reply.json("""{"batchcomplete":true}""")
  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")
  private val badtoken = Reply.fixture("/errors", "badtoken")
  private val lost = Reply.fixture("/errors", "assertuserfailed")

  private val e = ApiRequest(
    "edit",
    Vector("title" -> Single("A"), "appendtext" -> Single("x")),
    write = true,
    token = Some("csrf")
  )
  private def eStep(reply: Reply, token: String = TestSession.CsrfToken): Step =
    Step.write("action" -> "edit", "title" -> "A", "appendtext" -> "x", "token" -> token)(reply)

  private val q = ApiRequest("query", "list" -> Single("allpages"))
  private def qStep(reply: Reply): Step =
    Step.user("action" -> "query", "list" -> "allpages")(reply)

  private def csrfLost: Step =
    Step.user("action" -> "query", "meta" -> "tokens", "type" -> "csrf")(lost)

  private def logins(sent: Seq[SentRequest]): Int =
    sent.count(_.params.get("action").contains("login"))
  private def csrfFetches(sent: Seq[SentRequest]): Int =
    sent.count(_.params.get("type").contains("csrf"))

  private val failedLogin = TestSession
    .login()(1)
    .copy(
      reply = Reply.json("""{"login":{"result":"Failed","reason":"x"}}""")
    )

  private val userInfoStep =
    Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
      Reply.json(TestSession.userInfoJson())
    )

  "a request with a token type" should "fetch the token once, send it in the POST body and reuse it" in {
    val fx = TestSession.loggedIn(TestSession.csrf(), eStep(ok), eStep(ok))
    fx.wiki.request(e).batchComplete shouldBe true
    fx.wiki.request(e).batchComplete shouldBe true
    fx.sent.map(_.method) shouldBe Vector("GET", "POST", "POST")
    fx.sent(1).uri should not include "token"
    fx.time.slept shouldBe Vector(10.seconds)
    fx.backend.assertExhausted()
  }

  it should "send no maxlag with the token query" in {
    val fx = TestSession.loggedIn(TestWiki.config.copy(maxLag = Some(5)))(
      TestSession.csrf(),
      Step.write("action" -> "edit", "title" -> "A", "appendtext" -> "x", "maxlag" -> "5")(ok)
    )
    fx.wiki.request(e).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "send a token parameter of its own as it is, fetching none" in {
    val own = e.param("token", Single("own+\\"))
    val fx = TestSession.loggedIn(eStep(ok, "own+\\"))
    fx.wiki.request(own).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  "badtoken" should "refresh the token and send the request again, once" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf("stale+\\"),
      eStep(badtoken, "stale+\\"),
      TestSession.csrf("csrf-2+\\"),
      eStep(ok, "csrf-2+\\")
    )
    fx.wiki.request(e).batchComplete shouldBe true
    fx.wiki.session.token("csrf") shouldBe "csrf-2+\\"
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "fail with the second badtoken in a row and stop" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf("t1+\\"),
      eStep(badtoken, "t1+\\"),
      TestSession.csrf("t2+\\"),
      eStep(badtoken, "t2+\\")
    )
    val failure = intercept[ApiError](fx.wiki.request(e))
    failure shouldBe ApiError("badtoken", "Invalid CSRF token.", Some("edit"))
    for text <- Seq(failure.getMessage, failure.toString) do
      text should not include "t1+"
      text should not include "t2+"
    fx.sent should have size 4
    fx.backend.assertExhausted()
  }

  it should "be repaired with OAuth 2 as well" in {
    val fx = TestSession.loggedIn(
      userInfoStep,
      TestSession.csrf("stale+\\"),
      eStep(badtoken, "stale+\\"),
      TestSession.csrf("csrf-2+\\"),
      eStep(ok, "csrf-2+\\")
    )
    fx.wiki.session.login(Credentials.OAuth2("example-access-token"))
    fx.wiki.request(e).batchComplete shouldBe true
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "leave a request with a token of its own unrepaired" in {
    val fx = TestSession.loggedIn(eStep(badtoken, "own+\\"))
    intercept[ApiError](fx.wiki.request(e.param("token", Single("own+\\")))).code shouldBe
      "badtoken"
    fx.backend.assertExhausted()
  }

  "a lost session" should "log in again once, fetch a fresh token and send the request again" in {
    val fx = TestSession.loggedIn(
      (Seq(TestSession.csrf(), eStep(lost)) ++ TestSession.login() ++
        Seq(TestSession.csrf("csrf-2+\\"), eStep(ok, "csrf-2+\\")))*
    )
    fx.wiki.request(e).batchComplete shouldBe true
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "fail with LoginFailed when the new login fails, and never go on anonymously" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      eStep(lost),
      TestSession.login().head,
      failedLogin,
      qStep(lost).withoutUser
    )
    intercept[LoginFailed](fx.wiki.request(e))
    // The last login failed: no user is stored, so no further login is tried (R19), and the
    // request still carries assert=user.
    intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertuserfailed"
    fx.sent.last.params.get("assert") shouldBe Some("user")
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "fail a second lost session in a row with the ApiError" in {
    val fx = TestSession.loggedIn(
      (Seq(TestSession.csrf(), eStep(lost)) ++ TestSession.login() ++
        Seq(TestSession.csrf("csrf-2+\\"), eStep(lost, "csrf-2+\\")))*
    )
    intercept[ApiError](fx.wiki.request(e)).code shouldBe "assertuserfailed"
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "be repaired for assertbotfailed and assertnameduserfailed too" in {
    for code <- Seq("assertbotfailed", "assertnameduserfailed") do
      val fx = TestSession.loggedIn(
        (Seq(TestSession.csrf(), eStep(err(code))) ++ TestSession.login() ++
          Seq(TestSession.csrf("csrf-2+\\"), eStep(ok, "csrf-2+\\")))*
      )
      withClue(code)(fx.wiki.request(e).batchComplete shouldBe true)
      edits(fx) shouldBe 2
      fx.backend.assertExhausted()
  }

  it should "not be repaired with OAuth 2" in {
    val fx = TestSession.loggedIn(userInfoStep, TestSession.csrf(), eStep(lost))
    fx.wiki.session.login(Credentials.OAuth2("example-access-token"))
    intercept[ApiError](fx.wiki.request(e)).code shouldBe "assertuserfailed"
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "repair a read as well" in {
    val fx = TestSession.loggedIn((qStep(lost) +: TestSession.login() :+ qStep(ok))*)
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "be repaired when the token fetch itself meets it, then fetch a fresh token" in {
    val fx = TestSession.loggedIn(
      (csrfLost +: TestSession.login()) ++ Seq(
        TestSession.csrf("csrf-2+\\"),
        eStep(ok, "csrf-2+\\")
      )*
    )
    fx.wiki.request(e).batchComplete shouldBe true
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "be repaired when the token is asked for directly" in {
    val fx =
      TestSession.loggedIn((csrfLost +: TestSession.login() :+ TestSession.csrf("csrf-2+\\"))*)
    fx.wiki.session.token("csrf") shouldBe "csrf-2+\\"
    fx.backend.assertExhausted()
  }

  it should "not log in again after a login that failed" in {
    val backend = ScriptedBackend.sync(
      TestSession.login().head,
      failedLogin,
      csrfLost.withoutUser,
      qStep(lost).withoutUser
    )
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    intercept[LoginFailed](wiki.session.login(TestSession.credentials))
    intercept[ApiError](wiki.request(e)).code shouldBe "assertuserfailed"
    intercept[ApiError](wiki.request(q)).code shouldBe "assertuserfailed"
    logins(backend.sent) shouldBe 1
    backend.assertExhausted()
  }

  it should "repair badtoken and a lost session once each for one request" in {
    val fx = TestSession.loggedIn(
      (Seq(
        TestSession.csrf("stale+\\"),
        eStep(badtoken, "stale+\\"),
        TestSession.csrf("csrf-2+\\"),
        eStep(lost, "csrf-2+\\")
      ) ++ TestSession.login() ++ Seq(TestSession.csrf("csrf-3+\\"), eStep(badtoken, "csrf-3+\\")))*
    )
    intercept[ApiError](fx.wiki.request(e)).code shouldBe "badtoken"
    edits(fx) shouldBe 3
    fx.backend.assertExhausted()
  }

  "a write whose response is lost" should "surface the failure and not be sent again" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      eStep(Reply.fail(new IOException("read timed out")))
    )
    a[SttpClientException] should be thrownBy fx.wiki.request(e)
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "surface an HTTP 5xx answer and not be sent again" in {
    val fx = TestSession.loggedIn(TestSession.csrf(), eStep(Reply.status(503, "unavailable")))
    intercept[HttpError](fx.wiki.request(e)).status shouldBe 503
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  "a dry-run write" should "fetch no token and send nothing" in {
    val seen = ListBuffer.empty[ApiRequest]
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))()
    Pipeline.isDryRun(fx.wiki.request(e)) shouldBe true
    fx.sent shouldBe empty
    seen shouldBe Vector(e) // as given: no assert, no token
    fx.backend.assertExhausted()
  }

  "a dry-run read" should "be sent with assert" in {
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true))(qStep(ok))
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  private val botConfig = TestWiki.config.copy(assertAs = AssertAs.Bot)
  private def qBot(reply: Reply): Step =
    Step.user("action" -> "query", "list" -> "allpages", "assert" -> "bot")(reply)

  "a re-login that does not cure the assertion" should "be remembered, so that later failures surface without a login" in {
    val fx = TestSession.loggedIn(botConfig)(
      (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        Seq.fill(3)(qBot(err("assertbotfailed")))*
    )
    for _ <- 1 to 3 do intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertbotfailed"
    logins(fx.sent) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "be forgotten by an explicit login" in {
    val fx = TestSession.loggedIn(botConfig)(
      (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        (qBot(err("assertbotfailed")) +: TestSession.login()) :+ qBot(ok)*
    )
    intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertbotfailed"
    fx.wiki.session.login(TestSession.credentials) shouldBe TestSession.user
    fx.wiki.request(q).batchComplete shouldBe true
    logins(fx.sent) shouldBe 3
    fx.backend.assertExhausted()
  }

  it should "expire after UncuredFor: no login within it, exactly one login for a request after it" in {
    val fx = TestSession.loggedIn(botConfig)(
      (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        Seq.fill(2)(qBot(err("assertbotfailed"))) ++
        (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        Seq.fill(2)(qBot(err("assertbotfailed")))*
    )
    def refused() = intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertbotfailed"
    SessionCore.UncuredFor shouldBe 10.minutes
    refused() // a login that does not cure it: remembered
    fx.time.sleep(SessionCore.UncuredFor - 1.second)
    refused() // within the 10 minutes: no login
    logins(fx.sent) shouldBe 1
    fx.time.sleep(1.second)
    refused() // after them: one login, which does not cure it either, so it is remembered again
    logins(fx.sent) shouldBe 2
    refused()
    logins(fx.sent) shouldBe 2
    fx.backend.assertExhausted()
  }

  "a re-login of the repair that fails in transport" should "keep the session established, so that the next request repairs again and succeeds" in {
    val config = TestWiki.config.copy(retry = api.RetryPolicy(maxAttempts = 1))
    val fx = TestSession.loggedIn(config)(
      (Seq(qStep(lost), TestSession.login().head.copy(reply = Reply.status(503, "unavailable"))) ++
        (qStep(lost) +: TestSession.login()) :+ qStep(ok))*
    )
    intercept[RetriesExhausted](fx.wiki.request(q)).last shouldBe a[HttpError]
    fx.wiki.request(q).batchComplete shouldBe true
    logins(fx.sent) shouldBe 1
    fx.backend.assertExhausted()
  }

  "a re-login of the repair refused with LoginFailed" should "end the repairs: later requests surface their failure without a login" in {
    val fx = TestSession.loggedIn(
      (Seq(qStep(lost), TestSession.login().head, failedLogin) ++
        Seq.fill(2)(qStep(lost).withoutUser))*
    )
    intercept[LoginFailed](fx.wiki.request(q))
    for _ <- 1 to 2 do intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertuserfailed"
    logins(fx.sent) shouldBe 1
    fx.backend.assertExhausted()
  }

  "a request with an assert of its own" should "not be repaired by a login, nor be remembered" in {
    val own = q.param("assert", Single("user"))
    // The request with its own assert carries no assertuser either.
    val fx = TestSession.loggedIn(
      (qStep(lost).withoutUser +: qStep(lost) +: TestSession.login()) :+ qStep(ok)*
    )
    intercept[ApiError](fx.wiki.request(own)).code shouldBe "assertuserfailed"
    logins(fx.sent) shouldBe 0
    fx.wiki.request(q).batchComplete shouldBe true
    logins(fx.sent) shouldBe 1
    fx.backend.assertExhausted()
  }

  "the repair notice" should "name the action, the code and the repair, and no value" in {
    SessionCore.repairNotice("edit", "badtoken", "sending it again with a new csrf token") shouldBe
      "edit: refused with badtoken; sending it again with a new csrf token"
  }

  // Concurrent cases, on Future with held answers.

  private def await[A](f: Future[A]): A = Await.result(f, 5.seconds)

  /** A `Future` wiki on `config` over `backend`, with virtual time and a count of the callers
    * waiting for a permit.
    */
  private def counted(backend: Backend[Future], config: WikiConfig = TestWiki.config)(using
      ExecutionContext
  ): (Wiki[Future], PipelineTesting.CountingLimiters[Future]) =
    val runtime = PipelineTesting.CountingLimiters(VirtualTime[Future])
    (Wiki(config, backend)(using runtime), runtime)

  "two concurrent writers" should "share one token fetch" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), eStep(ok), eStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val (wiki, runtime) = counted(held)
    await(wiki.session.login(TestSession.credentials))
    val writes = Seq(wiki.request(e), wiki.request(e))
    while held.nextSend() != tokenSent do ()
    // The second writer waits for the wallet's permit while the first one's fetch is in flight.
    runtime.awaitWaiting(1)
    token.success(())
    await(Future.sequence(writes)).map(_.batchComplete) shouldBe Seq(true, true)
    csrfFetches(scripted.sent) shouldBe 1
    scripted.assertExhausted()
  }

  /** Sends the edits to `edits` and every other request to `others`, so that each script has an
    * order of its own while the edits and the token requests interleave.
    */
  private final class Routed(edits: Backend[Future], others: Backend[Future])
      extends Backend[Future]:
    val monad: MonadError[Future] = others.monad
    def send[T](request: GenericRequest[T, Any & Effect[Future]]): Future[Response[T]] =
      val edit = request.body match
        case StringBody(body, _, _) => body.split('&').contains("action=edit")
        case _                      => false
      if edit then edits.send(request) else others.send(request)
    def close(): Future[Unit] = Future.unit

  "ten concurrent writers that meet badtoken with the same token" should "cause one new token request" in {
    given ExecutionContext = ExecutionContext.global
    val n = 10
    val editScript = ScriptedBackend.future(
      (Seq.fill(n)(eStep(badtoken, "stale+\\")) ++ Seq.fill(n)(eStep(ok, "csrf-2+\\")))*
    )
    val otherScript = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf("stale+\\"), TestSession.csrf("csrf-2+\\")))*
    )
    val editsHeld = PipelineTesting.Held(editScript)
    val firstAnswer = editsHeld.hold(1)
    val (wiki, runtime) =
      counted(Routed(editsHeld, otherScript), TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe "stale+\\"
    val writes = Seq.fill(n)(wiki.request(e))
    editsHeld.nextSend() shouldBe 1
    // The other nine have taken the stale token and queue for the write permit; only then is the
    // first write refused.
    runtime.awaitWaiting(n - 1)
    firstAnswer.success(())
    await(Future.sequence(writes)).map(_.batchComplete) shouldBe Seq.fill(n)(true)
    csrfFetches(otherScript.sent) shouldBe 2
    edits(editScript.sent) shouldBe 2 * n
    editScript.assertExhausted()
    otherScript.assertExhausted()
  }

  /** A `Future` wiki over `backend` whose permits can be held, with the counts of the callers
    * waiting for a permit, and the numbers of its login limiter and of its pipeline's main limiter,
    * read from the permits its login takes (the login limiter's first, then one main permit per
    * request).
    */
  private def gated(backend: Backend[Future], config: WikiConfig = TestWiki.config)(using
      ExecutionContext
  ): Gated =
    val counting = PipelineTesting.CountingLimiters(VirtualTime[Future])
    val gates = PipelineTesting.HeldGrants(counting)
    val wiki = Wiki(config, backend)(using gates)
    await(wiki.session.login(TestSession.credentials))
    val loginLimiter = gates.granted.head
    val main = gates.granted(1)
    gates.granted shouldBe Vector(loginLimiter, main, main, main)
    Gated(wiki, counting, gates, loginLimiter, main)

  private final case class Gated(
      wiki: Wiki[Future],
      counting: PipelineTesting.CountingLimiters[Future],
      gates: PipelineTesting.HeldGrants,
      loginLimiter: Int,
      main: Int
  )

  /** Whether the request is one of a bot-password login's own: the login token, `action=login` or
    * the identity check.
    */
  private def ofLogin(r: SentRequest): Boolean =
    r.params.get("type").contains("login") || r.params.get("action").contains("login") ||
      r.params.get("meta").contains("userinfo")

  /** What `n` writers whose shared csrf fetch failed its assertion may send after the first login:
    * one re-login (`action=login` twice in all: the first login and the re-login), two csrf fetches
    * (the failed one and one after the re-login), each writer's edit once, with the token fetched
    * after the re-login, and `assert` on every request but the re-login's own.
    */
  private def oneRelogin(sent: Seq[SentRequest], n: Int): Unit =
    val afterLogin = sent.drop(TestSession.login().size)
    logins(sent) shouldBe 2
    afterLogin.count(ofLogin) shouldBe TestSession.login().size
    csrfFetches(sent) shouldBe 2
    sent.filter(_.params.get("action").contains("edit")).map(_.params("token")) shouldBe
      Seq.fill(n)("csrf-2+\\")
    afterLogin.filterNot(ofLogin).map(_.params.get("assert")) shouldBe
      Seq.fill(afterLogin.size - TestSession.login().size)(Some("user"))

  "writers that share a token fetch failing its assertion" should "cause one new login when all of them take the failure" in {
    given ExecutionContext = ExecutionContext.global
    val n = 3
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ (csrfLost +: TestSession.login()) ++
        (TestSession.csrf("csrf-2+\\") +: Seq.fill(n)(eStep(ok, "csrf-2+\\"))))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val g = gated(held)
    val writes = Seq.fill(n)(g.wiki.request(e))
    while held.nextSend() != tokenSent do ()
    // The login took four permits; the next is the first writer's, of the wallet.
    val wallet = g.gates.granted(4)
    g.counting.awaitWaitingAt(wallet, n - 1)
    // The first writer's repair will hold the login limiter and not start its re-login yet.
    val relogin = g.gates.hold(g.loginLimiter, 2)
    token.success(())
    // One writer's repair holds the login limiter (it is not counted as waiting once it runs).
    await(g.gates.reached(g.loginLimiter, 2))
    // The others have taken the recorded failure from the wallet and wait for the login limiter;
    // only then does the re-login clear the wallet.
    g.counting.awaitWaitingAt(g.loginLimiter, n - 1)
    relogin.success(())
    await(Future.sequence(writes)).map(_.batchComplete) shouldBe Seq.fill(n)(true)
    oneRelogin(scripted.sent, n)
    scripted.assertExhausted()
  }

  it should "cause one new login when one of them reads the wallet only after the re-login cleared it" in {
    given ExecutionContext = ExecutionContext.global
    val n = 3
    val (loginToken, loginAction, identity) = TestSession.login() match
      case Seq(loginToken, loginAction, identity) => (loginToken, loginAction, identity)
      case other                                  => fail(s"not three login steps: $other")
    // The late writer starts again in the re-login's generation before the user is stored: its
    // token fetch and its edit carry `assert` without `assertuser`.
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(
        csrfLost,
        loginToken,
        loginAction,
        TestSession.csrf("csrf-2+\\").withoutUser,
        identity,
        eStep(ok, "csrf-2+\\").withoutUser
      ) ++ Seq.fill(n - 1)(eStep(ok, "csrf-2+\\")))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val loginSent = tokenSent + 2
    val loginAnswer = held.hold(loginSent)
    val lateFetch = held.hold(loginSent + 1)
    val identityAnswer = held.hold(loginSent + 2)
    val g = gated(held)
    val writes = Seq.fill(n)(g.wiki.request(e))
    while held.nextSend() != tokenSent do ()
    // The login took four permits; the next is the first writer's, of the wallet.
    val wallet = g.gates.granted(4)
    g.counting.awaitWaitingAt(wallet, n - 1)
    val relogin = g.gates.hold(g.loginLimiter, 2)
    // The last writer in the wallet's queue is given the permit and does nothing yet.
    val late = g.gates.hold(wallet, n)
    token.success(())
    // One writer's repair holds the login limiter (it is not counted as waiting once it runs).
    await(g.gates.reached(g.loginLimiter, 2))
    // The other has taken the failure and waits for the login limiter.
    g.counting.awaitWaitingAt(g.loginLimiter, n - 2)
    relogin.success(())
    // The re-login has cleared the wallet, moved the generation and sent action=login.
    while held.nextSend() != loginSent do ()
    late.success(())
    // The late writer finds no failure in the wallet; its fetch declines, it starts again with the
    // new generation and fetches its token, which waits for the main permit action=login holds.
    g.counting.awaitWaitingAt(g.main, 1)
    loginAnswer.success(())
    while held.nextSend() != loginSent + 1 do ()
    // The identity check waits behind the late writer's token fetch.
    g.counting.awaitWaitingAt(g.main, 1)
    lateFetch.success(())
    while held.nextSend() != loginSent + 2 do ()
    // The late writer's edit waits behind the identity check.
    g.counting.awaitWaitingAt(g.main, 1)
    identityAnswer.success(())
    await(Future.sequence(writes)).map(_.batchComplete) shouldBe Seq.fill(n)(true)
    oneRelogin(scripted.sent, n)
    scripted.assertExhausted()
  }

  // A token fetch of an earlier session: its failure goes only to callers of the session it was
  // fetched under, and its token is not handed to a caller of a later generation. Each case runs
  // with two main permits, so that a slow fetch does not hold up the login.

  private val twoPermits = TestWiki.config.copy(maxConcurrent = 2)
  private val csrf2 = TestSession.csrf("csrf-2+\\")
  private val edit2 = eStep(ok, "csrf-2+\\")

  /** Completes the first writer's failing fetch and holds its repair before the re-login. */
  private def firstWriterLost(
      g: Gated,
      held: PipelineTesting.Held
  ): (Future[ApiResponse], Promise[Unit], Int) =
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val first = g.wiki.request(e)
    while held.nextSend() != tokenSent do ()
    val wallet = g.gates.granted(4)
    val relogin = g.gates.hold(g.loginLimiter, 2)
    token.success(())
    await(g.gates.reached(g.loginLimiter, 2))
    (first, relogin, wallet)

  "a re-logged writer" should "not take the failure of a token fetch issued in the lost session" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(csrfLost, csrfLost) ++ TestSession.login() ++
        Seq(csrf2, edit2, edit2))*
    )
    val held = PipelineTesting.Held(scripted)
    val staleFetch = held.hold(5)
    val g = gated(held, twoPermits)
    val (first, relogin, wallet) = firstWriterLost(g, held)
    // A second writer starts in the lost session: the recorded failure is not one it waited for,
    // so it fetches, under the lost session; the answer is slow.
    val second = g.wiki.request(e)
    while held.nextSend() != 5 do ()
    relogin.success(())
    while held.nextSend() != 8 do ()
    // The re-logged writer waits for the wallet's permit behind the slow fetch.
    g.counting.awaitWaitingAt(wallet, 1)
    staleFetch.success(())
    await(first).batchComplete shouldBe true
    await(second).batchComplete shouldBe true
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  it should "not take the failure of a fetch that ran between the re-login's clearing and the new session" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(csrfLost, csrfLost) ++ TestSession.login() ++
        Seq(csrf2, edit2, edit2))*
    )
    val held = PipelineTesting.Held(scripted)
    val gapFetch = held.hold(5)
    val g = gated(held, twoPermits)
    // The second writer queues behind the first one's fetch; its turn is held.
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val first = g.wiki.request(e)
    while held.nextSend() != tokenSent do ()
    val wallet = g.gates.granted(4)
    val second = g.wiki.request(e)
    g.counting.awaitWaitingAt(wallet, 1)
    val late = g.gates.hold(wallet, 2)
    val newSession = g.gates.holdChange {
      case (a: SessionCore.State, b: SessionCore.State) => b.generation != a.generation
      case _                                            => false
    }
    token.success(())
    // The re-login has cleared the wallet, and the session has not moved on yet.
    await(newSession.reached)
    late.success(())
    // The second writer finds neither a token nor a failure and fetches under the lost session.
    while held.nextSend() != 5 do ()
    newSession.gate.success(())
    while held.nextSend() != 8 do ()
    g.counting.awaitWaitingAt(wallet, 1)
    gapFetch.success(())
    await(first).batchComplete shouldBe true
    await(second).batchComplete shouldBe true
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  it should "not take the failure of a fetch that its re-login's generation sent before the user was stored" in {
    given ExecutionContext = ExecutionContext.global
    val (loginToken, loginAction, identity) = TestSession.login() match
      case Seq(loginToken, loginAction, identity) => (loginToken, loginAction, identity)
      case other                                  => fail(s"not three login steps: $other")
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(csrfLost, loginToken, csrfLost.withoutUser, loginAction) ++
        Seq(identity, csrf2, edit2, edit2))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val loginTokenAnswer = held.hold(tokenSent + 1)
    val earlyFetch = held.hold(tokenSent + 2)
    val g = gated(held, twoPermits)
    val first = g.wiki.request(e)
    while held.nextSend() != tokenSent do ()
    val wallet = g.gates.granted(4)
    val second = g.wiki.request(e)
    g.counting.awaitWaitingAt(wallet, 1)
    val late = g.gates.hold(wallet, 2)
    token.success(())
    // The re-login has sent its login token request: the session has moved on, no user is stored.
    while held.nextSend() != tokenSent + 1 do ()
    late.success(())
    // The second writer's fetch declines, it starts again in the new generation and fetches before
    // the login is done; the wiki refuses that fetch's assertion, slowly.
    while held.nextSend() != tokenSent + 2 do ()
    loginTokenAnswer.success(())
    while held.nextSend() != tokenSent + 4 do ()
    g.counting.awaitWaitingAt(wallet, 1)
    earlyFetch.success(())
    await(first).batchComplete shouldBe true
    await(second).batchComplete shouldBe true
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  "a writer of a new session" should "not be given a token fetched in the earlier session" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ (TestSession.csrf("csrf-old+\\") +: TestSession.login()) ++
        Seq(csrf2, edit2, edit2))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val oldToken = held.hold(tokenSent)
    val g = gated(held, twoPermits)
    // A writer's fetch in the first session is slow; meanwhile the account logs in again.
    val before = g.wiki.request(e)
    while held.nextSend() != tokenSent do ()
    val wallet = g.gates.granted(4)
    await(g.wiki.session.login(TestSession.credentials))
    val after = g.wiki.request(e)
    g.counting.awaitWaitingAt(wallet, 1)
    oldToken.success(())
    await(after).batchComplete shouldBe true
    await(before).batchComplete shouldBe true
    edits(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  /** Another account's bot password and the three steps of its successful login. */
  private val other: Credentials.BotPassword =
    Credentials.BotPassword("ExampleUser@ExampleBot", "another-fake-password")
  private val otherLogin: Seq[Step] = Seq(
    Step.api("action" -> "query", "meta" -> "tokens", "type" -> "login")(
      Reply.json("""{"batchcomplete":true,"query":{"tokens":{"logintoken":"login-2+\\"}}}""")
    ),
    Step.api(
      "action" -> "login",
      "lgname" -> other.user,
      "lgpassword" -> other.password,
      "lgtoken" -> "login-2+\\"
    )(Reply.json("""{"login":{"result":"Success","lguserid":2,"lgusername":"ExampleUser"}}""")),
    Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
      Reply.json(
        TestSession.userInfoJson(
          TestSession.user
            .copy(id = Some(UserId(2)), user = UserTarget.Name(UserName("ExampleUser")))
        )
      )
    )
  )
  private val logoutStep =
    Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))

  /** A logged-in `Future` wiki with a cached csrf token sends `e`, whose answer `reply` is held
    * while `meanwhile` runs (scripted by `meanwhileSteps`); then the answer is released. The
    * original failure must surface and nothing more be sent.
    */
  private def boundToIdentity(reply: Reply, meanwhileSteps: Seq[Step])(
      meanwhile: Wiki[Future] => Future[?]
  )(using ExecutionContext): ApiError =
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), eStep(reply)) ++ meanwhileSteps)*
    )
    val held = PipelineTesting.Held(scripted)
    val writeSent = TestSession.login().size + 2
    val answer = held.hold(writeSent)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe TestSession.CsrfToken
    val write = wiki.request(e)
    while held.nextSend() != writeSent do ()
    await(meanwhile(wiki))
    answer.success(())
    val failure = intercept[ApiError](await(write))
    scripted.sent should have size (writeSent + meanwhileSteps.size)
    scripted.assertExhausted()
    failure

  "a request refused after a concurrent logout" should "surface the badtoken, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(badtoken, Seq(logoutStep))(_.session.logout).code shouldBe "badtoken"
  }

  it should "surface the failed assertion, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(lost, Seq(logoutStep))(_.session.logout).code shouldBe "assertuserfailed"
  }

  "a request refused after a concurrent login as another account" should "surface the badtoken, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(badtoken, otherLogin)(_.session.login(other)).code shouldBe "badtoken"
  }

  it should "surface the failed assertion, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(lost, otherLogin)(_.session.login(other)).code shouldBe "assertuserfailed"
  }

  /** The messages the library's logger receives while `body` runs, and its result. */
  private def logging[A](body: => A): (A, Vector[String]) =
    val logger = Logger.getLogger(WikiConfig.LoggerName)
    val records = new ConcurrentLinkedQueue[String]()
    val handler = new Handler:
      def publish(record: LogRecord): Unit = records.add(record.getMessage)
      def flush(): Unit = ()
      def close(): Unit = ()
    logger.addHandler(handler)
    try
      val result = body
      (result, records.toArray(Array.empty[String]).toVector)
    finally logger.removeHandler(handler)

  /** A write with an action of its own, so that no other suite's log line can be taken for it. */
  private val noticed = e.copy(action = "example-notice")
  private def noticedStep(reply: Reply, token: String = TestSession.CsrfToken): Step =
    Step.write("action" -> "example-notice", "title" -> "A", "appendtext" -> "x", "token" -> token)(
      reply
    )
  private val tokenNotice =
    SessionCore.repairNotice("example-notice", "badtoken", "sending it again with a new csrf token")

  "the badtoken notice" should "be logged when the request is sent again" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf("stale+\\"),
      noticedStep(badtoken, "stale+\\"),
      TestSession.csrf("csrf-2+\\"),
      noticedStep(ok, "csrf-2+\\")
    )
    val (_, lines) = logging(fx.wiki.request(noticed).batchComplete shouldBe true)
    lines.count(_ == tokenNotice) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "not be logged when the session changed account meanwhile and nothing is sent again" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), noticedStep(badtoken), logoutStep))*
    )
    val held = PipelineTesting.Held(scripted)
    val writeSent = TestSession.login().size + 2
    val answer = held.hold(writeSent)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe TestSession.CsrfToken
    val (code, lines) = logging {
      val write = wiki.request(noticed)
      while held.nextSend() != writeSent do ()
      await(wiki.session.logout)
      answer.success(())
      intercept[ApiError](await(write)).code
    }
    code shouldBe "badtoken"
    lines should not contain tokenNotice
    scripted.assertExhausted()
  }

  "an anonymous request refused with badtoken after a concurrent login" should "surface it, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    val anonymousToken =
      Step.api("action" -> "query", "meta" -> "tokens", "type" -> "csrf")(
        Reply.json("""{"batchcomplete":true,"query":{"tokens":{"csrftoken":"+\\"}}}""")
      )
    val anonymousEdit = Step.api(
      "action" -> "edit",
      "title" -> "A",
      "appendtext" -> "x",
      "token" -> "+\\"
    )(badtoken)
    val scripted =
      ScriptedBackend.future((Seq(anonymousToken, anonymousEdit) ++ TestSession.login())*)
    val held = PipelineTesting.Held(scripted)
    val answer = held.hold(2)
    val config = TestWiki.config.copy(maxConcurrent = 2, anonymousWrites = true)
    val wiki = Wiki(config, held)(using VirtualTime[Future])
    val write = wiki.request(e)
    while held.nextSend() != 2 do ()
    await(wiki.session.login(TestSession.credentials))
    answer.success(())
    intercept[ApiError](await(write)).code shouldBe "badtoken"
    scripted.sent should have size 5
    scripted.assertExhausted()
  }

  "several requests that meet a failed assertion for the same lost session" should "cause one new login" in {
    given ExecutionContext = ExecutionContext.global
    val n = 3
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq.fill(n)(qStep(lost)) ++ TestSession.login() ++
        Seq.fill(n)(qStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val first = TestSession.login().size + 1
    val gates = (first until first + n).map(held.hold)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = n), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    val reads = Seq.fill(n)(wiki.request(q))
    // Held numbers a request when it is handed over and reports it once recorded, so the reads
    // can be reported in any order: wait until all of them are.
    @tailrec def awaitSends(seen: Set[Int]): Unit =
      if !(first until first + n).forall(seen) then awaitSends(seen + held.nextSend())
    awaitSends(Set.empty)
    gates.foreach(_.success(()))
    await(Future.sequence(reads)).map(_.batchComplete) shouldBe Seq.fill(n)(true)
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  "a write without a token whose session switches account while it waits out the write interval" should "go out with assertuser and surface assertnameduserfailed, with no login and no re-send" in {
    given ExecutionContext = ExecutionContext.global
    val purge = ApiRequest("purge", Vector("titles" -> Single("A")), write = true)
    def purgeStep(reply: Reply): Step =
      Step.api(
        "action" -> "purge",
        "titles" -> "A",
        "assert" -> "user",
        "assertuser" -> "ExampleAdmin"
      )(reply)
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(purgeStep(ok)) ++ otherLogin ++
        Seq(purgeStep(err("assertnameduserfailed"))))*
    )
    val time = PipelineTesting.GatedTime()
    val wiki = Wiki(TestWiki.config, scripted)(using time)
    await(wiki.session.login(TestSession.credentials))
    await(wiki.request(purge)).batchComplete shouldBe true
    val second = wiki.request(purge)
    // It passed the session's checks and waits for the interval holding only the write permit.
    time.nextSleep() shouldBe 10.seconds
    await(wiki.session.login(other)).user shouldBe UserTarget.Name(UserName("ExampleUser"))
    time.wake()
    intercept[ApiError](await(second)).code shouldBe "assertnameduserfailed"
    logins(scripted.sent) shouldBe 2
    scripted.sent.last.params.get("assertuser") shouldBe Some("ExampleAdmin")
    scripted.assertExhausted()
  }

  "assertnameduserfailed after a concurrent login as another account" should "surface, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(err("assertnameduserfailed"), otherLogin)(_.session.login(other)).code shouldBe
      "assertnameduserfailed"
  }

  "a request that fails its assertion after another caller logged in" should "be sent again without a login" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(qStep(lost)) ++ TestSession.login() ++ Seq(qStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val sent = TestSession.login().size + 1
    val gate = held.hold(sent)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    val read = wiki.request(q)
    while held.nextSend() != sent do ()
    await(wiki.session.login(TestSession.credentials))
    gate.success(())
    await(read).batchComplete shouldBe true
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  it should "be sent again without a login when it was sent while that login ran" in {
    given ExecutionContext = ExecutionContext.global
    val again = TestSession.login()
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++
        Seq(again(0), qStep(lost).withoutUser, again(1), again(2), qStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val loginGate = held.hold(tokenSent)
    val readGate = held.hold(tokenSent + 1)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    val loggingIn = wiki.session.login(TestSession.credentials)
    while held.nextSend() != tokenSent do ()
    val read = wiki.request(q)
    while held.nextSend() != tokenSent + 1 do ()
    loginGate.success(())
    await(loggingIn) shouldBe TestSession.user
    readGate.success(())
    await(read).batchComplete shouldBe true
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  // The generation is checked again once the token is resolved, just before the send.

  /** A logged-in request for a token of `tokenType`, answering `{tokenType}-1+\`. */
  private def tokenStep(tokenType: String, step: Seq[(String, String)] => Reply => Step): Step =
    step(Seq("action" -> "query", "meta" -> "tokens", "type" -> tokenType))(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"tokens":{"${tokenType}token":"$tokenType-1+\\\\"}}}"""
      )
    )
  private def userToken(tokenType: String): Step = tokenStep(tokenType, p => Step.user(p*))
  private def anonymousToken(tokenType: String): Step = tokenStep(tokenType, p => Step.api(p*))

  /** Each sent request as its action, with the token type of a token request. */
  private def sequence(sent: Seq[SentRequest]): Seq[String] =
    sent.map(r => r.params("action") + r.params.get("type").fold("")("/" + _))

  private val loginSequence = Seq("query/login", "login", "query")

  "a repaired request whose session switches account while it waits for its token" should "surface the badtoken and send nothing more" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), eStep(badtoken), userToken("rollback")) ++
        otherLogin)*
    )
    val held = PipelineTesting.Held(scripted)
    val editSent = TestSession.login().size + 2
    val editAnswer = held.hold(editSent)
    val rollbackAnswer = held.hold(editSent + 1)
    val (wiki, runtime) = counted(held, TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe TestSession.CsrfToken
    val write = wiki.request(e)
    while held.nextSend() != editSent do ()
    // Another caller's token fetch holds the wallet's permit.
    val rollback = wiki.session.token("rollback")
    while held.nextSend() != editSent + 1 do ()
    editAnswer.success(())
    // The repaired attempt has passed the identity check and waits for the wallet's permit.
    runtime.awaitWaiting(1)
    await(wiki.session.login(other))
    rollbackAnswer.success(())
    intercept[ApiError](await(write)).code shouldBe "badtoken"
    await(rollback) shouldBe "rollback-1+\\"
    sequence(scripted.sent) shouldBe
      loginSequence ++ Seq("query/csrf", "edit", "query/rollback") ++ loginSequence
    scripted.assertExhausted()
  }

  it should "surface the badtoken whether its token comes from a shared fetch or from the cache" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), eStep(badtoken), eStep(badtoken)) ++
        (TestSession.csrf("csrf-2+\\") +: otherLogin))*
    )
    val held = PipelineTesting.Held(scripted)
    val firstEdit = TestSession.login().size + 2
    val answers = Seq(held.hold(firstEdit), held.hold(firstEdit + 1))
    val newToken = held.hold(firstEdit + 2)
    val (wiki, runtime) = counted(held, TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe TestSession.CsrfToken
    // Unpaced, so that both writes are in flight with the same token at once.
    val writes = Seq.fill(2)(wiki.core.execute(e, Pacing.Unpaced))
    @tailrec def awaitSends(seen: Set[Int]): Unit =
      if !(seen(firstEdit) && seen(firstEdit + 1)) then awaitSends(seen + held.nextSend())
    awaitSends(Set.empty)
    // The first refused write invalidates the token and fetches a new one, in A's session.
    answers(0).success(())
    while held.nextSend() != firstEdit + 2 do ()
    // The second waits for that fetch; it will find its result in the cache.
    answers(1).success(())
    runtime.awaitWaiting(1)
    await(wiki.session.login(other))
    newToken.success(())
    for write <- writes do intercept[ApiError](await(write)).code shouldBe "badtoken"
    sequence(scripted.sent) shouldBe
      loginSequence ++ Seq("query/csrf", "edit", "edit", "query/csrf") ++ loginSequence
    scripted.assertExhausted()
  }

  /** The restart error: the session changed while the request was being prepared. */
  private def restartError(failure: Throwable): Unit =
    failure shouldBe a[RetriesExhausted]
    failure.asInstanceOf[RetriesExhausted].last shouldBe an[IllegalStateException]

  "a first attempt that races a login from anonymous" should "fail with the restart error and send nothing" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future((anonymousToken("rollback") +: TestSession.login())*)
    val held = PipelineTesting.Held(scripted)
    val rollbackAnswer = held.hold(1)
    val (wiki, runtime) =
      counted(held, TestWiki.config.copy(maxConcurrent = 3, anonymousWrites = true))
    val rollback = wiki.session.token("rollback")
    while held.nextSend() != 1 do ()
    // An anonymous write waits for the wallet's permit while a login completes.
    val write = wiki.request(e)
    runtime.awaitWaiting(1)
    await(wiki.session.login(TestSession.credentials))
    rollbackAnswer.success(())
    restartError(intercept[RetriesExhausted](await(write)))
    await(rollback) shouldBe "rollback-1+\\"
    sequence(scripted.sent) shouldBe "query/rollback" +: loginSequence
    scripted.assertExhausted()
  }

  "a first attempt that races a logout" should "fail with the restart error and send nothing, with OAuth 2" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(userInfoStep, userToken("rollback"))
    val held = PipelineTesting.Held(scripted)
    val rollbackAnswer = held.hold(2)
    val (wiki, runtime) = counted(held, TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(Credentials.OAuth2("example-access-token")))
    val rollback = wiki.session.token("rollback")
    while held.nextSend() != 2 do ()
    val write = wiki.request(e)
    runtime.awaitWaiting(1)
    await(wiki.session.logout)
    rollbackAnswer.success(())
    restartError(intercept[RetriesExhausted](await(write)))
    await(rollback) shouldBe "rollback-1+\\"
    sequence(scripted.sent) shouldBe Seq("query", "query/rollback")
    scripted.assertExhausted()
  }

  it should "fail with the restart error and send nothing, with a bot password and an uncached token type" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), userToken("patrol"), logoutStep))*
    )
    val held = PipelineTesting.Held(scripted)
    val patrolSent = TestSession.login().size + 2
    val patrolAnswer = held.hold(patrolSent)
    val (wiki, runtime) = counted(held, TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe TestSession.CsrfToken
    val patrol = wiki.session.token("patrol")
    while held.nextSend() != patrolSent do ()
    // A write needing a rollback token waits behind the patrol fetch; logout uses its cached csrf.
    val write = wiki.request(e.copy(token = Some("rollback")))
    runtime.awaitWaiting(1)
    await(wiki.session.logout)
    patrolAnswer.success(())
    restartError(intercept[RetriesExhausted](await(write)))
    await(patrol) shouldBe "patrol-1+\\"
    sequence(scripted.sent) shouldBe
      loginSequence ++ Seq("query/csrf", "query/patrol", "logout")
    scripted.assertExhausted()
  }

  "a first attempt whose session was logged in again as the same account" should "start again and be sent once" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(userToken("rollback"), qStep(lost)) ++ TestSession.login() ++
        Seq(qStep(ok), TestSession.csrf("csrf-2+\\"), eStep(ok, "csrf-2+\\")))*
    )
    val held = PipelineTesting.Held(scripted)
    val rollbackSent = TestSession.login().size + 1
    val rollbackAnswer = held.hold(rollbackSent)
    val (wiki, runtime) = counted(held, TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(TestSession.credentials))
    val rollback = wiki.session.token("rollback")
    while held.nextSend() != rollbackSent do ()
    val write = wiki.request(e)
    runtime.awaitWaiting(1)
    // Another caller's read fails its assertion; its repair logs the same account in again.
    await(wiki.request(q)).batchComplete shouldBe true
    rollbackAnswer.success(())
    await(write).batchComplete shouldBe true
    await(rollback) shouldBe "rollback-1+\\"
    edits(scripted.sent) shouldBe 1
    sequence(scripted.sent) shouldBe
      loginSequence ++ Seq("query/rollback", "query") ++ loginSequence ++
      Seq("query", "query/csrf", "edit")
    scripted.assertExhausted()
  }

  it should "give up when the session changes on every attempt" in {
    given ExecutionContext = ExecutionContext.global
    val types = Seq("rollback", "patrol", "watch", "userrights")
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ types.flatMap(t => userToken(t) +: TestSession.login()))*
    )
    val held = PipelineTesting.Held(scripted)
    val per = 1 + TestSession.login().size
    val fetchSent = types.indices.map(i => TestSession.login().size + 1 + i * per)
    val answers = fetchSent.map(held.hold)
    val (wiki, runtime) = counted(held, TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(TestSession.credentials))
    val fetches = Vector.newBuilder[Future[String]]
    fetches += wiki.session.token(types(0))
    while held.nextSend() != fetchSent(0) do ()
    val write = wiki.request(e)
    for i <- types.indices do
      // The write waits for the wallet's permit behind the fetch of types(i).
      runtime.awaitWaiting(1)
      await(wiki.session.login(TestSession.credentials))
      if i + 1 < types.size then
        // The next fetch queues behind the write, so that it holds the permit when the write
        // starts again.
        fetches += wiki.session.token(types(i + 1))
        runtime.awaitWaiting(2)
      answers(i).success(())
      if i + 1 < types.size then while held.nextSend() != fetchSent(i + 1) do ()
    val failure = intercept[RetriesExhausted](await(write))
    failure.attempts shouldBe 4
    failure.last shouldBe an[IllegalStateException]
    await(Future.sequence(fetches.result())) shouldBe types.map(t => s"$t-1+\\")
    edits(scripted.sent) shouldBe 0
    scripted.assertExhausted()
  }
