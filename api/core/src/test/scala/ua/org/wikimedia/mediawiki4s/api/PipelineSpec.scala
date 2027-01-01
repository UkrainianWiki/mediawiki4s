package ua.org.wikimedia.mediawiki4s.api

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.{IOException, InterruptedIOException}
import java.net.{
  ConnectException,
  MalformedURLException,
  NoRouteToHostException,
  PortUnreachableException,
  ProtocolException,
  SocketException,
  SocketTimeoutException,
  URISyntaxException,
  URLDecoder,
  UnknownHostException
}
import java.net.http.{HttpConnectTimeoutException, HttpTimeoutException}
import java.nio.channels.ClosedByInterruptException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response, SttpClientException}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.testkit.*

class PipelineSpec extends AnyFlatSpec with Matchers:
  import PipelineTesting.*

  private def fx(directory: String, name: String) = TestFixtures.loadFixture(directory, name)

  /** Records the permits of each limiter built and every permit taken; `events` records each
    * permit's enter and exit, labelled with its limiter's number of permits, and each sleep, in
    * order.
    */
  private final class CountingRuntime(underlying: ApiRuntime[Identity])
      extends ApiRuntime[Identity]:
    val limiterPermits: ListBuffer[Int] = ListBuffer.empty
    val permitsTaken = AtomicInteger(0)
    val events: ListBuffer[String] = ListBuffer.empty
    def sleep(duration: FiniteDuration): Identity[Unit] =
      events += "sleep"
      underlying.sleep(duration)
    def monotonic: Identity[FiniteDuration] = underlying.monotonic
    def unsafeCell[A](initial: A): Cell[Identity, A] = underlying.unsafeCell(initial)
    def unsafeLimiter(permits: Int): Limiter[Identity] =
      limiterPermits += permits
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[Identity]:
        def withPermit[A](fa: => Identity[A]): Identity[A] =
          permitsTaken.incrementAndGet()
          limiter.withPermit {
            events += s"enter/$permits"
            val result = fa
            events += s"exit/$permits"
            result
          }
    def loop[S, B](initial: S)(step: S => Identity[Either[S, B]]): Identity[B] =
      underlying.loop(initial)(step)

  /** Passes requests to `scripted` and records each send in the runtime's events. */
  private def sending(scripted: ScriptedBackend[Identity], runtime: CountingRuntime) =
    new Backend[Identity]:
      val monad: MonadError[Identity] = scripted.monad
      def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
        runtime.events += "send"
        scripted.send(request)
      def close(): Unit = ()

  private val w = ApiRequest("purge", Vector("titles" -> Multi(Seq("A"))), write = true)
  private val wStep = Step.api("action" -> "purge", "titles" -> "A")(ok)

  "run" should "send a read as GET with the User-Agent and the fixed parameters" in {
    val (pipeline, backend, _) =
      fixture(Step.api("action" -> "paraminfo", "modules" -> "query+categorymembers")(ok))()
    pipeline.run(ApiRequest("paraminfo", "modules" -> Multi(Seq("query+categorymembers"))))
    val sent = backend.sent.head
    sent.method shouldBe "GET"
    sent.headers("user-agent") shouldBe TestWiki.userAgent.value
    sent.uri should include("modules=query%2Bcategorymembers")
    backend.assertExhausted()
  }

  it should "send maxlag when configured, and never for paraminfo" in {
    val (pipeline, backend, _) = fixture(
      Step.exact(
        "action" -> "query",
        "list" -> "allpages",
        "format" -> "json",
        "formatversion" -> "2",
        "errorformat" -> "plaintext",
        "maxlag" -> "5"
      )(ok),
      Step.api("action" -> "paraminfo")(ok)
    )(TestWiki.config.copy(maxLag = Some(5)))
    pipeline.run(q)
    pipeline.run(ApiRequest("paraminfo"))
    backend.assertExhausted()
  }

  it should "POST a non-write with the promise header and a write without it" in {
    val (pipeline, backend, _) =
      fixture(Step.api("action" -> "parse")(ok), Step.api("action" -> "purge")(ok))()
    pipeline.run(ApiRequest("parse", post = true))
    pipeline.run(ApiRequest("purge", write = true))
    backend.sent.map(_.method) shouldBe Vector("POST", "POST")
    backend.sent(0).headers.get("promise-non-write-api-action") shouldBe Some("true")
    backend.sent(1).headers.get("promise-non-write-api-action") shouldBe None
    backend.sent(1).headers("user-agent") shouldBe TestWiki.userAgent.value
  }

  it should "wait readTimeout for the answer, whichever way a request is sent" in {
    val scripted = ScriptedBackend.sync(
      qStep(ok),
      Step.api("action" -> "parse")(ok),
      Step.api("action" -> "upload")(ok)
    )
    val backend = new Capturing(scripted)
    val config = TestWiki.config.copy(readTimeout = 5.minutes)
    val pipeline = new Pipeline(config, backend, VirtualTime[Identity])
    pipeline.run(q)
    pipeline.run(ApiRequest("parse", post = true))
    val file = FilePart("file", "Example.png", "image/png", Array[Byte](1))
    pipeline.run(ApiRequest("upload", files = Vector(file), write = true))
    backend.requests.map(_.options.readTimeout) shouldBe Seq.fill(3)(5.minutes)
    scripted.assertExhausted()
  }

  it should "POST a query longer than 2000 bytes and send files as multipart" in {
    val titles = (1 to 60).map(i => s"Title number $i with a long name")
    val (long, longBackend, _) =
      fixture(Step.api("action" -> "query", "titles" -> titles.mkString("|"))(ok))()
    long.run(ApiRequest("query", "titles" -> Multi(titles)))
    longBackend.sent.head.method shouldBe "POST"
    longBackend.sent.head.params("titles").split('|') should have size 60

    val bytes = Array[Byte](1, 2, 3, 4)
    val (upload, uploadBackend, _) =
      fixture(Step.api("action" -> "upload", "filename" -> "Example.png")(ok))()
    upload.run(
      ApiRequest(
        "upload",
        Vector("filename" -> Single("Example.png")),
        files = Vector(FilePart("file", "Example.png", "image/png", bytes))
      )
    )
    val sent = uploadBackend.sent.head
    sent.method shouldBe "POST"
    sent.files shouldBe Vector(SentFile("file", "Example.png", "image/png", bytes.length))
    sent.params("filename") shouldBe "Example.png"
  }

  it should "wait for Retry-After on a 429 and then succeed" in {
    val (pipeline, _, time) =
      fixture(qStep(Reply.status(429, "", Seq("Retry-After" -> "7"))), qStep(ok))()
    pipeline.run(q).batchComplete shouldBe true
    time.slept shouldBe Vector(7.seconds)
  }

  it should "back off 5 s doubling to 120 s on a 429 without Retry-After, then give up" in {
    val (pipeline, backend, time) = fixture(Vector.fill(10)(qStep(Reply.status(429)))*)()
    val e = intercept[RetriesExhausted](pipeline.run(q))
    (e.attempts, e.last) shouldBe (10, HttpError(429, None, ""))
    time.slept shouldBe Seq(5, 10, 20, 40, 80, 120, 120, 120, 120).map(_.seconds)
    backend.sent should have size 10
  }

  it should "wait at least lagFloor on maxlag" in {
    val (pipeline, _, time) = fixture(
      qStep(Reply.status(200, fx("/errors", "maxlag"), Seq("Retry-After" -> "2"))),
      qStep(ok)
    )()
    pipeline.run(q).batchComplete shouldBe true
    time.slept shouldBe Vector(5.seconds)
  }

  it should "retry a read after a 503, a transport failure and a body that is not JSON" in {
    Seq(Reply.status(503), Reply.fail(new IOException("reset")), Reply.json("<html>"))
      .foreach { first =>
        val (pipeline, backend, time) = fixture(qStep(first), qStep(ok))()
        pipeline.run(q).batchComplete shouldBe true
        time.slept shouldBe Vector(5.seconds)
        backend.assertExhausted()
      }
  }

  it should "fail at once on any other API error" in {
    val (pipeline, backend, time) = fixture(qStep(Reply.fixture("/errors", "several")))()
    intercept[ApiError](pipeline.run(q)).code shouldBe "badvalue"
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "not resend a write after a read failure, but retry one the server refused" in {
    val purge = ApiRequest("purge", write = true)
    val (broken, brokenBackend, _) =
      fixture(Step.api("action" -> "purge")(Reply.fail(new IOException("reset"))))()
    intercept[SttpClientException](broken.run(purge))
    brokenBackend.sent should have size 1

    val (refused, _, time) = fixture(
      Step.api("action" -> "purge")(
        Reply.json("""{"errors":[{"code":"ratelimited","text":"slow","module":"main"}]}""")
      ),
      Step.api("action" -> "purge")(ok)
    )()
    refused.run(purge).batchComplete shouldBe true
    time.slept shouldBe Vector(5.seconds)
  }

  it should "space writes by writeInterval and leave reads alone" in {
    val (pipeline, backend, time) = fixture(
      Step.api("action" -> "purge")(ok),
      qStep(ok),
      Step.api("action" -> "purge")(ok)
    )()
    pipeline.run(ApiRequest("purge", write = true))
    pipeline.run(q)
    pipeline.run(ApiRequest("purge", write = true))
    time.slept shouldBe Vector(10.seconds)
    backend.assertExhausted()
  }

  it should "pass warnings to onWarning and return them" in {
    val seen = ListBuffer.empty[ApiMessage]
    val (pipeline, _, _) = fixture(qStep(Reply.fixture("/warnings", "unrecognizedvalues")))(
      TestWiki.config.copy(onWarning = seen += _)
    )
    val response = pipeline.run(q)
    seen.map(_.code) shouldBe List("unrecognizedvalues")
    response.warnings shouldBe seen.toList
  }

  it should "warn once about a missing contact on a Wikimedia host" in {
    def warnings(config: WikiConfig): List[ApiMessage] =
      val seen = ListBuffer.empty[ApiMessage]
      val (pipeline, _, _) = fixture(qStep(ok), qStep(ok))(config.copy(onWarning = seen += _))
      pipeline.run(q)
      pipeline.run(q)
      seen.toList

    val wikimedia = WikiConfig.forHost("test.wikipedia.org").copy(maxLag = None)
    warnings(wikimedia.copy(userAgent = UserAgent.Default)).map(_.code) shouldBe
      List("mediawiki4s-user-agent-contact")
    warnings(wikimedia.copy(userAgent = TestWiki.userAgent)) shouldBe empty
    warnings(TestWiki.config.copy(userAgent = UserAgent.Default)) shouldBe empty
  }

  it should "run every request inside a permit of a limiter with maxConcurrent permits" in {
    val backend = ScriptedBackend.sync(qStep(ok), qStep(ok))
    val runtime = new CountingRuntime(VirtualTime[Identity])
    val pipeline = new Pipeline(TestWiki.config.copy(maxConcurrent = 3), backend, runtime)
    pipeline.run(q)
    pipeline.run(q)
    runtime.limiterPermits should contain(3)
    runtime.permitsTaken.get shouldBe 2
  }

  it should "fail inside Future, not when called, and retry there too" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(qStep(Reply.status(429)), qStep(ok))
    val time = VirtualTime[Future]
    val pipeline = new Pipeline(TestWiki.config, backend, time)
    val unresolved = pipeline.run(ApiRequest("edit", token = Some("csrf")))
    intercept[IllegalArgumentException](Await.result(unresolved, 5.seconds))
    Await.result(pipeline.run(q), 5.seconds).batchComplete shouldBe true
    Await.result(time.slept, 5.seconds) shouldBe Vector(5.seconds)
    backend.assertExhausted()
  }

  it should "refuse two token parameters inside Future, sending nothing" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future()
    val pipeline = new Pipeline(TestWiki.config, backend, VirtualTime[Future])
    val twice = pipeline.run(
      ApiRequest("logout", Vector("token" -> Single("a"), "token" -> Single("b")), post = true)
    )
    intercept[IllegalArgumentException](Await.result(twice, 5.seconds))
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "refuse two token parameters on a dry run too, before onDryRun, naming no value" in {
    val seen = ListBuffer.empty[ApiRequest]
    val (pipeline, backend, _) =
      fixture()(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))
    val e = intercept[IllegalArgumentException](
      pipeline.run(
        ApiRequest(
          "edit",
          Vector("token" -> Single("first-secret"), "token" -> Single("second-secret")),
          write = true
        )
      )
    )
    e.getMessage should include("token")
    e.getMessage should not include "secret"
    seen shouldBe empty
    backend.assertExhausted()
  }

  it should "not send a write in a dry run, report it and let reads through" in {
    val seen = ListBuffer.empty[ApiRequest]
    val (pipeline, backend, time) =
      fixture(qStep(ok))(TestWiki.config.copy(dryRun = true, onDryRun = seen += _))
    val r = pipeline.run(
      ApiRequest("edit", Vector("title" -> Single("A")), write = true, token = Some("csrf"))
    )
    Pipeline.isDryRun(r) shouldBe true
    r.body(Pipeline.DryRunKey)("action").str shouldBe "edit"
    seen.map(_.action) shouldBe List("edit")
    backend.sent shouldBe empty
    time.slept shouldBe empty
    Pipeline.isDryRun(pipeline.run(q)) shouldBe false
    backend.sent should have size 1
    backend.assertExhausted()
  }

  it should "take no permit for a dry-run write, paced or not" in {
    val backend = ScriptedBackend.sync()
    val runtime = new CountingRuntime(VirtualTime[Identity])
    val config = TestWiki.config.copy(dryRun = true, onDryRun = _ => ())
    val pipeline = new Pipeline(config, backend, runtime)
    Pipeline.isDryRun(pipeline.run(w)) shouldBe true
    Pipeline.isDryRun(pipeline.run(w, Pacing.Unpaced)) shouldBe true
    (runtime.permitsTaken.get, runtime.events.toList) shouldBe (0, Nil)
    backend.assertExhausted()
  }

  it should "answer a dry-run write inside Future, not when called, sending nothing" in {
    given ExecutionContext = ExecutionContext.global
    val seen = new ConcurrentLinkedQueue[ApiRequest]()
    val backend = ScriptedBackend.future()
    val time = new GatedTime
    val config = TestWiki.config.copy(dryRun = true, onDryRun = seen.add(_))
    val r = Await.result(new Pipeline(config, backend, time).run(w), 5.seconds)
    Pipeline.isDryRun(r) shouldBe true
    seen.toArray.toList shouldBe List(w)
    (backend.sent, time.sleeping) shouldBe (Vector.empty, Vector.empty)

    val refusing = config.copy(onDryRun = _ => throw new IllegalStateException("refused"))
    val failed = new Pipeline(refusing, backend, time).run(w)
    intercept[IllegalStateException](Await.result(failed, 5.seconds)).getMessage shouldBe "refused"
    backend.assertExhausted()
  }

  it should "send and wait for a retry inside the permit" in {
    val scripted = ScriptedBackend.sync(qStep(Reply.status(429)), qStep(ok))
    val runtime = new CountingRuntime(VirtualTime[Identity])
    new Pipeline(TestWiki.config, sending(scripted, runtime), runtime)
      .run(q)
      .batchComplete shouldBe true
    runtime.events.toList shouldBe List("enter/1", "send", "sleep", "send", "exit/1")
  }

  it should "hold the main permit around a write's sends and retry waits, not its pacing wait" in {
    val scripted = ScriptedBackend.sync(
      wStep,
      Step.api("action" -> "purge", "titles" -> "A")(Reply.status(429)),
      wStep,
      wStep
    )
    val runtime = new CountingRuntime(VirtualTime[Identity])
    val config = TestWiki.config.copy(maxConcurrent = 2)
    val pipeline = new Pipeline(config, sending(scripted, runtime), runtime)
    pipeline.run(w)
    runtime.events.clear()
    pipeline.run(w).batchComplete shouldBe true
    runtime.events.toList shouldBe
      List("enter/1", "sleep", "enter/2", "send", "sleep", "send", "exit/2", "exit/1")
    runtime.events.clear()
    pipeline.run(w, Pacing.Unpaced).batchComplete shouldBe true
    runtime.events.toList shouldBe List("enter/2", "send", "exit/2")
    scripted.assertExhausted()
  }

  it should "send a read while a paced write waits for its interval, with one main permit" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(wStep, qStep(ok), wStep)
    val time = new GatedTime
    val pipeline = new Pipeline(TestWiki.config, backend, time)
    Await.result(pipeline.run(w), 5.seconds).batchComplete shouldBe true
    val write = pipeline.run(w)
    time.nextSleep() shouldBe 10.seconds
    Await.result(pipeline.run(q), 5.seconds).batchComplete shouldBe true
    backend.sent.map(_.params("action")) shouldBe Vector("purge", "query")
    write.isCompleted shouldBe false
    time.wake()
    Await.result(write, 5.seconds).batchComplete shouldBe true
    backend.sent.map(_.params("action")) shouldBe Vector("purge", "query", "purge")
    backend.assertExhausted()
  }

  it should "space two paced writes by writeInterval and never send them at once" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(wStep, wStep)
    val backend = new Held(scripted)
    val firstAnswer = backend.hold(1)
    val time = new GatedTime
    val pipeline = new Pipeline(TestWiki.config, backend, time)
    val first = pipeline.run(w)
    backend.nextSend() shouldBe 1
    val second = pipeline.run(w)
    firstAnswer.success(())
    Await.result(first, 5.seconds).batchComplete shouldBe true
    time.nextSleep() shouldBe 10.seconds
    (scripted.sent.size, second.isCompleted) shouldBe (1, false)
    time.wake()
    Await.result(second, 5.seconds).batchComplete shouldBe true
    backend.nextSend() shouldBe 2
    scripted.assertExhausted()
  }

  it should "release the write permit when the pacing wait fails, leaving the last write as is" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(wStep, wStep)
    val time = new GatedTime
    val pipeline = new Pipeline(TestWiki.config, backend, time)
    Await.result(pipeline.run(w), 5.seconds).batchComplete shouldBe true
    val cancelled = pipeline.run(w)
    time.nextSleep() shouldBe 10.seconds
    time.failSleep(new IllegalStateException("cancelled"))
    intercept[IllegalStateException](Await.result(cancelled, 5.seconds))
    val next = pipeline.run(w)
    time.nextSleep() shouldBe 10.seconds
    time.wake()
    Await.result(next, 5.seconds).batchComplete shouldBe true
    backend.sent should have size 2
    backend.assertExhausted()
  }

  it should "count a failed paced write as the last write" in {
    val (pipeline, backend, time) =
      fixture(Step.api("action" -> "purge", "titles" -> "A")(Reply.status(503)), wStep)()
    intercept[HttpError](pipeline.run(w)).status shouldBe 503
    pipeline.run(w).batchComplete shouldBe true
    time.slept shouldBe Vector(10.seconds)
    backend.assertExhausted()
  }

  it should "not space unpaced writes, and space the next paced one from the last paced one" in {
    val (pipeline, backend, time) = fixture(wStep, wStep, wStep, wStep)()
    pipeline.run(w)
    pipeline.run(w, Pacing.Unpaced)
    pipeline.run(w, Pacing.Unpaced)
    pipeline.run(w)
    time.slept shouldBe Vector(10.seconds)
    backend.assertExhausted()
  }

  it should "not promise a non-write for login, clientlogin and logout" in {
    Pipeline.SessionActions.foreach { a =>
      val (pipeline, backend, _) = fixture(Step.api("action" -> a)(ok))()
      pipeline.run(ApiRequest(a, post = true))
      val sent = backend.sent.head
      sent.method shouldBe "POST"
      sent.headers.get("promise-non-write-api-action") shouldBe None
      backend.assertExhausted()
    }
  }

  it should "send the token last: after the fixed parameters in a form, after the file part" in {
    val token = "t+\\"
    val file = FilePart("file", "Example.png", "image/png", Array[Byte](1, 2))
    val edit = ApiRequest(
      "edit",
      Vector("token" -> Single(token), "title" -> Single("A")),
      write = true,
      token = Some("csrf")
    )
    val upload = ApiRequest(
      "upload",
      Vector("token" -> Single(token), "filename" -> Single("Example.png")),
      files = Vector(file),
      write = true,
      token = Some("csrf")
    )
    val scripted = ScriptedBackend.sync(
      Step.api("action" -> "edit", "title" -> "A", "token" -> token, "maxlag" -> "5")(ok),
      Step
        .api("action" -> "upload", "filename" -> "Example.png", "token" -> token, "maxlag" -> "5")(
          ok
        )
    )
    val backend = new Capturing(scripted)
    val pipeline =
      new Pipeline(TestWiki.config.copy(maxLag = Some(5)), backend, VirtualTime[Identity])
    pipeline.run(edit)
    pipeline.run(upload)
    val fixed = Vector("format", "formatversion", "errorformat", "maxlag")
    backend.requests(0).body match
      case sttp.client4.StringBody(body, _, _) =>
        body
          .split('&')
          .toVector
          .map(p =>
            URLDecoder.decode(p.takeWhile(_ != '='), "UTF-8")
          ) shouldBe ("action" +: "title" +: fixed :+ "token")
      case other => fail(s"not a form body: $other")
    backend.requests(1).body match
      case sttp.client4.BasicMultipartBody(parts) =>
        parts.map(_.name).toVector shouldBe ("action" +: "filename" +: fixed) ++ Vector(
          "file",
          "token"
        )
      case other => fail(s"not a multipart body: $other")
    scripted.assertExhausted()
  }

  "logDryRun" should "be the default and not throw" in {
    val config = WikiConfig.forHost("example.org")
    config.onDryRun shouldBe theSameInstanceAs(WikiConfig.logDryRun)
    config.onDryRun(w)
  }

  "dryRunNotice" should "name the action and the parameter names, never a value" in {
    val request = ApiRequest(
      "edit",
      Vector(
        "title" -> Single("Secret_Title_42"),
        "text" -> Single("not-a-real-password"),
        "token" -> Single("csrf-1+\\")
      ),
      files = Vector(FilePart("file", "Secret_File.png", "image/png", Array[Byte](1))),
      write = true,
      token = Some("csrf")
    )
    val notice = WikiConfig.dryRunNotice(request)
    notice should (include("edit") and include("title") and include("text") and include("token"))
    notice should include("file")
    Seq("Secret_Title_42", "not-a-real-password", "csrf-1", "Secret_File").foreach(
      notice should not include _
    )
  }

  it should "wait only for the remainder of writeInterval since the previous write" in {
    val (pipeline, backend, time) = fixture(
      Step.api("action" -> "purge")(ok),
      qStep(Reply.status(429, "", Seq("Retry-After" -> "7"))),
      qStep(ok),
      Step.api("action" -> "purge")(ok),
      Step.api("action" -> "purge")(ok)
    )()
    val purge = ApiRequest("purge", write = true)
    pipeline.run(purge)
    pipeline.run(q)
    pipeline.run(purge)
    pipeline.run(purge)
    time.slept shouldBe Vector(7.seconds, 3.seconds, 10.seconds)
    backend.assertExhausted()
  }

  it should "release the write slot when its body throws and record no write for it" in {
    val (pipeline, backend, time) = fixture(
      Step.api("action" -> "purge")(ok),
      Step.api("action" -> "purge")(ok)
    )()
    val purge = ApiRequest("purge", write = true)
    pipeline.run(purge)
    intercept[IllegalStateException](
      pipeline.withWriteSlot(_ => throw new IllegalStateException("body failed"))
    )
    // The slot waited out the interval after the real write; it sent nothing, so the next paced
    // write waits for nothing more: one interval since the last real write, not two.
    time.slept shouldBe Vector(10.seconds)
    pipeline.run(purge)
    time.slept shouldBe Vector(10.seconds)
    backend.assertExhausted()
  }

  it should "fail a write answered with a body that is not JSON at once" in {
    val (pipeline, backend, time) = fixture(Step.api("action" -> "purge")(Reply.json("<html>")))()
    intercept[DecodeError](pipeline.run(ApiRequest("purge", write = true)))
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "send a single title with a pipe as one U+001F value, by GET and by form POST" in {
    val request = Revisions
      .history(PageTitle("A|B"), Revisions.ids)
      .request
    val step = Step.api(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> "ids",
      "rvlimit" -> "max",
      "titles" -> "\u001fA|B"
    )(ok)
    val (pipeline, backend, _) = fixture(step, step)()
    pipeline.run(request)
    pipeline.run(request.copy(post = true))
    backend.sent.map(_.method) shouldBe Vector("GET", "POST")
    backend.sent.map(_.params("titles")) shouldBe Vector("\u001fA|B", "\u001fA|B")
    backend.assertExhausted()
  }

  "retryDelay" should "retry only what the rules name, and never an Error such as a mismatch" in {
    val policy = RetryPolicy()
    val dbError = ApiError("internal_api_error_DBQueryError", "")
    val connect = new SttpClientException.ConnectException(
      sttp.client4.basicRequest.get(TestWiki.config.endpoint),
      new ConnectException("refused")
    )
    Pipeline.retryDelay(policy, false, dbError, None, 1) shouldBe Some(5.seconds)
    Pipeline.retryDelay(policy, true, dbError, None, 1) shouldBe None
    Pipeline.retryDelay(policy, true, HttpError(503, None, ""), None, 1) shouldBe None
    Pipeline.retryDelay(policy, true, connect, None, 2) shouldBe Some(10.seconds)
    Pipeline.retryDelay(policy, false, HttpError(429, None, ""), Some(600.seconds), 1) shouldBe
      Some(120.seconds)
    Pipeline.retryDelay(policy, false, new ScriptMismatch("x"), None, 1) shouldBe None

    val (pipeline, backend, time) = fixture(Step.api("action" -> "other")(ok))()
    intercept[ScriptMismatch](pipeline.run(q))
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "retry a write only after a genuine failure to connect, judged by the cause" in {
    val policy = RetryPolicy()
    val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
    def connect(cause: Exception) = new SttpClientException.ConnectException(request, cause)
    Pipeline.retryDelay(
      policy,
      true,
      connect(new ProtocolException("bad")),
      None,
      1
    ) shouldBe
      None
    Pipeline.retryDelay(policy, true, connect(new ConnectException("x")), None, 1) shouldBe
      Some(5.seconds)
    Seq(
      new UnknownHostException("x"),
      new NoRouteToHostException("x"),
      new PortUnreachableException("x")
    ).foreach(cause =>
      Pipeline.retryDelay(policy, true, connect(cause), None, 1) shouldBe Some(5.seconds)
    )
    val connectTimeout = new SttpClientException.TimeoutException(
      request,
      new HttpConnectTimeoutException("x")
    )
    Pipeline.retryDelay(policy, true, connectTimeout, None, 1) shouldBe Some(5.seconds)
    val readTimeout =
      new SttpClientException.TimeoutException(request, new HttpTimeoutException("x"))
    Pipeline.retryDelay(policy, true, readTimeout, None, 1) shouldBe None
  }

  it should "not retry a read whose request cannot be built" in {
    val policy = RetryPolicy()
    val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
    Seq(new URISyntaxException("x", "bad"), new MalformedURLException("x"))
      .foreach { cause =>
        val e = new SttpClientException.ConnectException(request, cause)
        Pipeline.retryDelay(policy, false, e, None, 1) shouldBe None
      }
  }

  it should "never retry a failure that an interrupt caused" in {
    val policy = RetryPolicy()
    val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
    def read(cause: Exception) = new SttpClientException.ReadException(request, cause)
    Pipeline.retryDelay(policy, false, new InterruptedException, None, 1) shouldBe None
    // an interrupt nested deeper in the cause chain counts too
    Pipeline.retryDelay(
      policy,
      false,
      read(new IOException(new IOException(new InterruptedException))),
      None,
      1
    ) shouldBe None
    Pipeline.retryDelay(
      policy,
      false,
      read(new ClosedByInterruptException),
      None,
      1
    ) shouldBe None
    // an InterruptedIOException is also how OkHttp reports its call timeout, and how a socket
    // timeout is typed: on its own it stays retryable (an interrupted read keeps the thread's flag
    // set, which the retry loop checks)
    Pipeline.retryDelay(policy, false, read(new SocketTimeoutException), None, 1) shouldBe
      Some(5.seconds)
    Pipeline.retryDelay(
      policy,
      false,
      read(new InterruptedIOException("timeout")),
      None,
      1
    ) shouldBe Some(5.seconds)
  }

  "the interrupt check" should "end on a cause chain that loops" in {
    // Throwable refuses itself as its cause, but two failures can name each other. The check runs
    // on another thread, so a loop it never leaves fails this case instead of hanging the suite.
    def looped(inner: Throwable): Throwable =
      val outer = new IOException("outer")
      val middle = new IOException("middle", inner)
      outer.initCause(middle)
      inner.initCause(outer)
      outer
    def check(failure: Throwable): Boolean =
      Await.result(Future(Pipeline.interrupted(failure))(using ExecutionContext.global), 5.seconds)
    check(looped(new IOException("inner"))) shouldBe false
    check(looped(new InterruptedException)) shouldBe true
  }

  it should "not retry a read while the thread is interrupted, and rethrow the failure as it is" in {
    val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
    val closed = new SttpClientException.ReadException(
      request,
      new SocketException("Closed by interrupt")
    )
    val backend = ScriptedBackend.sync(qStep(Reply.fail(closed)), qStep(ok))
    // as a virtual thread's socket read does: the read fails and the interrupt flag stays set
    val interrupting = new Backend[Identity]:
      val monad: MonadError[Identity] = backend.monad
      def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
        if backend.sent.isEmpty then Thread.currentThread().interrupt()
        backend.send(request)
      def close(): Unit = ()
    val time = VirtualTime[Identity]
    val pipeline = new Pipeline(TestWiki.config, interrupting, time)
    val thrown =
      try intercept[SttpClientException.ReadException](pipeline.run(q))
      finally Thread.interrupted() // clears the flag for the next test
    // the script rebuilds the exception around the request it was sent; the cause is the one given
    thrown.getCause should be theSameInstanceAs closed.getCause
    // the second step stays unsent: no retry
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "read the thread's interrupt flag only on a runtime that cancels by interrupt" in {
    // A Future's callbacks run on pool threads, so a flag left set there says nothing about the
    // call: its read is retried as any other failed read.
    given ExecutionContext = ExecutionContext.parasitic
    ApiRuntime.identityRuntime.cancelsByInterrupt shouldBe true
    ApiRuntime.futureRuntime.cancelsByInterrupt shouldBe false
    VirtualTime[Identity].cancelsByInterrupt shouldBe true
    val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
    val closed = new SttpClientException.ReadException(
      request,
      new SocketException("Connection reset")
    )
    val backend = ScriptedBackend.future(qStep(Reply.fail(closed)), qStep(ok))
    val flagging = new Backend[Future]:
      val monad: MonadError[Future] = backend.monad
      def send[T](request: GenericRequest[T, Any & Effect[Future]]): Future[Response[T]] =
        if backend.sent.isEmpty then Thread.currentThread().interrupt()
        backend.send(request)
      def close(): Future[Unit] = Future.unit
    val time = VirtualTime[Future]
    val pipeline = new Pipeline(TestWiki.config, flagging, time)
    try Await.result(pipeline.run(q), 5.seconds)
    finally Thread.interrupted()
    Await.result(time.slept, 5.seconds) shouldBe Vector(5.seconds)
    backend.assertExhausted()
  }

  "retryNotice" should "write a wait of part of a second with its fraction" in {
    val error = HttpError(429, None, "slow")
    Pipeline.retryNotice("query", error, 1500.millis, 1, 10) should include("retrying in 1.5 s")
    Pipeline.retryNotice("query", error, 1001.millis, 1, 10) should include("retrying in 1.001 s")
  }

  it should "name the action, the reason, the wait and the attempt, and no value" in {
    val secret = "Secret_Title_42"
    val request = sttp.client4.basicRequest.get(
      sttp.model.Uri.unsafeParse(s"https://example.org/w/api.php?titles=$secret&token=$secret")
    )
    val connect =
      new SttpClientException.ConnectException(request, new ConnectException(secret))
    val http = Pipeline.retryNotice("query", HttpError(429, None, secret), 5.seconds, 1, 10)
    val api =
      Pipeline.retryNotice(
        "edit",
        ApiError("ratelimited", s"slow down $secret"),
        120.seconds,
        7,
        10
      )
    val transport = Pipeline.retryNotice("query", connect, 10.seconds, 2, 10)
    http should (include("query") and include("429") and include("5 s") and include("1 of 10"))
    api should (include("edit") and include("ratelimited") and include("120 s") and include(
      "7 of 10"
    ))
    transport should (include("ConnectException") and include("10 s") and include("2 of 10"))
    Seq(http, api, transport).foreach(_ should not include secret)
  }

  "run" should "fail a write at once on a 503" in {
    val (pipeline, backend, time) = fixture(Step.api("action" -> "purge")(Reply.status(503)))()
    intercept[HttpError](pipeline.run(ApiRequest("purge", write = true))).status shouldBe 503
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "resend a write after a failure to connect" in {
    val refused = new SttpClientException.ConnectException(
      sttp.client4.basicRequest.get(TestWiki.config.endpoint),
      new ConnectException("refused")
    )
    val (pipeline, backend, time) = fixture(
      Step.api("action" -> "purge")(Reply.fail(refused)),
      Step.api("action" -> "purge")(ok)
    )()
    pipeline.run(ApiRequest("purge", write = true)).batchComplete shouldBe true
    backend.sent should have size 2
    time.slept shouldBe Vector(5.seconds)
  }
