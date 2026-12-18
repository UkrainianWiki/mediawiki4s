package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

import scala.jdk.CollectionConverters.*

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.*
import sttp.client4.wrappers.DelegateBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.testkit.Reply
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend
import ua.org.wikimedia.mediawiki4s.testkit.Step
import ua.org.wikimedia.mediawiki4s.testkit.TestSession
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki
import ua.org.wikimedia.mediawiki4s.testkit.VirtualTime

class TraceBackendSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private given time: VirtualTime[Identity] =
    VirtualTime[Identity](using ApiRuntime.identityRuntime)

  private val homeFolder = Files.createTempDirectory("mwx-trace-home")

  override def afterAll(): Unit = TempFolders.delete(homeFolder)

  private val endpoint = "https://example.org/w/api.php"

  /** The lines a trace writes. */
  private final class Lines:
    private val lines = ConcurrentLinkedQueue[String]()
    def add(line: String): Unit = lines.add(line): Unit
    def all: Vector[String] = lines.asScala.toVector
    def text: String = all.mkString("\n")

  /** A clock the test moves. */
  private final class Clock:
    private val now = AtomicLong(0)
    def advance(millis: Long): Unit = now.addAndGet(millis): Unit
    def apply(): Long = now.get

  /** A backend that moves `clock` by `millis` while it sends. */
  private final class Slow(delegate: Backend[Identity], clock: Clock, millis: Long)
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      clock.advance(millis)
      delegate.send(request)

  private def traced(
      delegate: Backend[Identity],
      level: TraceLevel,
      clock: Clock
  ): (TraceBackend, Lines) =
    val lines = Lines()
    (TraceBackend(delegate, level, Facts.default, lines.add, () => clock()), lines)

  private val ok = """{"batchcomplete":true,"query":{"general":{"sitename":"ExampleWiki"}}}"""

  "TraceBackend" should "show a GET's endpoint without its query, its parameters and its status" in {
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "query", "meta" -> "siteinfo")(Reply.json(ok))
    )
    val (trace, lines) = traced(Slow(scripted, clock, 412), TraceLevel.Exchanges, clock)
    trace
      .send(basicRequest.get(uri"$endpoint?action=query&meta=siteinfo").response(asStringAlways))
      .body shouldBe ok
    scripted.assertExhausted()
    lines.all shouldBe Vector(
      s"→ GET $endpoint action=query meta=siteinfo",
      "← 200 in 412 ms"
    )
  }

  it should "never show a cookie, a Set-Cookie or an Authorization header" in {
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "query")(
        Reply.status(200, ok, Seq("Set-Cookie" -> "examplewiki_session=c00kie-back"))
      )
    )
    val (trace, lines) = traced(scripted, TraceLevel.Bodies, clock)
    trace.send(
      basicRequest
        .get(uri"$endpoint?action=query")
        .header("Cookie", "examplewiki_session=c00kie-out")
        .header("Authorization", "Bearer b3arer")
        .response(asStringAlways)
    ): Unit
    scripted.assertExhausted()
    lines.text should not include "c00kie"
    lines.text should not include "b3arer"
    lines.text should not include "examplewiki_session"
    lines.text.toLowerCase should not include "cookie"
    lines.text.toLowerCase should not include "authorization"
  }

  it should "hide the secrets of a GET's query and of a form body" in {
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "query", "lgpassword" -> "s3cret")(Reply.json(ok)),
      Step.exact("action" -> "login", "lgname" -> "ExampleBot", "lgpassword" -> "s3cret")(
        Reply.json(ok)
      )
    )
    val (trace, lines) = traced(scripted, TraceLevel.Exchanges, clock)
    trace.send(
      basicRequest.get(uri"$endpoint?action=query&lgpassword=s3cret").response(asStringAlways)
    ): Unit
    trace.send(
      basicRequest
        .body(Seq("action" -> "login", "lgname" -> "ExampleBot", "lgpassword" -> "s3cret"), "utf-8")
        .post(uri"$endpoint")
        .response(asStringAlways)
    ): Unit
    scripted.assertExhausted()
    lines.all shouldBe Vector(
      s"→ GET $endpoint action=query lgpassword=<redacted>",
      "← 200 in 0 ms",
      s"→ POST $endpoint action=login lgname=ExampleBot lgpassword=<redacted>",
      "← 200 in 0 ms"
    )
  }

  it should "show a multipart part's text through the redaction and a file part's size only" in {
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact(
        "action" -> "upload",
        "filename" -> "Example.png",
        "comment" -> ("c" * 90),
        "token" -> "t0ken"
      )(Reply.json(ok))
    )
    val (trace, lines) = traced(scripted, TraceLevel.Exchanges, clock)
    trace.send(
      basicRequest
        .multipartBody(
          multipart("action", "upload"),
          multipart("filename", "Example.png"),
          multipart("comment", "c" * 90),
          multipart("file", Array[Byte](1, 2, 3)).fileName("Example.png").contentType("image/png"),
          multipart("token", "t0ken")
        )
        .post(uri"$endpoint")
        .response(asStringAlways)
    ): Unit
    scripted.assertExhausted()
    lines.all.head shouldBe
      s"→ POST $endpoint action=upload filename=Example.png comment=${"c" * 60}…(90 chars) " +
      "file=(3 bytes) token=<redacted>"
  }

  it should "show a file part read from a stream as a stream, its size unknown" in {
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "upload", "filename" -> "Example.png")(Reply.json(ok))
    )
    val (trace, lines) = traced(scripted, TraceLevel.Exchanges, clock)
    trace.send(
      basicRequest
        .multipartBody(
          multipart("action", "upload"),
          multipart("filename", "Example.png"),
          multipart("file", ByteArrayInputStream(Array[Byte](1, 2, 3)))
            .fileName("Example.png")
        )
        .post(uri"$endpoint")
        .response(asStringAlways)
    ): Unit
    lines.all.head shouldBe s"→ POST $endpoint action=upload filename=Example.png file=(a stream)"
  }

  it should "count the warnings of a JSON answer" in {
    val warned =
      """{"warnings":[{"code":"a","module":"main","text":"x"},""" +
        """{"code":"b","module":"main","text":"y"}],"batchcomplete":true}"""
    val single = """{"warnings":[{"code":"a","module":"main","text":"x"}]}"""
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "query")(Reply.json(warned)),
      Step.exact("action" -> "query")(Reply.json(single))
    )
    val (trace, lines) = traced(scripted, TraceLevel.Exchanges, clock)
    trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways)): Unit
    trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways)): Unit
    lines.all.filter(_.startsWith("←")) shouldBe
      Vector("← 200 in 0 ms, 2 warnings", "← 200 in 0 ms, 1 warning")
  }

  it should "print a body pretty, every value under a secret-named key hidden, at any depth" in {
    val body =
      """{"batchcomplete":true,"query":{"tokens":{"logintoken":"l0gin+\\","csrftoken":"c5rf"}},""" +
        """"list":[{"lgpassword":"p4ss","title":"A"}],"passwords":{"note":["n0te"]}}"""
    val clock = Clock()
    val scripted = ScriptedBackend.sync(Step.exact("action" -> "query")(Reply.json(body)))
    val (trace, lines) = traced(scripted, TraceLevel.Bodies, clock)
    trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways)): Unit
    lines.text should include("\"logintoken\": \"<redacted>\"")
    lines.text should include("\"csrftoken\": \"<redacted>\"")
    lines.text should include("\"lgpassword\": \"<redacted>\"")
    lines.text should include("\"title\": \"A\"")
    lines.text should not include "l0gin"
    lines.text should not include "c5rf"
    lines.text should not include "p4ss"
    lines.text should not include "n0te"
  }

  it should "print the description of an input and a token's type, not a token" in {
    val body =
      """{"password":{"type":"password","label":"Your password","value":"p4ss"},""" +
        """"tokentype":"csrf"}"""
    val clock = Clock()
    val scripted = ScriptedBackend.sync(Step.exact("action" -> "query")(Reply.json(body)))
    val (trace, lines) = traced(scripted, TraceLevel.Bodies, clock)
    trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways)): Unit
    lines.text should include("\"label\": \"Your password\"")
    lines.text should include("\"tokentype\": \"csrf\"")
    lines.text should not include "p4ss"
  }

  it should "print only the length and type of a body that is not JSON" in {
    val page = "<html><body>error s3cret</body></html>"
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "query")(
        Reply.status(502, page, Seq("Content-Type" -> "text/html; charset=utf-8"))
      )
    )
    val (trace, lines) = traced(scripted, TraceLevel.Bodies, clock)
    trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways)): Unit
    lines.all shouldBe Vector(
      s"→ GET $endpoint action=query",
      "← 502 in 0 ms",
      s"(${page.length} chars of text/html)"
    )
  }

  it should "cut a long body at 65,536 characters" in {
    val body = ujson.write(ujson.Obj("text" -> ("z" * 70000)))
    val clock = Clock()
    val scripted = ScriptedBackend.sync(Step.exact("action" -> "query")(Reply.json(body)))
    val (trace, lines) = traced(scripted, TraceLevel.Bodies, clock)
    trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways)): Unit
    val pretty = ujson.write(ujson.read(body), indent = 2)
    lines.all.drop(2) shouldBe Vector(pretty.take(65536), s"…(${pretty.length} chars)")
  }

  it should "say a failed exchange by its class only, and pass the failure on" in {
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "query")(Reply.fail(IOException(s"reset by $endpoint?s3cret")))
    )
    val (trace, lines) = traced(scripted, TraceLevel.Exchanges, clock)
    an[Exception] should be thrownBy
      trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways))
    lines.all.last should startWith("← failed in 0 ms: ")
    lines.text should not include "s3cret"
  }

  it should "name a failure of an anonymous class by its full name" in {
    val clock = Clock()
    val failure = new IllegalStateException("broken") {}
    val scripted = ScriptedBackend.sync(Step.exact("action" -> "query")(Reply.fail(failure)))
    val (trace, lines) = traced(scripted, TraceLevel.Exchanges, clock)
    an[Exception] should be thrownBy
      trace.send(basicRequest.get(uri"$endpoint?action=query").response(asStringAlways))
    lines.all.last shouldBe s"← failed in 0 ms: ${failure.getClass.getName}"
  }

  it should "show each retry as its own exchange, with the wait before it" in {
    val maxlag =
      """{"errors":[{"code":"maxlag","text":"Waiting for db.example.org: 6 seconds lagged.",""" +
        """"data":{"host":"db.example.org","lag":6,"type":"db"},"module":"main"}]}"""
    val step = (reply: Reply) => Step.api("action" -> "query", "meta" -> "siteinfo")(reply)
    val scripted = ScriptedBackend.sync(
      step(Reply.status(200, maxlag, Seq("Retry-After" -> "2"))),
      step(Reply.json(ok))
    )
    val lines = Lines()
    val trace = TraceBackend(
      scripted,
      TraceLevel.Exchanges,
      Facts.default,
      lines.add,
      () => time.monotonic.toMillis
    )
    val wiki = Wiki[Identity](TestWiki.config, trace)
    wiki.request(ApiRequest("query", "meta" -> ParamValue.Single("siteinfo"))): Unit
    scripted.assertExhausted()
    lines.all.map(_.take(1)) shouldBe Vector("→", "←", "…", "→", "←")
    lines.all(2) shouldBe "… waited 5000 ms"
  }

  it should "say no wait of 500 ms or less" in {
    val clock = Clock()
    val scripted = ScriptedBackend.sync(
      Step.exact("action" -> "query")(Reply.json(ok)),
      Step.exact("action" -> "query")(Reply.json(ok)),
      Step.exact("action" -> "query")(Reply.json(ok))
    )
    val (trace, lines) = traced(scripted, TraceLevel.Exchanges, clock)
    val request = basicRequest.get(uri"$endpoint?action=query").response(asStringAlways)
    trace.send(request): Unit
    clock.advance(500)
    trace.send(request): Unit
    clock.advance(501)
    trace.send(request): Unit
    lines.all.filter(_.startsWith("…")) shouldBe Vector("… waited 501 ms")
  }

  private val withCredentials = Map(
    "MWX_WIKI" -> "example.org",
    "MEDIAWIKI4S_USER_AGENT" -> TestWiki.userAgent.value,
    "HOME" -> homeFolder.toString,
    "MEDIAWIKI4S_BOT_USER" -> TestSession.BotUser,
    "MEDIAWIKI4S_BOT_PASSWORD" -> TestSession.Password
  )

  private val edited =
    """{"edit":{"result":"Success","pageid":1,"title":"Sandbox","newrevid":2}}"""

  private val longText = "x" * 200

  private def runEdit(trace: String): (ExitStatus, Vector[String], ScriptedBackend[Identity]) =
    val scripted = ScriptedBackend.sync(
      (TestSession.login() ++ Seq(
        TestSession.csrf(),
        Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> longText, "maxlag" -> "5")(
          Reply.json(edited)
        )
      ))*
    )
    val io = RecordingIo()
    val args = Vector("edit", "title=Sandbox", s"text=$longText", "--confirm", trace)
    val status = Run.line(args, withCredentials, io, scripted, Facts.default, StopSignal())
    (status, io.errText, scripted)

  private def noSecret(text: String): Unit =
    text should not include TestSession.Password
    text should not include TestSession.LoginToken
    text should not include TestSession.CsrfToken
    text should not include "examplewiki_session"
    text should not include longText

  "--trace" should "trace a login and a confirmed edit, every secret hidden" in {
    val (status, err, scripted) = runEdit("--trace")
    scripted.assertExhausted()
    status shouldBe ExitStatus.Ok
    err.count(_.startsWith("→ ")) shouldBe 5
    err.count(_ == "← 200 in 0 ms") shouldBe 5
    val text = err.mkString("\n")
    noSecret(text)
    text should include("lgpassword=<redacted>")
    text should include("lgtoken=<redacted>")
    val edit = err.find(_.contains("action=edit")).get
    edit should startWith(s"→ POST $endpoint ")
    edit should include(s"text=${"x" * 60}…(200 chars)")
    edit should endWith("token=<redacted>")
  }

  it should "with bodies, print the answers with their tokens hidden" in {
    val (status, err, scripted) = runEdit("--trace=bodies")
    scripted.assertExhausted()
    status shouldBe ExitStatus.Ok
    val text = err.mkString("\n")
    noSecret(text)
    text should include("\"logintoken\": \"<redacted>\"")
    text should include("\"csrftoken\": \"<redacted>\"")
    text should include("\"newrevid\": 2")
  }

  it should "trace nothing without the option" in {
    val (status, err, _) = runEdit("--confirm")
    status shouldBe ExitStatus.Ok
    err shouldBe empty
  }
