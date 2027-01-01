package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger

import scala.jdk.CollectionConverters.*

import org.scalatest.BeforeAndAfterAll
import org.scalatest.concurrent.Signaler
import org.scalatest.concurrent.ThreadSignaler
import org.scalatest.concurrent.TimeLimits
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.Seconds
import org.scalatest.time.Span
import sttp.capabilities.Effect
import sttp.client4.Backend
import sttp.client4.GenericRequest
import sttp.client4.Response
import sttp.client4.wrappers.DelegateBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.WikiMark
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.testkit.Reply
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend
import ua.org.wikimedia.mediawiki4s.testkit.Step
import ua.org.wikimedia.mediawiki4s.testkit.TestSession
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki
import ua.org.wikimedia.mediawiki4s.testkit.VirtualTime
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class RunSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  // The retries' waits pass on a virtual clock.
  private given ApiRuntime[Identity] = VirtualTime[Identity]

  /** The attempts of the default retry policy. */
  private val Attempts = 10

  /** A backend that calls `seen` before each request it passes on. */
  private final class Probe(delegate: Backend[Identity], seen: () => Unit)
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      seen()
      delegate.send(request)

  private val homeFolder = Files.createTempDirectory("mwx-run-home")
  private val home = homeFolder.toString

  override def afterAll(): Unit = TempFolders.delete(homeFolder)

  /** A neutral environment: the wiki, a User-Agent with a contact, an empty home. */
  private val anonymous = Map(
    "MWX_WIKI" -> "example.org",
    "MEDIAWIKI4S_USER_AGENT" -> TestWiki.userAgent.value,
    "HOME" -> home
  )

  private val withCredentials = anonymous ++ Map(
    "MEDIAWIKI4S_BOT_USER" -> TestSession.BotUser,
    "MEDIAWIKI4S_BOT_PASSWORD" -> TestSession.Password
  )

  private val allPages =
    """{"batchcomplete":true,"query":{"allpages":[{"pageid":1,"ns":0,"title":"A"}]}}"""

  private val edited =
    """{"edit":{"result":"Success","pageid":1,"title":"Sandbox","newrevid":2}}"""

  private def readStep(reply: Reply): Step =
    Step.api("action" -> "query", "list" -> "allpages", "maxlag" -> "5")(reply)

  private def editStep(reply: Reply): Step =
    Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "hello", "maxlag" -> "5")(reply)

  private final case class Ran(status: ExitStatus, io: RecordingIo)

  private def run(env: Map[String, String], backend: Backend[Identity], args: String*): Ran =
    runWith(env, backend, StopSignal(), Vector.empty, args*)

  private def runWith(
      env: Map[String, String],
      backend: Backend[Identity],
      stop: StopSignal,
      input: Vector[String],
      args: String*
  ): Ran =
    val io = RecordingIo(input)
    Ran(Run.line(args.toVector, env, io, backend, Facts.default, stop), io)

  "Run" should "send a read without credentials as it is and print its list's items as rows" in {
    val backend = ScriptedBackend.sync(readStep(Reply.json(allPages)))
    val ran = run(anonymous, backend, "query", "list=allpages")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe Vector("""{"pageid":1,"ns":0,"title":"A"}""")
    ran.io.errText shouldBe Vector("1 row")
  }

  it should "move a maxlag word into the configuration" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "allpages", "maxlag" -> "1")(Reply.json(allPages))
    )
    run(anonymous, backend, "query", "list=allpages", "maxlag=1").status shouldBe ExitStatus.Ok
    backend.assertExhausted()
  }

  it should "refuse a maxlag that is not a whole number, showing no other value" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous, backend, "query", "list=allpages", "apfrom=Zq9", "maxlag=soon")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText shouldBe Vector("mwx: maxlag takes a whole number of seconds")
    backend.sent shouldBe empty
  }

  it should "take a replay's maxlag into the configuration and name what it left out" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "allpages", "maxlag" -> "2")(Reply.json(allPages))
    )
    val ran = run(
      anonymous,
      backend,
      "request",
      "action=query&list=allpages&maxlag=2&format=json&assert=user"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText shouldBe Vector("left out, set by the library: format, assert", "1 row")
  }

  it should "read the replay's query string from stdin" in {
    val backend = ScriptedBackend.sync(readStep(Reply.json(allPages)))
    val ran = runWith(
      anonymous,
      backend,
      StopSignal(),
      Vector("", "action=query&list=allpages  ", ""),
      "request",
      "-"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
  }

  private val twoPages =
    """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"A"},""" +
      """{"pageid":2,"ns":0,"title":"B"}]}}"""

  private def infoStep(titles: String)(reply: Reply): Step =
    Step.api("action" -> "query", "prop" -> "info", "titles" -> titles, "maxlag" -> "5")(reply)

  /** The streams of `recorded`, with a stdin that counts the lines it gives. */
  private final class CountedIo(recorded: RecordingIo, lines: Vector[String]) extends Io:
    var taken = 0 // scalafix:ok DisableSyntax.var
    def out(line: String): Unit = recorded.out(line)
    def err(line: String): Unit = recorded.err(line)
    def stdin: Iterator[String] = lines.iterator.map { line =>
      taken += 1
      line
    }
    def terminal: Boolean = false
    def width: Int = Io.DefaultWidth

  it should "read stdin's lines into a placeholder and print the rows" in {
    val backend = ScriptedBackend.sync(infoStep("A|B")(Reply.json(twoPages)))
    val ran = runWith(
      anonymous,
      backend,
      StopSignal(),
      Vector("A", "", "B"),
      "query",
      "prop=info",
      "titles={}"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText should have size 2
    ran.io.errText shouldBe Vector("step 1 (query): 1 request, 2 rows", "2 rows")
  }

  it should "say that a chain stopped at its bound" in {
    val input = (1 to 60).map(i => s"T$i").toVector
    val backend =
      ScriptedBackend.sync(infoStep(input.take(50).mkString("|"))(Reply.json(twoPages)))
    val ran = runWith(anonymous, backend, StopSignal(), input, "query", "prop=info", "titles={}")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText should contain(Run.ChainCut)
  }

  private val twoChanges =
    """{"batchcomplete":true,"query":{"recentchanges":[{"type":"edit","revid":11},""" +
      """{"type":"edit","revid":12}]}}"""

  it should "feed the first step's rows into the second" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "recentchanges", "maxlag" -> "5")(
        Reply.json(twoChanges)
      ),
      Step.api("action" -> "query", "prop" -> "info", "revids" -> "11|12", "maxlag" -> "5")(
        Reply.json(twoPages)
      )
    )
    val ran = run(
      anonymous,
      backend,
      "query",
      "list=recentchanges",
      "--then",
      "query",
      "prop=info",
      "revids={revid}"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText should have size 2
    ran.io.errText shouldBe Vector(
      "step 1 (query): 1 request, 2 rows",
      "step 2 (query): 1 request, 2 rows",
      "2 rows"
    )
  }

  it should "give the first step's help with --help and --then" in {
    val ran =
      run(
        anonymous,
        ScriptedBackend.sync(),
        "--help",
        "query",
        "list=recentchanges",
        "--then",
        "query",
        "prop=info",
        "revids={revid}"
      )
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText.mkString("\n") should include("rcprop")
  }

  private val oneMissing =
    """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"A",""" +
      """"revisions":[{"revid":5}]},{"ns":0,"title":"B","missing":true}]}}"""

  it should "leave out a missing page's row for a bare parameter and count it" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "prop" -> "revisions", "titles" -> "A|B", "maxlag" -> "5")(
        Reply.json(oneMissing)
      ),
      Step.api("action" -> "query", "prop" -> "info", "revids" -> "5", "maxlag" -> "5")(
        Reply.json(twoPages)
      )
    )
    val ran =
      run(
        anonymous,
        backend,
        "query",
        "prop=revisions",
        "titles=A|B",
        "--then",
        "query",
        "prop=info",
        "revids"
      )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText should contain("step 2 (query): 1 request, 2 rows, 1 left out")
  }

  it should "stop at a named field a row lacks, naming the row and the field" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "prop" -> "revisions", "titles" -> "A|B", "maxlag" -> "5")(
        Reply.json(oneMissing)
      )
    )
    val ran = run(
      anonymous,
      backend,
      "query",
      "prop=revisions",
      "titles=A|B",
      "--then",
      "query",
      "prop=info",
      "revids={revisions[].revid}"
    )
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText.mkString should include("step 2: row 2 has no field revisions[].revid")
  }

  it should "refuse a later step without a placeholder" in {
    val ran =
      run(
        anonymous,
        ScriptedBackend.sync(),
        "query",
        "list=recentchanges",
        "--then",
        "query",
        "prop=info",
        "revids=1"
      )
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.mkString should include("step 2 takes nothing from step 1")
  }

  it should "refuse {} in a later step" in {
    val ran =
      run(
        anonymous,
        ScriptedBackend.sync(),
        "query",
        "list=recentchanges",
        "--then",
        "query",
        "prop=info",
        "titles={}"
      )
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.mkString should include("{} takes stdin's lines")
  }

  it should "answer a read run again from the cache, sending nothing" in {
    val folder = homeFolder.resolve("answers").toString
    val args = Vector("--cache", folder, "--cache-age", "1h", "query", "list=allpages", "--trace")
    val first = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "allpages", "maxlag" -> "5")(
        Reply.status(200, allPages, Seq("Content-Type" -> "application/json; charset=utf-8"))
      )
    )
    val sent = run(anonymous, first, args*)
    first.assertExhausted()
    val again = ScriptedBackend.sync()
    val kept = run(anonymous, again, args*)
    withClue(kept.io.errText.mkString("\n"))(kept.status shouldBe ExitStatus.Ok)
    kept.io.outText shouldBe sent.io.outText
    sent.io.errText.exists(_.startsWith("→ ")) shouldBe true
    kept.io.errText.filter(_.startsWith("→ ")) shouldBe empty
    again.assertExhausted()
  }

  it should "refuse a placeholder while stdin is a terminal, sending nothing" in {
    val io = new RecordingIo(Vector.empty, false, Io.DefaultWidth, stdinTerminal = true)
    val status =
      Run.line(
        Vector("query", "prop=info", "titles={}"),
        anonymous,
        io,
        ScriptedBackend.sync(),
        Facts.default,
        StopSignal()
      )
    status shouldBe ExitStatus.Usage
    io.errText.mkString should include("terminal")
  }

  it should "refuse --resume and --print-code with a placeholder" in {
    val backend = ScriptedBackend.sync()
    run(anonymous, backend, "--resume", "abc", "query", "prop=info", "titles={}").status shouldBe
      ExitStatus.Usage
    run(anonymous, backend, "--print-code", "query", "prop=info", "titles={}").status shouldBe
      ExitStatus.Usage
  }

  it should "refuse a write with a placeholder" in {
    val ran = run(anonymous, ScriptedBackend.sync(), "edit", "title={}", "text=hello")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.mkString should include("only reads")
  }

  it should "name a write's value that holds a placeholder, and the escape" in {
    val ran =
      run(anonymous, ScriptedBackend.sync(), "edit", "title=X", "summary=fix {cite}", "text=y")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.mkString should include("summary=fix {cite}")
    ran.io.errText.mkString should include("\\{")
  }

  it should "check a step with a placeholder without reading stdin or sending" in {
    val io = CountedIo(RecordingIo(), Vector("A", "B"))
    val backend = ScriptedBackend.sync()
    val status = Run.line(
      Vector("--check", "query", "prop=info", "titles={}"),
      anonymous,
      io,
      backend,
      Facts.default,
      StopSignal()
    )
    status shouldBe ExitStatus.Ok
    io.taken shouldBe 0
  }

  it should "name the step and its request when a request fails" in {
    val backend = ScriptedBackend.sync(
      infoStep("A|B")(Reply.json("""{"errors":[{"code":"badtitles","text":"bad"}]}"""))
    )
    val ran =
      runWith(anonymous, backend, StopSignal(), Vector("A", "B"), "query", "prop=info", "titles={}")
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText.mkString("\n") should include("in step 1 (query):")
    ran.io.errText.mkString("\n") should include("titles=A|B")
  }

  it should "name a line of stdin that is not JSON for a field" in {
    val ran = runWith(
      anonymous,
      ScriptedBackend.sync(),
      StopSignal(),
      Vector("""{"pageid":1}""", "not json"),
      "query",
      "prop=info",
      "pageids={pageid}"
    )
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText.mkString should include("line 2 of stdin is not a JSON object")
  }

  it should "take a stdin line that is JSON but not an object as a line" in {
    val ran = runWith(
      anonymous,
      ScriptedBackend.sync(),
      StopSignal(),
      Vector("""{"title":"A"}""", "7"),
      "query",
      "prop=info",
      "titles={title}"
    )
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText.mkString should include("line 2 of stdin is not a JSON object")
  }

  it should "trim the spaces around a stdin line" in {
    val backend = ScriptedBackend.sync(infoStep("A")(Reply.json(twoPages)))
    val ran =
      runWith(anonymous, backend, StopSignal(), Vector("  A  "), "query", "prop=info", "titles={}")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
  }

  it should "refuse stdin with more than one query string" in {
    val ran = runWith(
      anonymous,
      ScriptedBackend.sync(),
      StopSignal(),
      Vector("action=query", "action=parse"),
      "request",
      "-"
    )
    ran.status shouldBe ExitStatus.Usage
  }

  it should "refuse a second query on stdin without reading the lines after it" in {
    val pulled = AtomicInteger(0)
    // An open pipe: its lines after the second query would never end.
    val lines = Iterator("action=query", "", "action=parse", "action=edit").map { line =>
      pulled.incrementAndGet()
      line
    }
    val err = ByteArrayOutputStream()
    val status = Run.line(
      Vector("request", "-"),
      anonymous,
      Io.streams(
        PrintStream(ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
        PrintStream(err, true, StandardCharsets.UTF_8),
        lines,
        false,
        Io.DefaultWidth
      ),
      ScriptedBackend.sync(),
      Facts.default,
      StopSignal()
    )
    status shouldBe ExitStatus.Usage
    pulled.get shouldBe 3
    err.toString(StandardCharsets.UTF_8) should include("stdin holds more than one line")
  }

  it should "run a write without --confirm as a dry run: only the login is sent" in {
    // A dry-run write goes straight to the pipeline's dry-run hook (SessionCore.execute): no csrf
    // token is fetched and no assertion added, so the login's three requests are all that is sent.
    val backend = ScriptedBackend.sync(TestSession.login()*)
    val ran = run(withCredentials, backend, "edit", "title=Sandbox", "text=hello")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe empty
    ran.io.errText shouldBe Vector(
      "dry run, not sent: edit title=Sandbox text=hello token=<redacted>"
    )
    ran.io.errText.mkString should not include TestSession.Password
  }

  it should "run a dry-run write without credentials, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous, backend, "edit", "title=Sandbox", "text=hello")
    ran.status shouldBe ExitStatus.Ok
    backend.sent shouldBe empty
  }

  it should "refuse --confirm without credentials before anything is sent" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous, backend, "edit", "title=Sandbox", "text=hello", "--confirm")
    ran.status shouldBe ExitStatus.Usage
    backend.sent shouldBe empty
    ran.io.errText.head should include("--confirm")
  }

  it should "refuse --confirm with --no-login before anything is sent" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      withCredentials,
      backend,
      "edit",
      "title=Sandbox",
      "text=hello",
      "--confirm",
      "--no-login"
    )
    ran.status shouldBe ExitStatus.Usage
    backend.sent shouldBe empty
  }

  it should "send a confirmed write inside a write window, the login outside it" in {
    val windows = ConcurrentLinkedQueue[Boolean]()
    val stop = StopSignal()
    val scripted =
      ScriptedBackend.sync(
        (TestSession.login() ++ Seq(TestSession.csrf(), editStep(Reply.json(edited))))*
      )
    val probe = Probe(scripted, () => windows.add(stop.inWriteWindow): Unit)
    val ran = runWith(
      withCredentials,
      probe,
      stop,
      Vector.empty,
      "edit",
      "title=Sandbox",
      "text=hello",
      "--confirm"
    )
    scripted.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    windows.asScala.toVector shouldBe Vector(false, false, false, true, true)
    ran.io.outText shouldBe Vector(ujson.write(ujson.read(edited)))
    ran.io.errText shouldBe empty
    stop.inWriteWindow shouldBe false
  }

  it should "let a write a first Ctrl-C reaches finish, and report it" in {
    val stop = StopSignal()
    val scripted =
      ScriptedBackend.sync(
        (TestSession.login() ++ Seq(TestSession.csrf(), editStep(Reply.json(edited))))*
      )
    // The press comes as the window's first request goes out: it only requests the stop.
    val pressed = AtomicBoolean(false)
    val probe = Probe(
      scripted,
      () =>
        if stop.inWriteWindow && pressed.compareAndSet(false, true) then
          stop.stopIfWriting() shouldBe true
    )
    val ran = runWith(
      withCredentials,
      probe,
      stop,
      Vector.empty,
      "edit",
      "title=Sandbox",
      "text=hello",
      "--confirm"
    )
    scripted.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    stop.requested shouldBe true
    ran.io.outText shouldBe Vector(ujson.write(ujson.read(edited)))
  }

  it should "print an API error's code and text and exit 1" in {
    val error =
      """{"errors":[{"code":"permissiondenied","text":"You may not.","module":"main"}]}"""
    val backend = ScriptedBackend.sync(readStep(Reply.json(error)))
    val ran = run(anonymous, backend, "query", "list=allpages")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText shouldBe Vector(
      "0 rows",
      "permissiondenied: You may not.",
      "hint: the account lacks a right or level this needs; mwx whoami shows what it has"
    )
    ran.io.outText shouldBe empty
  }

  it should "exit 1 with the result of a refused login" in {
    val token = TestSession.login().head
    val refused = """{"login":{"result":"Failed","reason":"Incorrect password."}}"""
    val backend = ScriptedBackend.sync(
      token,
      Step.api(
        "action" -> "login",
        "lgname" -> TestSession.BotUser,
        "lgpassword" -> TestSession.Password,
        "lgtoken" -> TestSession.LoginToken
      )(Reply.json(refused))
    )
    val ran = run(withCredentials, backend, "query", "list=allpages")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText shouldBe Vector("login failed: Failed: Incorrect password.")
  }

  it should "exit 3 on a transport failure, which a read retries" in {
    val backend = ScriptedBackend.sync(
      Vector.fill(Attempts)(readStep(Reply.fail(IOException("connection reset"))))*
    )
    val ran = run(anonymous, backend, "query", "list=allpages")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Transport
    ran.io.errors shouldBe Vector(
      "0 rows",
      "transport: RetriesExhausted: gave up after 10 attempts; " +
        "the last: ReadException: IOException: connection reset"
    )
  }

  it should "say that the outcome of a write is unknown after a transport failure" in {
    val backend = ScriptedBackend.sync(
      (TestSession.login() ++ Seq(
        TestSession.csrf(),
        editStep(Reply.fail(IOException("connection reset")))
      ))*
    )
    val ran = run(withCredentials, backend, "edit", "title=Sandbox", "text=hello", "--confirm")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Transport
    ran.io.errText shouldBe Vector(
      "transport: ReadException: IOException: connection reset",
      "the outcome of this write is unknown"
    )
  }

  it should "exit 3 when the retries of a server error are exhausted" in {
    val backend = ScriptedBackend.sync(Vector.fill(Attempts)(readStep(Reply.status(503)))*)
    val ran = run(anonymous, backend, "query", "list=allpages")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Transport
    ran.io.errors shouldBe Vector(
      "0 rows",
      "transport: RetriesExhausted: gave up after 10 attempts; the last: HttpError: HTTP 503"
    )
  }

  it should "print the library's notices as single lines of stderr, and restore its logger" in {
    val backend = ScriptedBackend.sync(Vector.fill(Attempts)(readStep(Reply.status(503)))*)
    val logger = Logger.getLogger(WikiConfig.LoggerName)
    val handlers = logger.getHandlers.toVector
    val ran = run(anonymous, backend, "query", "list=allpages")
    ran.io.notices should have size (Attempts - 1).toLong
    ran.io.notices.head shouldBe
      "notice: query: attempt 1 of 10 failed with HTTP 503; retrying in 5 s"
    ran.io.errText.foreach(line => line should not include "\n")
    logger.getHandlers.toVector shouldBe handlers
    logger.getUseParentHandlers shouldBe true
  }

  it should "say that a confirmed write was not sent when its token cannot be fetched" in {
    val backend = ScriptedBackend.sync(
      (TestSession.login() ++
        Vector.fill(Attempts)(TestSession.csrf().copy(reply = Reply.status(503))))*
    )
    val ran = run(withCredentials, backend, "edit", "title=Sandbox", "text=hello", "--confirm")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Transport
    ran.io.errors shouldBe Vector(
      "transport: RetriesExhausted: gave up after 10 attempts; the last: HttpError: HTTP 503",
      Run.NotSent
    )
  }

  it should "say that a confirmed write was not sent when its token's fetch gets an API error" in {
    val refused = """{"errors":[{"code":"examplerefusal","text":"Not now.","module":"main"}]}"""
    val backend = ScriptedBackend.sync(
      (TestSession.login() :+ TestSession.csrf().copy(reply = Reply.json(refused)))*
    )
    val ran = run(withCredentials, backend, "edit", "title=Sandbox", "text=hello", "--confirm")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Failed
    ran.io.errors shouldBe Vector("examplerefusal: Not now.", Run.NotSent)
  }

  it should "refuse a write to a Wikimedia host without an operator contact" in {
    val backend = ScriptedBackend.sync()
    val env = withCredentials - "MEDIAWIKI4S_USER_AGENT"
    val ran = run(
      env,
      backend,
      "--wiki",
      "commons.wikimedia.org",
      "edit",
      "title=Sandbox",
      "text=hello"
    )
    ran.status shouldBe ExitStatus.Usage
    backend.sent shouldBe empty
    ran.io.errText.head should include("MEDIAWIKI4S_USER_AGENT")
  }

  it should "run an action no set knows as a posted write, so a dry run" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous, backend, "request", "action=foo&x=1")
    ran.status shouldBe ExitStatus.Ok
    backend.sent shouldBe empty
    ran.io.errText shouldBe Vector("dry run, not sent: foo x=1")
  }

  it should "run an action the docs lack, given with --unknown, as a dry run that sends nothing" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous, backend, "someaction", "x=1", "--unknown")
    ran.status shouldBe ExitStatus.Ok
    backend.sent shouldBe empty
    ran.io.errText shouldBe Vector("dry run, not sent: someaction x=1")
  }

  it should "name the nearest actions of an action the docs lack under --unknown, still a dry run" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous, backend, "qurey", "x=1", "--unknown")
    ran.status shouldBe ExitStatus.Ok
    backend.sent shouldBe empty
    ran.io.outText shouldBe empty
    ran.io.errText shouldBe Vector(
      "qurey: an action the docs lack; nearest: query",
      "dry run, not sent: qurey x=1"
    )
  }

  it should "give the help of an action the docs lack under --unknown, exit 0" in {
    Vector(Vector("qurey", "--help", "--unknown"), Vector("help", "qurey", "--unknown")).foreach {
      args =>
        val backend = ScriptedBackend.sync()
        val ran = run(anonymous, backend, args*)
        withClue(args.mkString(" ") + ": ") {
          ran.status shouldBe ExitStatus.Ok
          backend.sent shouldBe empty
          ran.io.outText.head shouldBe "mwx qurey"
          ran.io.outText.mkString(" ") should include("an action the docs lack")
          ran.io.outText.mkString(" ") should include("--confirm")
          ran.io.errText shouldBe Vector("qurey: an action the docs lack; nearest: query")
        }
    }
    val far = run(anonymous, ScriptedBackend.sync(), "someaction", "--help", "--unknown")
    far.status shouldBe ExitStatus.Ok
    far.io.errText shouldBe empty
  }

  it should "print its version on stdout and exit 0, unknown when run from classes" in {
    Vector(Vector("--version"), Vector("query", "list=allpages", "--version")).foreach { line =>
      val backend = ScriptedBackend.sync()
      val ran = run(anonymous, backend, line*)
      withClue(line.mkString(" ")) {
        ran.status shouldBe ExitStatus.Ok
        backend.sent shouldBe empty
        ran.io.outText shouldBe Vector("mwx (version unknown)")
        ran.io.errText shouldBe empty
      }
    }
  }

  it should "give the help of a command of the tool, with or without --unknown" in {
    for
      command <- CommandLine.Commands
      unknown <- Vector(Vector.empty, Vector("--unknown"))
    do
      val backend = ScriptedBackend.sync()
      val ran = run(anonymous, backend, (Vector("help", command) ++ unknown)*)
      withClue(s"help $command ${unknown.mkString}: ") {
        ran.status shouldBe ExitStatus.Ok
        backend.sent shouldBe empty
        ran.io.errText shouldBe empty
        ran.io.outText.head should startWith(s"usage: mwx $command")
        ran.io.outText.mkString(" ") should not include "an action the docs lack"
      }
  }

  it should "say in the help of the command help how to reach the action help" in {
    val ran = run(anonymous, ScriptedBackend.sync(), "help", "help")
    ran.io.outText.mkString(" ") should include("mwx request 'action=help&...'")
    ran.io.outText.mkString(" ") should include("mwx help help modules=main")
  }

  it should "give the parameters of the action help to help help with words" in {
    val ran = run(anonymous, ScriptedBackend.sync(), "help", "help", "modules=main")
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText.head should not startWith "usage:"
    ran.io.outText.mkString("\n") should include("recursivesubmodules")
    // A command that is no action keeps its own help, whatever words follow.
    run(anonymous, ScriptedBackend.sync(), "help", "whoami", "x=1").io.outText.head should
      startWith("usage: mwx whoami")
  }

  it should "keep the help of an action the docs lack a usage error without --unknown" in {
    val ran = run(anonymous, ScriptedBackend.sync(), "help", "qurey")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.head should include("unknown action qurey")
  }

  it should "refuse an action the docs lack without --unknown" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous, backend, "someaction", "x=1")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.head should include("unknown command someaction")
    backend.sent shouldBe empty
  }

  it should "refuse a request without a wiki" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous - "MWX_WIKI", backend, "query", "list=allpages")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText shouldBe Vector("mwx: no wiki: give --wiki or set MWX_WIKI")
    backend.sent shouldBe empty
  }

  it should "refuse an unknown wiki alias" in {
    val ran = run(anonymous, ScriptedBackend.sync(), "--wiki", "nowhere", "query", "list=allpages")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.head should startWith("mwx: unknown wiki alias nowhere; ")
  }

  it should "print the request as code without a wiki" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous - "MWX_WIKI", backend, "query", "list=allpages", "--print-code=raw")
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText.mkString("\n") should include("QueryParams")
    backend.sent shouldBe empty
  }

  it should "print the typed form with --print-code, the raw form with --print-code=raw" in {
    val members = Vector("query", "list=categorymembers", "cmtitle=Category:Physics")
    val backend = ScriptedBackend.sync()
    val typed = run(anonymous - "MWX_WIKI", backend, ("--print-code" +: members)*)
    typed.status shouldBe ExitStatus.Ok
    typed.io.outText.mkString("\n") should include("wiki.pager(CategoryMembers(")
    typed.io.errText shouldBe empty
    val raw = run(anonymous - "MWX_WIKI", backend, ("--print-code=raw" +: members)*)
    raw.status shouldBe ExitStatus.Ok
    raw.io.outText.mkString("\n") should include("QueryParams.meta.request(")
    backend.sent shouldBe empty
  }

  it should "print the raw form of a request no typed binding writes, as before" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous - "MWX_WIKI", backend, "--print-code", "wbgetentities", "ids=Q42")
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText.mkString("\n") should include("WbGetEntitiesParams")
    ran.io.outText.mkString("\n") should not include "wiki."
    backend.sent shouldBe empty
  }

  it should "say on stderr, as a Scala comment, why --print-code wrote the raw form" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous - "MWX_WIKI", backend, "--print-code", "wbgetentities", "ids=Q42")
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText shouldBe Vector(
      "// mwx: stays raw: no typed binding of core takes \"wbgetentities\" here " +
        "(Snippet.NotTyped.NoBinding)"
    )
    ran.io.outText.mkString("\n") should not include "mwx: stays raw"
    val pages = run(
      anonymous - "MWX_WIKI",
      backend,
      "--print-code",
      "query",
      "titles=Example",
      "generator=allpages",
      "prop=info"
    )
    pages.io.errText shouldBe Vector(
      "// mwx: stays raw: a generator beside an explicit page set " +
        "(Snippet.NotTyped.PageSetWithGenerator)"
    )
    backend.sent shouldBe empty
  }

  it should "say nothing on stderr with --print-code=raw, which asked for the raw form" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous - "MWX_WIKI", backend, "--print-code=raw", "wbgetentities", "ids=Q42")
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText.mkString("\n") should include("WbGetEntitiesParams")
    ran.io.errText shouldBe empty
    backend.sent shouldBe empty
  }

  it should "print the examples of a module in the typed form with --print-code" in {
    val backend = ScriptedBackend.sync()
    val ran =
      run(anonymous - "MWX_WIKI", backend, "examples", "query+categorymembers", "--print-code")
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText.mkString("\n") should include("wiki.pager(CategoryMembers(")
    backend.sent shouldBe empty
  }

  it should "check a request without a wiki, exit 1 when the wiki would refuse it" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      anonymous - "MWX_WIKI",
      backend,
      "emailuser",
      "target=ExampleUser",
      "text=hello",
      "--check"
    )
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText.mkString("\n") should include("subject")
    backend.sent shouldBe empty
  }

  it should "exit 0 from a check the wiki would accept" in {
    val ran = run(anonymous, ScriptedBackend.sync(), "query", "list=allpages", "--check")
    ran.status shouldBe ExitStatus.Ok
  }

  it should "print the root help, an action's help and a module's examples without a wiki" in {
    val backend = ScriptedBackend.sync()
    val root = run(Map.empty, backend)
    root.status shouldBe ExitStatus.Ok
    root.io.outText.head should startWith("usage: mwx")
    val action = run(Map.empty, backend, "query", "list=allpages", "--help")
    action.status shouldBe ExitStatus.Ok
    action.io.outText.mkString("\n") should include("apfrom=")
    val examples = run(Map.empty, backend, "examples", "query+allpages")
    examples.status shouldBe ExitStatus.Ok
    examples.io.outText.head should startWith("mwx query")
    backend.sent shouldBe empty
  }

  it should "exit 2 with the usage error of a command line it cannot read" in {
    val ran = run(anonymous, ScriptedBackend.sync(), "query", "--bogus")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.head should startWith("mwx: unknown option --bogus")
  }

  it should "refuse a login over plain http to a host that is not loopback" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      withCredentials,
      backend,
      "--wiki",
      "http://example.org/w/api.php",
      "query",
      "list=allpages"
    )
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.head should include("in clear over http")
    backend.sent shouldBe empty
  }

  it should "log in over plain http to a loopback host" in {
    val backend = ScriptedBackend.sync(
      (TestSession.login() :+
        Step.user("action" -> "query", "list" -> "allpages", "maxlag" -> "5")(
          Reply.json(allPages)
        ))*
    )
    val ran = run(
      withCredentials,
      backend,
      "--wiki",
      "http://localhost:8080/api.php",
      "query",
      "list=allpages"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
  }

  private val validated = """{"validatepassword":{"validity":"Good"}}"""

  private val withPassword = anonymous + ("MWX_PASSWORD" -> "v4lue-from-env")

  it should "refuse a secret of the environment over plain http to a host that is not loopback" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      withPassword,
      backend,
      "--wiki",
      "http://wiki.example.org/w/api.php",
      "validatepassword"
    )
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText shouldBe Vector(
      "mwx: a request with a secret (password) sends it in clear over http: use https"
    )
    backend.sent shouldBe empty
  }

  it should "dry-run a write with a secret over plain http, which sends nothing" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      anonymous + ("MWX_CREATETOKEN" -> "t0ken-from-env"),
      backend,
      "--wiki",
      "http://example.org/w/api.php",
      "createaccount",
      "createreturnurl=https://example.org/"
    )
    ran.status shouldBe ExitStatus.Ok
    backend.sent shouldBe empty
    ran.io.errText shouldBe Vector(
      "dry run, not sent: createaccount createreturnurl=https://example.org/ " +
        "createtoken=<redacted>"
    )
  }

  it should "refuse a confirmed write with a secret over plain http before sending anything" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      anonymous + ("MWX_CREATETOKEN" -> "t0ken-from-env"),
      backend,
      "--wiki",
      "http://example.org/w/api.php",
      "createaccount",
      "createreturnurl=https://example.org/",
      "--confirm"
    )
    ran.status shouldBe ExitStatus.Usage
    backend.sent shouldBe empty
    ran.io.errText shouldBe Vector(
      "mwx: a request with a secret (createtoken) sends it in clear over http: use https"
    )
  }

  it should "refuse a secret of a replay over plain http to a host that is not loopback" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      withPassword,
      backend,
      "--wiki",
      "http://wiki.example.org/w/api.php",
      "request",
      "action=validatepassword&password=%3Credacted%3E"
    )
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.head should include("in clear over http")
    ran.io.errText.mkString should not include "v4lue-from-env"
    backend.sent shouldBe empty
  }

  it should "send a secret of the environment over https and over http to a loopback host" in {
    Vector("wiki.example.org" -> "https", "http://127.0.0.1:8080/api.php" -> "http").foreach {
      (wiki, scheme) =>
        val backend = ScriptedBackend.sync(
          Step.api("action" -> "validatepassword", "password" -> "v4lue-from-env", "maxlag" -> "5")(
            Reply.json(validated)
          )
        )
        val ran = run(withPassword, backend, "--wiki", wiki, "validatepassword")
        backend.assertExhausted()
        ran.status shouldBe ExitStatus.Ok
        backend.sent.map(_.uri) should have size 1
        backend.sent.foreach(_.uri should startWith(s"$scheme://"))
    }
  }

  it should "show a secret read from the environment as <redacted> on the dry-run line" in {
    val backend = ScriptedBackend.sync(TestSession.login()*)
    val ran = run(
      withCredentials + ("MWX_CREATETOKEN" -> "t0ken-from-env"),
      backend,
      "createaccount",
      "createreturnurl=https://example.org/"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText shouldBe Vector(
      "dry run, not sent: createaccount createreturnurl=https://example.org/ " +
        "createtoken=<redacted>"
    )
    ran.io.errText.mkString should not include "t0ken-from-env"
  }

  it should "redact the environment's secret of a replayed action no set knows" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      anonymous + ("MWX_PASSWORD" -> "v4lue-from-env"),
      backend,
      "request",
      "action=foo&password=%3Credacted%3E&x=1"
    )
    ran.status shouldBe ExitStatus.Ok
    backend.sent shouldBe empty
    ran.io.errText shouldBe Vector("dry run, not sent: foo password=<redacted> x=1")
  }

  it should "resolve an alias of the aliases file in the home folder" in {
    val folder = Files.createTempDirectory("mwx-run-alias-home")
    try
      val file = folder.resolve(".config").resolve("mwx").resolve("wikis")
      Files.createDirectories(file.getParent)
      Files.writeString(file, "ex = https://example.org/w/api.php\n", StandardCharsets.UTF_8)
      val backend = ScriptedBackend.sync(readStep(Reply.json(allPages)))
      val ran = run(
        anonymous + ("HOME" -> folder.toString) - "MWX_WIKI",
        backend,
        "--wiki",
        "ex",
        "query",
        "list=allpages"
      )
      backend.assertExhausted()
      ran.status shouldBe ExitStatus.Ok
      backend.sent.map(_.uri.takeWhile(_ != '?')) shouldBe Vector("https://example.org/w/api.php")
    finally TempFolders.delete(folder)
  }

  it should "send a read to a Wikimedia host without an operator contact" in {
    val backend = ScriptedBackend.sync(readStep(Reply.json(allPages)))
    val ran = run(
      anonymous - "MEDIAWIKI4S_USER_AGENT",
      backend,
      "--wiki",
      "commons.wikimedia.org",
      "query",
      "list=allpages"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe Vector("""{"pageid":1,"ns":0,"title":"A"}""")
  }

  /** An answer of `allpages` with the pages `range`, and a `continue` to `next` when given. */
  private def pagesAnswer(range: Range, next: Option[String]): Reply =
    val continue = next.fold("")(c => s""""continue":{"apcontinue":"$c","continue":"-||"},""")
    val items = range.map(n => s"""{"pageid":$n,"ns":0,"title":"P$n"}""").mkString(",")
    Reply.json(s"""{$continue"batchcomplete":true,"query":{"allpages":[$items]}}""")

  private def pagesStep(reply: Reply, from: Option[String] = None): Step =
    val keys = from.toSeq.flatMap(c => Seq("apcontinue" -> c, "continue" -> "-||"))
    Step.api((Seq("action" -> "query", "list" -> "allpages", "maxlag" -> "5") ++ keys)*)(reply)

  private def row(n: Int): String = s"""{"pageid":$n,"ns":0,"title":"P$n"}"""

  /** The tokens of `mwx query list=allpages`, whatever its output and its row limit. */
  private val allPagesRequest =
    ApiRequest("query", Vector("list" -> ParamValue.Single("allpages")))

  private val allPagesRead =
    TestReads.anonymous(allPagesRequest, RowMode.ListItems("allpages"), Set.empty)

  private val nextToken = Run.resumeLine(
    allPagesRead.at(Some(Continuation(Map("apcontinue" -> "P3", "continue" -> "-||"))), 0)
  )

  it should "print no row of an empty result in each format but json's [], and 0 rows" in {
    val empty = """{"batchcomplete":true,"query":{"allpages":[]}}"""
    Output.values.foreach { output =>
      val backend = ScriptedBackend.sync(readStep(Reply.json(empty)))
      val ran = run(anonymous, backend, "query", "list=allpages", "-o", output.name)
      backend.assertExhausted()
      ran.status shouldBe ExitStatus.Ok
      ran.io.outText shouldBe (if output == Output.Json then Vector("[]") else Vector.empty)
      ran.io.errText shouldBe Vector("0 rows")
    }
  }

  /** A token as a wiki sends it, which no line of stdout may hold. */
  private val SentToken = "f00dcafe0123+\\\\"

  private val ShownToken = "f00dcafe0123"

  it should "print a meta=tokens answer with its tokens redacted, in each format" in {
    val tokens =
      s"""{"batchcomplete":true,"query":{"tokens":{"csrftoken":"$SentToken","logintoken":"$SentToken"}}}"""
    Output.values.foreach { output =>
      val backend = ScriptedBackend.sync(
        Step.api("action" -> "query", "meta" -> "tokens", "type" -> "csrf|login")(
          Reply.json(tokens)
        )
      )
      val ran =
        run(anonymous, backend, "query", "meta=tokens", "type=csrf|login", "-o", output.name)
      backend.assertExhausted()
      withClue(s"${output.name}: ${ran.io.outText.mkString(" / ")}: ") {
        ran.status shouldBe ExitStatus.Ok
        ran.io.outText.exists(_.contains(ShownToken)) shouldBe false
        ran.io.errText.exists(_.contains(ShownToken)) shouldBe false
        // A table and CSV show this row's scalar columns only; the CentralAuth case covers them.
        if output == Output.Json || output == Output.Jsonl then
          ran.io.outText.mkString("\n") should include(ApiRequest.Redacted)
      }
    }
  }

  it should "print a CentralAuth token redacted, in each format" in {
    val answer = s"""{"centralauthtoken":{"centralauthtoken":"$SentToken"}}"""
    Output.values.foreach { output =>
      val backend = ScriptedBackend.sync(
        Step.api("action" -> "centralauthtoken", "maxlag" -> "5")(Reply.json(answer))
      )
      val ran = run(anonymous, backend, "centralauthtoken", "-o", output.name)
      backend.assertExhausted()
      withClue(s"${output.name}: ${ran.io.outText.mkString(" / ")}: ") {
        ran.status shouldBe ExitStatus.Ok
        ran.io.outText.exists(_.contains(ShownToken)) shouldBe false
        ran.io.outText.mkString("\n") should include(ApiRequest.Redacted)
      }
    }
  }

  it should "show a field's description and a token's type but no token, in each format" in {
    val described =
      s"""{"query":{"tokens":{"logintoken":"$SentToken"},"authmanagerinfo":{"requests":[""" +
        """{"id":"PasswordAuthenticationRequest","fields":{"password":{"type":"password",""" +
        """"label":"Your password","sensitive":true}}}]},""" +
        s""""resetpassword":{"passwords":{"ExampleUser":"$SentToken"}}}}"""
    val typed =
      """{"paraminfo":{"modules":[{"name":"edit","tokentype":"csrf","mustbeposted":true}]}}"""
    val cases = Vector(
      (
        Vector("query", "meta=authmanagerinfo|tokens", "amirequestsfor=login", "type=login"),
        Step.api(
          "action" -> "query",
          "meta" -> "authmanagerinfo|tokens",
          "amirequestsfor" -> "login",
          "type" -> "login"
        )(Reply.json(described)),
        "Your password"
      ),
      (
        Vector("paraminfo", "modules=edit"),
        Step.api("action" -> "paraminfo", "modules" -> "edit")(Reply.json(typed)),
        "csrf"
      )
    )
    for
      (line, step, shown) <- cases
      output <- Output.values
    do
      val backend = ScriptedBackend.sync(step)
      // Wide enough that a table shows its JSON cells whole.
      val io = RecordingIo(terminal = false, width = 10000)
      val status = Run.line(
        line :+ "-o" :+ output.name,
        anonymous,
        io,
        backend,
        Facts.default,
        StopSignal()
      )
      backend.assertExhausted()
      withClue(s"${line.head} ${output.name}: ${io.outText.mkString(" / ")}: ") {
        status shouldBe ExitStatus.Ok
        io.outText.mkString("\n") should include(shown)
        io.outText.exists(_.contains(ShownToken)) shouldBe false
      }
  }

  it should "read the first answer by default and print the token of the next" in {
    val backend = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, Some("P3"))))
    val ran = run(anonymous, backend, "query", "list=allpages")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe Vector(row(1), row(2))
    ran.io.errText shouldBe Vector("2 rows", nextToken)
  }

  it should "read to the end with --all" in {
    val backend = ScriptedBackend.sync(
      pagesStep(pagesAnswer(1 to 2, Some("P3"))),
      pagesStep(pagesAnswer(3 to 3, None), Some("P3"))
    )
    val ran = run(anonymous, backend, "query", "list=allpages", "--all")
    backend.assertExhausted()
    ran.io.outText shouldBe Vector(row(1), row(2), row(3))
    ran.io.errText shouldBe Vector("3 rows")
  }

  it should "stop at --rows inside an answer and print the token that resumes it exactly" in {
    val backend = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 5, Some("P6"))))
    val ran = run(anonymous, backend, "query", "list=allpages", "--rows", "3")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe Vector(row(1), row(2), row(3))
    ran.io.errText shouldBe Vector("3 rows", Run.resumeLine(allPagesRead.at(None, 3)))
  }

  it should "resume a token: ask its answer again, skip its rows, then follow the next" in {
    val backend = ScriptedBackend.sync(
      pagesStep(pagesAnswer(1 to 5, Some("P6"))),
      pagesStep(pagesAnswer(6 to 6, None), Some("P6"))
    )
    val token = allPagesRead.at(None, 3).encode
    val ran = run(anonymous, backend, "query", "list=allpages", "--resume", token, "--all")
    backend.assertExhausted()
    ran.io.outText shouldBe Vector(row(4), row(5), row(6))
    ran.io.errText shouldBe Vector("3 rows")
  }

  /** The token a run printed on its resume line, as `--resume` takes it. */
  private def printedToken(ran: Ran): String =
    ran.io.errText
      .collectFirst { case line if line.startsWith("resume: '") => line }
      .map(_.stripPrefix("resume: '").stripSuffix("'"))
      .getOrElse(fail(s"no resume line in ${ran.io.errText}"))

  it should "print a token without the key that names the wiki, which asks the next answer" in {
    val first = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, Some("P3"))))
    val token = printedToken(run(anonymous, first, "query", "list=allpages"))
    first.assertExhausted()
    token should not include WikiMark.Key
    val backend = ScriptedBackend.sync(pagesStep(pagesAnswer(3 to 3, None), Some("P3")))
    val ran = run(anonymous, backend, "query", "list=allpages", "--resume", token)
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe Vector(row(3))
  }

  it should "resume the token a read printed with another output format and row limit" in {
    val first = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 5, Some("P6"))))
    val cut = run(anonymous, first, "query", "list=allpages", "--rows", "3")
    first.assertExhausted()
    val token = printedToken(cut)
    Vector(
      Vector("-o", "csv", "--all") -> "3 rows",
      Vector("-o", "json", "--rows", "2") -> "2 rows"
    ).foreach { (options, count) =>
      val backend = ScriptedBackend.sync(
        pagesStep(pagesAnswer(1 to 5, Some("P6"))),
        pagesStep(pagesAnswer(6 to 6, None), Some("P6"))
      )
      val ran = run(
        anonymous,
        backend,
        (Vector("query", "list=allpages", "--resume", token) ++ options)*
      )
      withClue(options.mkString(" ")) {
        ran.status shouldBe ExitStatus.Ok
        ran.io.errText.head shouldBe count
      }
    }
  }

  it should "refuse a token of another read before sending anything" in {
    val token = allPagesRead.at(None, 3).encode
    Vector(
      Vector("query", "list=allpages", "apfrom=B"),
      Vector("query", "list=allusers"),
      Vector("query", "list=allpages", "--raw"),
      Vector("parse", "page=A")
    ).foreach { line =>
      val backend = ScriptedBackend.sync()
      val ran = run(anonymous, backend, (line ++ Vector("--resume", token))*)
      withClue(line.mkString(" ")) {
        ran.status shouldBe ExitStatus.Usage
        ran.io.errText shouldBe Vector(
          "mwx: the resume token belongs to another read: resume with the same wiki, account, " +
            "action and parameters"
        )
        backend.sent shouldBe empty
      }
    }
  }

  private val ListAllPages = RowMode.ListItems("allpages")

  private val refusedRead =
    "mwx: the resume token belongs to another read: resume with the same wiki, account, " +
      "action and parameters"

  /** The read of `list=allpages` as the logged-in `account`. */
  private def accountRead(reply: Reply, account: String): Step =
    Step.user("action" -> "query", "list" -> "allpages", "maxlag" -> "5", "assertuser" -> account)(
      reply
    )

  /** The one request of an OAuth 2 login: the identity, answering `account`. */
  private def bearerLogin(account: String): Step =
    Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
      Reply.json(
        TestSession.userInfoJson(TestSession.user.copy(user = UserTarget.Name(UserName(account))))
      )
    )

  private val withBearer = anonymous + ("MEDIAWIKI4S_OAUTH2_TOKEN" -> "example-access-t0ken")

  it should "refuse a token of another wiki, or an account's without a login, sending nothing" in {
    Vector(
      ("another wiki", anonymous, allPagesRead, Vector("--wiki", "other.example.org")),
      (
        "--no-login, an account's token",
        withCredentials,
        TestReads.as(allPagesRequest, ListAllPages, TestSession.user.user.wire),
        Vector("--no-login")
      )
    ).foreach { (clue, env, read, options) =>
      val backend = ScriptedBackend.sync()
      val line = Vector("query", "list=allpages", "--resume", read.at(None, 3).encode) ++ options
      val ran = run(env, backend, line*)
      withClue(clue) {
        ran.status shouldBe ExitStatus.Usage
        ran.io.errText shouldBe Vector(refusedRead)
        backend.sent shouldBe empty
      }
    }
  }

  it should "refuse a token of another account after the login, before the read is sent" in {
    Vector(
      "an anonymous token" -> allPagesRead,
      "another account's" -> TestReads.as(allPagesRequest, ListAllPages, "ExampleOther")
    ).foreach { (clue, read) =>
      val backend = ScriptedBackend.sync(TestSession.login()*)
      val ran =
        run(withCredentials, backend, "query", "list=allpages", "--resume", read.at(None, 3).encode)
      withClue(clue) {
        backend.assertExhausted()
        ran.status shouldBe ExitStatus.Usage
        ran.io.errText shouldBe Vector(refusedRead)
      }
    }
  }

  it should "resume an OAuth 2 token as the account it was read as, and no other bearer's" in {
    val first = ScriptedBackend.sync(
      bearerLogin("ExampleOther"),
      accountRead(pagesAnswer(1 to 3, None), "ExampleOther")
    )
    val cut = run(withBearer, first, "query", "list=allpages", "--rows", "1")
    first.assertExhausted()
    val token = printedToken(cut)
    // Another bearer account: refused once its login says who it is, its read never sent.
    val other = ScriptedBackend.sync(bearerLogin("ExampleAdmin"))
    val refused = run(withBearer, other, "query", "list=allpages", "--resume", token)
    other.assertExhausted()
    refused.status shouldBe ExitStatus.Usage
    refused.io.errText shouldBe Vector(refusedRead)
    val same = ScriptedBackend.sync(
      bearerLogin("ExampleOther"),
      accountRead(pagesAnswer(1 to 3, None), "ExampleOther")
    )
    val resumed = run(withBearer, same, "query", "list=allpages", "--resume", token, "--all")
    same.assertExhausted()
    resumed.status shouldBe ExitStatus.Ok
    resumed.io.outText shouldBe Vector(row(2), row(3))
  }

  it should "resume a token on the same wiki, however it is named, as the same account" in {
    // Another bot password of the same account: the wiki reports the same name.
    val otherBot = "ExampleAdmin@OtherBot"
    val login = TestSession.login()
    val token = TestReads.as(allPagesRequest, ListAllPages, TestSession.user.user.wire).at(None, 1)
    val backend = ScriptedBackend.sync(
      login(0),
      login(1).copy(expected = login(1).expected + ("lgname" -> otherBot)),
      login(2),
      accountRead(pagesAnswer(1 to 2, None), TestSession.user.user.wire)
    )
    val ran = run(
      withCredentials + ("MEDIAWIKI4S_BOT_USER" -> otherBot),
      backend,
      "query",
      "list=allpages",
      "--wiki",
      "HTTPS://Example.org:443/w/api.php#top",
      "--resume",
      token.encode,
      "--all"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe Vector(row(2))
  }

  it should "resume a read whose secret changed its value, not one that lost the secret" in {
    val read = TestReads.anonymous(
      ApiRequest("validatepassword", Vector("password" -> ParamValue.Single("first-v4lue"))),
      RowMode.Responses,
      Set("password")
    )
    val token = read.at(None, 1).encode
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "validatepassword", "password" -> "v4lue-from-env", "maxlag" -> "5")(
        Reply.json(validated)
      )
    )
    val resumed = run(withPassword, backend, "validatepassword", "--resume", token)
    backend.assertExhausted()
    resumed.status shouldBe ExitStatus.Ok
    resumed.io.errText shouldBe Vector("0 rows")
    val none = ScriptedBackend.sync()
    val refused = run(anonymous, none, "validatepassword", "--resume", token)
    refused.status shouldBe ExitStatus.Usage
    refused.io.errText shouldBe Vector("mwx: " + ResumeToken.OtherRead.message)
    none.sent shouldBe empty
  }

  it should "refuse a resume token it cannot read, showing nothing of it and sending nothing" in {
    val backend = ScriptedBackend.sync()
    val ran =
      run(anonymous, backend, "query", "list=allpages", "--resume", "{\"continue\":\"Zq9\"}")
    ran.status shouldBe ExitStatus.Usage
    backend.sent shouldBe empty
    ran.io.errText.mkString should not include "Zq9"
  }

  it should "refuse --resume with a write" in {
    val backend = ScriptedBackend.sync()
    val token = allPagesRead.at(None, 1).encode
    val ran = run(anonymous, backend, "edit", "title=Sandbox", "text=hello", "--resume", token)
    ran.status shouldBe ExitStatus.Usage
    backend.sent shouldBe empty
  }

  it should "keep the rows of a first page when the second fails, with its token, exit 1" in {
    val error = """{"errors":[{"code":"internal_api_error","text":"Broken.","module":"main"}]}"""
    val backend = ScriptedBackend.sync(
      pagesStep(pagesAnswer(1 to 2, Some("P3"))),
      pagesStep(Reply.json(error), Some("P3"))
    )
    val ran = run(anonymous, backend, "query", "list=allpages", "--all")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Failed
    ran.io.outText shouldBe Vector(row(1), row(2))
    ran.io.errText shouldBe Vector("2 rows", "internal_api_error: Broken.", nextToken)
  }

  it should "keep the rows of a first page when the second fails in transport, exit 3" in {
    val backend = ScriptedBackend.sync(
      (pagesStep(pagesAnswer(1 to 2, Some("P3"))) +:
        Vector.fill(Attempts)(pagesStep(Reply.status(503), Some("P3"))))*
    )
    val ran = run(anonymous, backend, "query", "list=allpages", "--all", "-o", "json")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Transport
    ran.io.outText shouldBe Vector("[", row(1) + ",", row(2), "]")
    ran.io.errors shouldBe Vector(
      "2 rows",
      "transport: RetriesExhausted: gave up after 10 attempts; the last: HttpError: HTTP 503",
      nextToken
    )
  }

  it should "stop a read at the first Ctrl-C before its next request, print the token, exit 130" in {
    val stop = StopSignal()
    val scripted = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, Some("P3"))))
    // The press comes as the first request goes out, inside the read's window.
    val probe = Probe(scripted, () => stop.stopIfWriting(ExitStatus.Interrupted) shouldBe true)
    val ran = runWith(anonymous, probe, stop, Vector.empty, "query", "list=allpages", "--all")
    scripted.assertExhausted()
    ran.status shouldBe ExitStatus.Interrupted
    ran.io.outText shouldBe Vector(row(1), row(2))
    ran.io.errText shouldBe Vector("2 rows", nextToken)
    stop.inWriteWindow shouldBe false
  }

  it should "write a quote of the token for a shell" in {
    Run.resumeLine(
      ResumeToken(ujson.Obj("apcontinue" -> "O'Brien"), "0123456789abcdef", 0)
    ) shouldBe
      """resume: '{"continue":{"apcontinue":"O'\''Brien"},"read":"0123456789abcdef","skip":0}'"""
  }

  it should "merge the pages of a batch and print them as a table" in {
    val first =
      """{"continue":{"rvcontinue":"11","continue":"||"},"query":{"pages":[""" +
        """{"pageid":1,"ns":0,"title":"A","revisions":[{"revid":10}]},""" +
        """{"ns":0,"title":"Gone","missing":true}]}}"""
    val second =
      """{"batchcomplete":true,"query":{"pages":[""" +
        """{"pageid":1,"ns":0,"title":"A","revisions":[{"revid":11}]}]}}"""
    def titlesStep(continued: (String, String)*)(reply: Reply): Step =
      Step.api(
        (Seq(
          "action" -> "query",
          "titles" -> "A|Gone",
          "prop" -> "revisions",
          "maxlag" -> "5"
        ) ++ continued)*
      )(reply)
    val backend = ScriptedBackend.sync(
      titlesStep()(Reply.json(first)),
      titlesStep("rvcontinue" -> "11", "continue" -> "||")(Reply.json(second))
    )
    val ran = run(anonymous, backend, "query", "titles=A|Gone", "prop=revisions", "-o", "table")
    backend.assertExhausted()
    ran.io.outText shouldBe Vector(
      "pageid  ns  title",
      "------  --  -----",
      "1       0   A",
      "        0   Gone"
    )
    ran.io.errText shouldBe Vector("2 rows")
  }

  it should "print the whole answer of another action as one row" in {
    val parsed = """{"parse":{"title":"A","pageid":1,"text":"<p>x</p>"}}"""
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "parse", "page" -> "A", "maxlag" -> "5")(Reply.json(parsed))
    )
    val ran = run(anonymous, backend, "parse", "page=A")
    backend.assertExhausted()
    ran.io.outText shouldBe Vector(ujson.write(ujson.read(parsed)))
  }

  private val purged =
    """{"batchcomplete":true,"continue":{"gapcontinue":"B","continue":"gapcontinue||"},""" +
      """"purge":[{"ns":0,"title":"A","purged":true}]}"""

  it should "send a confirmed write once, though its answer carries a continue" in {
    val backend = ScriptedBackend.sync(
      (TestSession.login() :+
        Step.user("action" -> "purge", "generator" -> "allpages", "maxlag" -> "5")(
          Reply.json(purged)
        ))*
    )
    val ran = run(withCredentials, backend, "purge", "generator=allpages", "--confirm")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe Vector(ujson.write(ujson.read(purged)))
    ran.io.errText shouldBe empty
  }

  it should "refuse --all and --rows with a write, sending nothing" in {
    Vector(Vector("--all"), Vector("--rows", "2")).foreach { paging =>
      val backend = ScriptedBackend.sync()
      val ran = run(
        withCredentials,
        backend,
        (Vector("purge", "generator=allpages", "--confirm") ++ paging)*
      )
      ran.status shouldBe ExitStatus.Usage
      backend.sent shouldBe empty
      ran.io.errText.head should include(paging.head)
    }
  }

  it should "end a read stopped during its last answer with the signal's status and no token" in {
    Vector(ExitStatus.Interrupted, ExitStatus.Terminated).foreach { signal =>
      val stop = StopSignal()
      val scripted = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, None)))
      val probe = Probe(scripted, () => stop.stopIfWriting(signal) shouldBe true)
      val ran = runWith(anonymous, probe, stop, Vector.empty, "query", "list=allpages", "--all")
      scripted.assertExhausted()
      ran.status shouldBe signal
      ran.io.outText shouldBe Vector(row(1), row(2))
      ran.io.errText shouldBe Vector("2 rows")
    }
  }

  it should "end a read that SIGTERM stopped with 143" in {
    val stop = StopSignal()
    val scripted = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, Some("P3"))))
    val probe = Probe(scripted, () => stop.stopIfWriting(ExitStatus.Terminated) shouldBe true)
    val ran = runWith(anonymous, probe, stop, Vector.empty, "query", "list=allpages", "--all")
    scripted.assertExhausted()
    ran.status shouldBe ExitStatus.Terminated
    ran.io.errText shouldBe Vector("2 rows", nextToken)
  }

  /** A stream whose every write fails, as a closed pipe or a full disk does. */
  private def failing: PrintStream =
    PrintStream(
      new OutputStream:
        def write(b: Int): Unit = throw IOException("closed")
      ,
      true,
      StandardCharsets.UTF_8
    )

  /** The streams of a run over `out` and `err`, no stdin. */
  private def streams(out: PrintStream, err: PrintStream): Io =
    Io.streams(out, err, Iterator.empty, false, Io.DefaultWidth)

  private def lines(bytes: ByteArrayOutputStream): Vector[String] =
    bytes.toString(StandardCharsets.UTF_8).linesIterator.toVector

  it should "exit 1 when stdout cannot be written, ending a read before its next request" in {
    val err = ByteArrayOutputStream()
    // One step: with --all the read would ask for P3 next.
    val backend = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, Some("P3"))))
    val status = Run.line(
      Vector("query", "list=allpages", "--all"),
      anonymous,
      streams(failing, PrintStream(err, true, StandardCharsets.UTF_8)),
      backend,
      Facts.default,
      StopSignal()
    )
    backend.assertExhausted()
    status shouldBe ExitStatus.Failed
    // The emission of the first row fails, and the read ends there.
    lines(err) shouldBe Vector("0 rows", Run.OutputLost)
  }

  /** A stream that takes its first line and fails every write after it, as a pipe closed by a
    * reader that wanted one line.
    */
  private def failingAfterFirstLine: PrintStream =
    val lineDone = AtomicBoolean(false)
    PrintStream(
      new OutputStream:
        def write(b: Int): Unit =
          if lineDone.get then throw IOException("closed")
          if b == '\n' then lineDone.set(true)
      ,
      true,
      StandardCharsets.UTF_8
    )

  it should "print no resume token when stdout fails as the rows are finished" in {
    // JSON holds a row until the next or the end, and a short table holds all its rows: the write
    // that fails is the one of the end, after the read gave its token.
    Vector("json" -> (() => failingAfterFirstLine), "table" -> (() => failing)).foreach {
      (format, out) =>
        val err = ByteArrayOutputStream()
        val backend = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, Some("P3"))))
        val status = Run.line(
          Vector("query", "list=allpages", "--rows", "1", "-o", format),
          anonymous,
          streams(out(), PrintStream(err, true, StandardCharsets.UTF_8)),
          backend,
          Facts.default,
          StopSignal()
        )
        backend.assertExhausted()
        withClue(format) {
          status shouldBe ExitStatus.Failed
          lines(err) shouldBe Vector("0 rows", Run.OutputLost)
        }
    }
  }

  it should "count only the rows that reached stdout" in {
    Vector("jsonl" -> 1, "csv" -> 0, "json" -> 0).foreach { (format, count) =>
      val err = ByteArrayOutputStream()
      val backend = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 3, None)))
      val status = Run.line(
        Vector("query", "list=allpages", "-o", format),
        anonymous,
        streams(failingAfterFirstLine, PrintStream(err, true, StandardCharsets.UTF_8)),
        backend,
        Facts.default,
        StopSignal()
      )
      backend.assertExhausted()
      withClue(format) {
        status shouldBe ExitStatus.Failed
        // jsonl: the first row's line went out, the second's failed; csv's and json's first line
        // is the header or `[`.
        lines(err) shouldBe Vector(Run.rowCount(count), Run.OutputLost)
      }
    }
  }

  /** A stream whose every write fails, calling `onWrite` first. */
  /** A stdout every write to which fails, calling `onWrite` at its `at`-th write (1 is the first):
    * a failing line ends at its first byte, so that is the `at`-th line written.
    */
  private def failingWith(at: Int, onWrite: () => Unit): PrintStream =
    val writes = AtomicInteger(0)
    PrintStream(
      new OutputStream:
        def write(b: Int): Unit =
          if writes.incrementAndGet() == at then onWrite()
          throw IOException("closed")
      ,
      true,
      StandardCharsets.UTF_8
    )

  it should "exit with the signal's status when a stop and a failed stdout come together" in {
    // The press before stdout fails (as the request goes out), or after it has failed: on the
    // second failed line, still inside the read's window (a CSV's header then its first row, a
    // table's header then its rule at the end, where it writes the rows it held).
    val orders = Vector("signal first", "stdout first")
    val formats =
      Map(orders.head -> Vector("jsonl", "table"), orders.last -> Vector("csv", "table"))
    for
      signal <- Vector(ExitStatus.Interrupted, ExitStatus.Terminated)
      order <- orders
      format <- formats(order)
    do
      val stop = StopSignal()
      val pressed = AtomicBoolean(false)
      def press(): Unit =
        if !pressed.getAndSet(true) then stop.stopIfWriting(signal) shouldBe true
      val err = ByteArrayOutputStream()
      val scripted = ScriptedBackend.sync(pagesStep(pagesAnswer(1 to 2, None)))
      val backend = if order == orders.head then Probe(scripted, () => press()) else scripted
      val out = if order == orders.head then failing else failingWith(2, () => press())
      val status = Run.line(
        Vector("query", "list=allpages", "--all", "-o", format),
        anonymous,
        streams(out, PrintStream(err, true, StandardCharsets.UTF_8)),
        backend,
        Facts.default,
        stop
      )
      scripted.assertExhausted()
      withClue(s"$signal, $order, $format: ") {
        pressed.get shouldBe true
        status shouldBe signal
        lines(err) shouldBe Vector("0 rows", Run.OutputLost)
      }
  }

  private def chainIo(out: PrintStream, err: ByteArrayOutputStream): Io =
    Io.streams(
      out,
      PrintStream(err, true, StandardCharsets.UTF_8),
      Iterator("A", "B"),
      false,
      Io.DefaultWidth
    )

  /** The bound of a test that would wait on stdin for ever without the fix. */
  private val StdinWaitSeconds = 30

  private val chainArgs = Vector("query", "prop=info", "titles={}", "--all")

  it should "end a chain with the signal's status when a stop comes while stdin waits" in {
    val stop = StopSignal()
    val release = CountDownLatch(1)
    val blocking = new Iterator[String]:
      private val handed = AtomicBoolean(false)
      def hasNext: Boolean =
        if !handed.get then true
        else
          stop.stopIfWriting(ExitStatus.Interrupted) shouldBe true
          release.await()
          false
      def next(): String =
        handed.set(true)
        "A"
    val err = ByteArrayOutputStream()
    val io = Io.streams(
      PrintStream(ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
      PrintStream(err, true, StandardCharsets.UTF_8),
      blocking,
      false,
      Io.DefaultWidth
    )
    val backend = ScriptedBackend.sync()
    given Signaler = ThreadSignaler
    try
      val status = TimeLimits.failAfter(Span(StdinWaitSeconds, Seconds)) {
        Run.line(
          Vector("query", "prop=info", "titles={}"),
          anonymous,
          io,
          backend,
          Facts.default,
          stop
        )
      }
      backend.assertExhausted()
      status shouldBe ExitStatus.Interrupted
    finally release.countDown()
  }

  it should "exit a chain with the signal's status when a stop and a failed stdout come together" in {
    for signal <- Vector(ExitStatus.Interrupted, ExitStatus.Terminated) do
      val stop = StopSignal()
      val err = ByteArrayOutputStream()
      val scripted = ScriptedBackend.sync(infoStep("A|B")(Reply.json(twoPages)))
      val probe = Probe(scripted, () => stop.stopIfWriting(signal) shouldBe true)
      val status = Run.line(chainArgs, anonymous, chainIo(failing, err), probe, Facts.default, stop)
      scripted.assertExhausted()
      withClue(s"$signal: ")(status shouldBe signal)
  }

  it should "write a chain's held rows inside its window, a stop then giving the signal's status" in {
    val stop = StopSignal()
    val err = ByteArrayOutputStream()
    val pressed = AtomicBoolean(false)
    val pressing = PrintStream(
      new OutputStream:
        def write(b: Int): Unit =
          if !pressed.getAndSet(true) then stop.stopIfWriting(ExitStatus.Interrupted) shouldBe true
    )
    val scripted = ScriptedBackend.sync(infoStep("A|B")(Reply.json(twoPages)))
    val status =
      Run.line(
        chainArgs ++ Vector("-o", "table"),
        anonymous,
        chainIo(pressing, err),
        scripted,
        Facts.default,
        stop
      )
    pressed.get shouldBe true
    status shouldBe ExitStatus.Interrupted
  }

  it should "check a placeholder with a value of its parameter's kind" in {
    val ran =
      run(anonymous, ScriptedBackend.sync(), "--check", "query", "list=allpages", "apdir={}")
    withClue(ran.io.errText.mkString("\n"))(ran.status shouldBe ExitStatus.Ok)
  }

  it should "keep a failed read's status and print no token when stdout fails at the end" in {
    val err = ByteArrayOutputStream()
    val backend = ScriptedBackend.sync(
      pagesStep(pagesAnswer(1 to 2, Some("P3"))) +:
        Vector.fill(Attempts)(pagesStep(Reply.status(503), Some("P3")))*
    )
    val status = Run.line(
      Vector("query", "list=allpages", "--all", "-o", "table"),
      anonymous,
      streams(failing, PrintStream(err, true, StandardCharsets.UTF_8)),
      backend,
      Facts.default,
      StopSignal()
    )
    backend.assertExhausted()
    status shouldBe ExitStatus.Transport
    lines(err).filterNot(_.startsWith(Notices.Prefix)) shouldBe Vector(
      "0 rows",
      "transport: RetriesExhausted: gave up after 10 attempts; the last: HttpError: HTTP 503",
      Run.OutputLost
    )
  }

  it should "exit 1 when stderr cannot be written, alone or with stdout" in {
    Vector(true, false).foreach { outFails =>
      val out = ByteArrayOutputStream()
      val backend = ScriptedBackend.sync(readStep(Reply.json(allPages)))
      val status = Run.line(
        Vector("query", "list=allpages"),
        anonymous,
        streams(
          if outFails then failing else PrintStream(out, true, StandardCharsets.UTF_8),
          failing
        ),
        backend,
        Facts.default,
        StopSignal()
      )
      backend.assertExhausted()
      status shouldBe ExitStatus.Failed
      if !outFails then lines(out) shouldBe Vector("""{"pageid":1,"ns":0,"title":"A"}""")
    }
  }

  it should "exit 1 when the help cannot be written to stdout" in {
    val err = ByteArrayOutputStream()
    val status = Run.line(
      Vector("help"),
      anonymous,
      streams(failing, PrintStream(err, true, StandardCharsets.UTF_8)),
      ScriptedBackend.sync(),
      Facts.default,
      StopSignal()
    )
    status shouldBe ExitStatus.Failed
    lines(err) shouldBe Vector(Run.OutputLost)
  }

  it should "say 1 row for one" in {
    Run.rowCount(1) shouldBe "1 row"
    Run.rowCount(0) shouldBe "0 rows"
    Run.rowCount(2) shouldBe "2 rows"
  }

  private val userInfoStep: Step =
    Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
      Reply.json(
        TestSession.userInfoJson(
          UserInfo(None, UserTarget.Ip("192.0.2.1"), Set("*"), Set("read"), Map.empty)
        )
      )
    )

  private val membersError: String => String = code =>
    s"""{"errors":[{"code":"$code","text":"Not this.","module":"query+categorymembers"}]}"""

  private def membersStep(params: (String, String)*)(reply: Reply): Step =
    Step.api(
      (Vector("action" -> "query", "list" -> "categorymembers", "maxlag" -> "5") ++ params)*
    )(reply)

  private val emptyMembers = """{"batchcomplete":true,"query":{"categorymembers":[]}}"""

  private val fiftyOne = (1 to 51).map(n => s"Page $n").mkString("|")

  it should "log in for whoami and print the account on stdout" in {
    val backend = ScriptedBackend.sync(TestSession.login()*)
    val ran = run(withCredentials, backend, "whoami")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText shouldBe WhoAmI.lines(TestSession.user, Io.DefaultWidth)
    ran.io.outText should contain("high limits: yes (500)")
    ran.io.errText shouldBe empty
    (ran.io.outText ++ ran.io.errText).mkString should not include TestSession.Password
  }

  it should "say whoami has no credentials and print the anonymous view" in {
    val backend = ScriptedBackend.sync(userInfoStep)
    val ran = run(anonymous, backend, "whoami")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText shouldBe Vector(Run.AnonymousView)
    ran.io.outText should contain("anonymous: yes")
    ran.io.outText should contain("high limits: no (50)")
  }

  it should "refuse whoami without a wiki" in {
    val backend = ScriptedBackend.sync()
    val ran = run(anonymous - "MWX_WIKI", backend, "whoami")
    ran.status shouldBe ExitStatus.Usage
    backend.sent shouldBe empty
  }

  it should "give whoami's API error its hint" in {
    val backend = ScriptedBackend.sync(
      userInfoStep.copy(reply =
        Reply.json("""{"errors":[{"code":"permissiondenied","text":"No.","module":"main"}]}""")
      )
    )
    val ran = run(anonymous, backend, "whoami")
    ran.status shouldBe ExitStatus.Failed
    backend.assertExhausted()
    ran.io.errors shouldBe Vector(Run.AnonymousView, "permissiondenied: No.") ++
      Hints.forCode("permissiondenied").toVector
  }

  it should "check an unknown name let through: a missing required one refused, it warned" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      anonymous - "MWX_WIKI",
      backend,
      "emailuser",
      "target=ExampleUser",
      "text=hello",
      "subjekt=Hello",
      "--unknown",
      "--check"
    )
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText should contain("Refused subject (emailuser): required, absent or empty")
    ran.io.errText should contain("Warned subjekt (emailuser): unknown parameter; nearest: subject")
    backend.sent shouldBe empty
  }

  it should "refuse cmtitel let through: one of cmtitle and cmpageid is required, as recorded" in {
    // paraminfo marks neither required; the probe recorded that MediaWiki asks for exactly one of
    // the two (snapshots/core/groups.json), so the check refuses the request.
    val backend = ScriptedBackend.sync()
    val ran = run(
      anonymous - "MWX_WIKI",
      backend,
      "query",
      "list=categorymembers",
      "cmtitel=X",
      "--unknown",
      "--check"
    )
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText should contain(
      "Refused cmpageid (query+categorymembers): one of cmpageid, cmtitle is required"
    )
    ran.io.errText should contain(
      "Warned cmtitel (query+categorymembers): unknown parameter; nearest: cmtitle"
    )
    backend.sent shouldBe empty
  }

  it should "keep an unknown name a usage error without --unknown, with the nearest name" in {
    val backend = ScriptedBackend.sync()
    val ran =
      run(anonymous - "MWX_WIKI", backend, "query", "list=categorymembers", "cmtitel=X", "--check")
    ran.status shouldBe ExitStatus.Usage
    ran.io.errText.mkString("\n") should include("cmtitle")
    backend.sent shouldBe empty
  }

  it should "check with the high limits only with --high-limits" in {
    val low =
      run(anonymous - "MWX_WIKI", ScriptedBackend.sync(), "query", s"titles=$fiftyOne", "--check")
    low.status shouldBe ExitStatus.Failed
    low.io.errText.exists(_.startsWith("Refused titles")) shouldBe true
    val high = run(
      anonymous - "MWX_WIKI",
      ScriptedBackend.sync(),
      "query",
      s"titles=$fiftyOne",
      "--check",
      "--high-limits"
    )
    high.status shouldBe ExitStatus.Ok
    high.io.errText shouldBe empty
  }

  it should "never show a secret's value in a check's findings" in {
    val ran = run(
      anonymous - "MWX_WIKI" + ("MWX_MAXTOKENAGE" -> "s3cret-age"),
      ScriptedBackend.sync(),
      "checktoken",
      "type=csrf",
      "--check"
    )
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText.mkString("\n") should include("maxtokenage")
    ran.io.errText.mkString("\n") should include("<redacted>")
    (ran.io.errText ++ ran.io.outText).mkString should not include "s3cret-age"
  }

  it should "print nothing more with --explain of a valid read, and send it" in {
    val backend = ScriptedBackend.sync(readStep(Reply.json(allPages)))
    val ran = run(anonymous, backend, "query", "list=allpages", "--explain")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText shouldBe Vector("1 row")
  }

  it should "print --explain's findings before sending, and send all the same" in {
    val backend = ScriptedBackend.sync(
      membersStep("cmtitle" -> "Category:Example", "cmdir" -> "sideways")(Reply.json(emptyMembers))
    )
    val ran = run(
      anonymous,
      backend,
      "query",
      "list=categorymembers",
      "cmtitle=Category:Example",
      "cmdir=sideways",
      "--explain"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText.head should startWith("Refused cmdir (query+categorymembers): ")
    ran.io.errText.last shouldBe "0 rows"
  }

  it should "explain with the high limits of a logged-in account that has apihighlimits" in {
    val backend = ScriptedBackend.sync(
      (TestSession.login() :+
        Step.user("action" -> "query", "titles" -> fiftyOne, "maxlag" -> "5")(
          Reply.json("""{"batchcomplete":true,"query":{"pages":[]}}""")
        ))*
    )
    val ran = run(withCredentials, backend, "query", s"titles=$fiftyOne", "--explain")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText.exists(_.startsWith("Refused")) shouldBe false
  }

  it should "explain a badvalue error by the refused finding after its code" in {
    val backend = ScriptedBackend.sync(
      membersStep("cmtitle" -> "Category:Example", "cmdir" -> "sideways")(
        Reply.json(membersError("badvalue"))
      )
    )
    val ran = run(
      anonymous,
      backend,
      "query",
      "list=categorymembers",
      "cmtitle=Category:Example",
      "cmdir=sideways"
    )
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Failed
    val errors = ran.io.errors.filterNot(_ == "0 rows")
    errors.head shouldBe "badvalue: Not this."
    errors(1) should startWith("Refused cmdir (query+categorymembers): ")
    errors.size shouldBe 2
  }

  it should "give the hint of a refusal retried until the library gave up" in {
    val maxlag =
      """{"errors":[{"code":"maxlag","text":"Waiting: 6 seconds lagged.",""" +
        """"data":{"host":"db.example.org","lag":6,"type":"db"},"module":"main"}]}"""
    val backend = ScriptedBackend.sync(Vector.fill(Attempts)(readStep(Reply.json(maxlag)))*)
    val ran = run(anonymous, backend, "query", "list=allpages")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Transport
    ran.io.errors.last shouldBe
      "hint: the wiki refused for now and the library retried; --trace shows the waits"
  }

  it should "print no hint for a code the table lacks" in {
    val backend = ScriptedBackend.sync(
      membersStep("cmtitle" -> "Category:Example")(Reply.json(membersError("nosuchthing")))
    )
    val ran = run(anonymous, backend, "query", "list=categorymembers", "cmtitle=Category:Example")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Failed
    ran.io.errText shouldBe Vector("0 rows", "nosuchthing: Not this.")
  }

  it should "print the code of login with its password redacted, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val ran = run(
      anonymous - "MWX_WIKI" + ("MWX_LGPASSWORD" -> "env-p4ssword"),
      backend,
      "login",
      "lgname=ExampleBot",
      "--print-code"
    )
    ran.status shouldBe ExitStatus.Ok
    ran.io.outText.head shouldBe "LoginParams() // Log in and get authentication cookies."
    ran.io.outText should contain("""  .password("<redacted>") // Password.""")
    (ran.io.outText ++ ran.io.errText).mkString should not include "env-p4ssword"
    backend.sent shouldBe empty
  }

  it should "refuse whoami with --check or --print-code, sending nothing" in {
    for option <- Vector("--check", "--print-code") do
      val backend = ScriptedBackend.sync()
      val ran = run(withCredentials, backend, "whoami", option)
      ran.status shouldBe ExitStatus.Usage
      ran.io.errText shouldBe Vector("mwx: whoami does not take --check or --print-code")
      ran.io.outText shouldBe empty
      backend.sent shouldBe empty
  }

  it should "say whoami did not log in with --no-login though credentials are set" in {
    val backend = ScriptedBackend.sync(userInfoStep)
    val ran = run(withCredentials, backend, "whoami", "--no-login")
    backend.assertExhausted()
    ran.status shouldBe ExitStatus.Ok
    ran.io.errText shouldBe Vector(Run.NoLoginView)
    ran.io.outText should contain("anonymous: yes")
    (ran.io.outText ++ ran.io.errText).mkString should not include TestSession.Password
  }
