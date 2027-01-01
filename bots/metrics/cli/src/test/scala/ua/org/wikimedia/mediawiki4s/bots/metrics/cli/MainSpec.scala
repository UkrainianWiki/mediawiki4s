package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.io.{
  ByteArrayInputStream,
  ByteArrayOutputStream,
  InputStream,
  PipedInputStream,
  PipedOutputStream,
  PrintStream
}
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest}
import java.net.{ConnectException, URI}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.ZoneOffset
import java.util.concurrent.{CompletableFuture, ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import sttp.capabilities.Effect
import sttp.client4.testing.SyncBackendStub
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.model.HeaderNames
import sttp.monad.{IdentityMonad, MonadError}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{HistoryChoice, WikiRefused}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{AffiliateFiles, Options, TargetsFile}
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.ui.Serving
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Site}
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.dumps.DumpSource
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend

class MainSpec extends AnyFlatSpec with Matchers with Eventually:

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(30, Seconds))

  private val Contact =
    Map("MEDIAWIKI4S_USER_AGENT" -> "ExampleBot/1.0 (https://example.org/ExampleBot)")

  /** A User-Agent that somebody set without a way to reach them. */
  private val NoContact = Map("MEDIAWIKI4S_USER_AGENT" -> "ExampleBot/1.0")

  /** A register whose one activity names a wiki that is not Wikimedia's. */
  private def options(): Options =
    val dir = Files.createTempDirectory("metrics")
    val register = Files.writeString(
      dir.resolve("activities.tsv"),
      "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\n" +
        "a\tA\tp\t2025-01-01\t2025-01-02\txx.wikipeda\tcategory\tExample\n",
      UTF_8
    )
    Options(
      2025,
      register,
      None,
      None,
      None,
      Some(ZoneOffset.UTC),
      dir.resolve("report"),
      dir.resolve("cache"),
      keep = false,
      None,
      Labels.English,
      HistoryChoice.Off,
      replicas = true
    )

  private val Dumps = "MEDIAWIKI4S_DUMPS"

  /** The source by `env`, but never a folder that this machine has mounted. */
  private def source(env: Map[String, String]): DumpSource =
    env.get(Dumps).fold(DumpSource.site(env))(_ => DumpSource.fromEnv(env))

  private def run(of: Options, env: Map[String, String]): (ExitStatus, Vector[String]) =
    val told = ConcurrentLinkedQueue[String]()
    val status = Main.run(of, env, source, () => ScriptedBackend.sync(), told.add(_): Unit)
    (status, told.asScala.toVector)

  "A run" should "send nothing to a host that is not Wikimedia's, and tell the activity" in {
    val asked = options()
    val (status, told) = run(asked, Contact)
    status shouldBe ExitStatus.Failed
    told should contain("a: not counted: NotAWikimediaWiki")
    Files.exists(asked.out.resolve("notes.txt")) shouldBe true
  }

  it should "escape in what it tells what would act on the terminal" in {
    val asked = options()
    val text = Files.readString(asked.register, UTF_8)
    Files.writeString(asked.register, text.replace("a\tA", "a\u001b[2J\u202e\tA"), UTF_8)
    val (_, told) = run(asked, Contact)
    told should contain("a\\u001b[2J\\u202e: not counted: NotAWikimediaWiki")
    told.mkString should not include "\u001b"
  }

  it should "tell how to mend targets without years in a line that can be copied" in {
    val asked = options()
    def file(name: String, lines: String*) =
      Files.writeString(asked.register.resolveSibling(name), lines.mkString("", "\n", "\n"), UTF_8)
    val targets = file("targets.tsv", "metric\tprogramme\ttarget\tbasis", "files\t\t5\t")
    val files = AffiliateFiles(
      file("programmes.tsv", "programme\tname\tdirection\toverlap", "p\tP\td\t"),
      file(
        "directions.tsv",
        "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to",
        "d\tD\t\t\t\t"
      ),
      Some(TargetsFile(targets, None))
    )
    val (status, told) = run(asked.copy(affiliate = Some(files)), Contact)
    status shouldBe ExitStatus.Usage
    val line = told.find(_.contains("no column year")).get
    line should include("targets.tsv")
    line should endWith(
      "as in \"2026 files contests 500 method\", with a tab, not a space, between the parts"
    )
    line should not include "\\u"
  }

  it should "be refused when the site has no history files, asking no wiki" in {
    val asked = options().copy(history = HistoryChoice.Newest)
    val listing = "https://dumps.wikimedia.org/other/mediawiki_history/"
    val site = HistorySite(Map(listing -> HistorySite.page()))
    val cache = Map("XDG_CACHE_HOME" -> asked.cache.toString)
    val told = ConcurrentLinkedQueue[String]()
    val status = Main.run(asked, Contact ++ cache, source, () => site.backend, told.add(_): Unit)
    status shouldBe ExitStatus.Usage
    told.asScala.toVector shouldBe Vector(
      "the site lists no history files: run with --no-history to ask the wikis instead"
    )
    site.requests shouldBe Vector(listing)
    Files.exists(asked.out) shouldBe false
  }

  private val WithoutHistory = "run with --no-history to ask the wikis instead"

  it should "read the history files of the folder that the environment names, and no other" in {
    val asked = options().copy(history = HistoryChoice.Newest)
    val dumps = Files.createTempDirectory("dumps")
    val (status, told) = run(asked, Contact + (Dumps -> dumps.toString))
    status shouldBe ExitStatus.Usage
    told shouldBe Vector(
      s"${dumps.resolve("other").resolve("mediawiki_history")} is not there: $WithoutHistory"
    )
    Files.exists(asked.out) shouldBe false
  }

  it should "be refused when the environment names no folder, but not without history files" in {
    val asked = options().copy(history = HistoryChoice.Newest)
    val wrong = Contact + (Dumps -> "no-such-folder")
    val told = ConcurrentLinkedQueue[String]()
    Main.run(asked, wrong, source, () => fail("a backend was made"), told.add(_): Unit) shouldBe
      ExitStatus.Usage
    told.asScala.toVector shouldBe Vector(
      s"MEDIAWIKI4S_DUMPS names no folder: no-such-folder: set it right, or $WithoutHistory"
    )
    Files.exists(asked.out) shouldBe false
    val (_, without) = run(asked.copy(history = HistoryChoice.Off), wrong)
    without should contain("a: not counted: NotAWikimediaWiki")
  }

  it should "be refused when the tunnel to the replicas does not read, unless they are off" in {
    val wrong = Contact + ("MEDIAWIKI4S_REPLICA_TUNNEL" -> "ukwiki")
    val asked = options()
    val (status, told) = run(asked, wrong)
    status shouldBe ExitStatus.Usage
    told should have size 1
    told.head should startWith("MEDIAWIKI4S_REPLICA_TUNNEL does not read")
    Files.exists(asked.out) shouldBe false
    val (_, without) = run(asked.copy(replicas = false), wrong)
    without should contain("a: not counted: NotAWikimediaWiki")
  }

  private def open(site: Site) =
    Counting.opening(
      Some(Credentials.BotPassword("ExampleBot@example", "example")),
      UserAgent.from(Contact),
      ScriptedBackend.sync(),
      _ => ()
    )(site)

  "Opening a wiki" should "refuse a host that is not Wikimedia's, as a refused wiki" in {
    val refused = intercept[WikiRefused](open(Site.wikimediaWiki("xx.wikipeda")))
    SafeError.describe(refused) shouldBe "NotAWikimediaWiki"
  }

  it should "log in to no address that is not https, whatever wiki it is" in {
    for url <- Vector("http://xx.wikipedia.org", "//xx.wikipedia.org") do
      val refused = intercept[WikiRefused](open(Site.wikimedia("xxwiki", url)))
      SafeError.describe(refused) shouldBe "NotHttps"
  }

  "A run" should "be refused for a User-Agent without a contact, writing nothing" in {
    val asked = options()
    val (status, told) = run(asked, NoContact)
    status shouldBe ExitStatus.Usage
    told.mkString should include("MEDIAWIKI4S_USER_AGENT")
    Files.exists(asked.out) shouldBe false
  }

  it should "be refused when an input file has an error" in {
    val asked = options()
    val (status, _) = run(asked.copy(register = Path.of("no-such-file.tsv")), Contact)
    status shouldBe ExitStatus.Usage
    Files.exists(asked.out) shouldBe false
  }

  /** A backend whose every request waits until its thread is interrupted. */
  private final class Waiting extends Backend[Identity]:
    val asked: CountDownLatch = CountDownLatch(1)
    val closed: CountDownLatch = CountDownLatch(1)
    val monad: MonadError[Identity] = IdentityMonad
    val agents: ConcurrentLinkedQueue[String] = ConcurrentLinkedQueue()
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      agents.addAll(request.headers(HeaderNames.UserAgent).asJava): Unit
      asked.countDown()
      Thread.sleep(Long.MaxValue)
      throw IllegalStateException("it waits for ever")
    def close(): Unit = closed.countDown()

  /** `metrics ui` on a folder of its own, serving in a thread of its own. Each line it tells goes
    * through `terminal` first.
    */
  private final class Page(
      env: Map[String, String],
      browser: Boolean,
      in: InputStream,
      backend: () => Backend[Identity],
      terminal: String => Unit = _ => ()
  ):
    val dir: Path = Files.createTempDirectory("metrics")
    private val bytes = ByteArrayOutputStream()
    private val hooks = ConcurrentLinkedQueue[() => Unit]()
    private val waiting = CountDownLatch(1)
    val opened: ConcurrentLinkedQueue[URI] = ConcurrentLinkedQueue()
    val told: ConcurrentLinkedQueue[String] = ConcurrentLinkedQueue()

    private val surroundings = Serving.Surroundings(
      in,
      PrintStream(bytes, true, UTF_8),
      opened.add(_): Unit,
      hook =>
        hooks.add(hook): Unit
        waiting.countDown()
    )
    private val ended = CompletableFuture.supplyAsync(() =>
      Main.serve(
        Invocation.Ui(dir, browser),
        env + ("XDG_CACHE_HOME" -> dir.resolve("cache").toString),
        source,
        backend,
        line =>
          terminal(line)
          told.add(line): Unit
        ,
        surroundings
      )
    )

    def stdout: String = bytes.toString(UTF_8)
    def status: Option[ExitStatus] = ended.get(WaitSeconds, TimeUnit.SECONDS)
    def hasEnded: Boolean = ended.isDone

    /** Once it serves. */
    lazy val address: URI =
      waiting.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
      URI.create(told.peek().stripPrefix("metrics ui: "))

    /** What a signal does to the process. */
    def exit(): Unit = hooks.asScala.foreach(_())

    def json(path: String): ujson.Value = sent(HttpRequest.newBuilder(address.resolve(path)))

    def post(path: String, body: String): ujson.Value =
      sent(
        HttpRequest
          .newBuilder(address.resolve(path))
          .header("Content-Type", "application/json")
          .POST(BodyPublishers.ofString(body, UTF_8))
      )

    private def sent(request: HttpRequest.Builder): ujson.Value =
      Using.resource(HttpClient.newHttpClient())(client =>
        ujson.read(client.send(request.build(), BodyHandlers.ofString(UTF_8)).body)
      )

  private val WaitSeconds = 30L
  private val IdleMillis = 300L

  private def ended: InputStream = ByteArrayInputStream(Array.emptyByteArray)

  /** A register whose one activity is read from a wiki. */
  private val OfAWiki =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\n" +
      "a\tA\tp\t2025-01-01\t2025-01-02\txx.wikipedia\tcategory\tExample\n"

  "The page" should "count without a contact, with the project's page as one" in {
    for unset <- Vector(Map.empty, Map("MEDIAWIKI4S_USER_AGENT" -> " ")) do
      val page = Page(unset, browser = true, ended, () => fail("a backend was made"))
      page.json("api/project")("cannotCount") shouldBe ujson.Null
      page.exit()
      page.status shouldBe None
      val agent = Counting.agent(unset)
      agent.hasContact shouldBe true
      agent.value should fullyMatch regex
        """mediawiki4s-metrics/\S+ \(https://github\.com/UkrainianWiki/mediawiki4s\)"""
  }

  it should "name the project's page to the wikis that such a count asks" in {
    val waiting = Waiting()
    val page = Page(Map.empty, browser = true, ended, () => waiting)
    page.address
    Files.writeString(page.dir.resolve("activities.tsv"), OfAWiki, UTF_8)
    page.post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
    waiting.asked.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
    page.post("api/runs/current/stop", "{}")
    waiting.closed.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
    waiting.agents.asScala.toVector.distinct shouldBe
      Vector(Counting.agent(Map.empty).value)
    page.exit()
    page.status shouldBe None
  }

  /** Gives the project of the page an address of the report of 2025. */
  private def published(page: Page): Unit =
    page.address
    Files.writeString(
      page.dir.resolve("project.json"),
      """{"zone": "UTC", "language": "en",
        |"links": {"reports": {"2025": "https://meta.wikimedia.org/wiki/Report_2025"}}}""".stripMargin,
      UTF_8
    ): Unit

  it should "read a published report from its wiki" in {
    val backend = SyncBackendStub.whenAnyRequest.thenRespondAdjust(
      """{"batchcomplete":true,"query":{"pages":[{"ns":0,"title":"Report 2025","missing":true}]}}"""
    )
    val page = Page(Contact, browser = true, ended, () => backend)
    published(page)
    val read = page.post("api/reports/2025/published/read", "{}")
    read("state").str shouldBe "failed"
    read("problem")("reason").str shouldBe "gone"
    page.exit()
  }

  it should "end such a reading with the page, its backend closed and nothing told" in {
    val waiting = Waiting()
    val page = Page(Contact, browser = true, ended, () => waiting)
    published(page)
    val asking =
      CompletableFuture.supplyAsync(() => page.post("api/reports/2025/published/read", "{}"))
    waiting.asked.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
    page.exit()
    waiting.closed.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
    waiting.agents.asScala.toVector shouldBe Contact.values.toVector
    page.status shouldBe None
    asking.exceptionally(_ => ujson.Null).get(WaitSeconds, TimeUnit.SECONDS): Unit
    page.told should have size 1
  }

  it should "keep a User-Agent that the person set" in {
    Counting.agent(Contact) shouldBe UserAgent.from(Contact)
  }

  it should "open with a User-Agent that has no contact, and say that it cannot count" in {
    val named = Map("MEDIAWIKI4S_USER_AGENT" -> "ExampleBot/1.0")
    val page = Page(named, browser = true, ended, () => fail("a backend was made"))
    page.json("api/project")("cannotCount").str shouldBe
      "set MEDIAWIKI4S_USER_AGENT with an operator contact"
    page.exit()
    page.status shouldBe None
  }

  it should "count with a contact, and with the project's when none is set" in {
    for env <- Vector(Contact, Map.empty[String, String]) do
      val page = Page(env, browser = true, ended, () => fail("a backend was made"))
      page.json("api/project")("cannotCount") shouldBe ujson.Null
      page.exit()
      page.status shouldBe None
  }

  it should "be opened in the browser and outlast an input at its end" in {
    val page = Page(Contact, browser = true, ended, () => fail("a backend was made"))
    page.address
    Thread.sleep(IdleMillis)
    page.hasEnded shouldBe false
    page.json("api/runs/current")("state").str shouldBe "idle"
    page.opened.asScala.toVector shouldBe Vector(page.address)
    page.stdout shouldBe empty
    page.exit()
    page.status shouldBe None
  }

  it should "without a browser print its address alone and end well with its input" in {
    val writer = PipedOutputStream()
    val page =
      Page(Contact, browser = false, PipedInputStream(writer), () => fail("a backend was made"))
    page.json("api/runs/current")("state").str shouldBe "idle"
    writer.close()
    page.status shouldBe Some(ExitStatus.Ok)
    page.stdout shouldBe s"${page.address}\n"
    page.opened.asScala shouldBe empty
    a[ConnectException] should be thrownBy page.json("api/project")
  }

  it should "tell whether the history files come from a folder, also from one that is not there" in {
    val dumps = Files.createTempDirectory("dumps").toString
    for (of, isFolder) <- Vector("site" -> false, dumps -> true, "no-such-folder" -> true) do
      val page = Page(Contact + (Dumps -> of), true, ended, () => fail("a backend was made"))
      page.json("api/project")("fromFolder").bool shouldBe isFolder
      page.exit()
  }

  it should "end with its input also while a count runs" in {
    val writer = PipedOutputStream()
    val waiting = Waiting()
    val page = Page(Contact, browser = false, PipedInputStream(writer), () => waiting)
    Files.writeString(page.dir.resolve("activities.tsv"), OfAWiki, UTF_8)
    page.post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
    waiting.asked.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
    writer.close()
    page.status shouldBe Some(ExitStatus.Ok)
    page.stdout shouldBe s"${page.address}\n"
  }

  it should "give each count a backend of its own, closed also when the count is stopped" in {
    val made = ConcurrentLinkedQueue[Waiting]()
    val page = Page(
      Contact,
      browser = true,
      ended,
      () =>
        val waiting = Waiting()
        made.add(waiting): Unit
        waiting
    )
    page.address
    made.asScala shouldBe empty
    Files.writeString(page.dir.resolve("activities.tsv"), OfAWiki, UTF_8)
    for count <- 1 to 2 do
      page.post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
      eventually(made.size shouldBe count)
      val backend = made.asScala.last
      backend.asked.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
      backend.closed.getCount shouldBe 1
      page.post("api/runs/current/stop", "{}")
      backend.closed.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
      eventually(page.json("api/runs/current")("ended") shouldBe ujson.Str("stopped"))
    Files.exists(page.dir.resolve("report-2025")) shouldBe false
    page.exit()
  }

  it should "tell the lines of a count on the standard error too" in {
    val page = Page(Contact, browser = true, ended, () => ScriptedBackend.sync())
    val register = OfAWiki.replace("xx.wikipedia", "xx.wikipeda")
    Files.writeString(page.dir.resolve("activities.tsv"), register, UTF_8)
    page.post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
    eventually(page.json("api/runs/current")("ended") shouldBe ujson.Str("incomplete"))
    page.told.asScala should contain("a: not counted: NotAWikimediaWiki")
    page.stdout shouldBe empty
    page.exit()
  }

  it should "let a person skip an activity while the terminal takes no line, and keep their order" in {
    val shut = CountDownLatch(1)
    val waiting = Waiting()
    val page = Page(
      Contact,
      browser = true,
      ended,
      () => waiting,
      line => if line.startsWith("a: not counted") then shut.await()
    )
    page.address
    val refused = OfAWiki.replace("xx.wikipedia", "xx.wikipeda")
    val asked = OfAWiki.linesIterator.toVector.last.replace("a\tA", "b\tB")
    Files.writeString(page.dir.resolve("activities.tsv"), s"$refused$asked\n", UTF_8)
    page.post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
    waiting.asked.await(WaitSeconds, TimeUnit.SECONDS) shouldBe true
    try
      eventually(page.json("api/runs/current")("activities")(0)("state").str shouldBe "failed")
      val skipped =
        CompletableFuture.supplyAsync(() =>
          page.post("api/runs/current/skip", """{"activity": "b"}""")
        )
      skipped.get(WaitSeconds, TimeUnit.SECONDS)("activities")(1)("state").str shouldBe "skipped"
      withClue("the count does not wait for the terminal for ever: ")(
        eventually(page.json("api/runs/current")("ended").str shouldBe "nothing-counted")
      )
      page.told.asScala.count(_.contains("not counted")) shouldBe 0
    finally shut.countDown()
    eventually(
      page.told.asScala.toVector.filter(_.contains("not counted")) shouldBe
        Vector("a: not counted: NotAWikimediaWiki", "b: not counted: skipped")
    )
    page.exit()
  }

  it should "tell why a count has no history files when the environment names no folder" in {
    val page = Page(
      Contact + (Dumps -> "no-such-folder"),
      browser = true,
      ended,
      () => fail("a backend was made")
    )
    page.address
    Files.writeString(page.dir.resolve("activities.tsv"), OfAWiki, UTF_8)
    page.post("api/runs", """{"year": 2025, "keep": false, "history": true}""")
    eventually(page.json("api/runs/current")("ended") shouldBe ujson.Str("no-history"))
    page.json("api/runs/current")("messages").arr.map(_.str).toVector shouldBe Vector(
      s"MEDIAWIKI4S_DUMPS names no folder: no-such-folder: set it right, or $WithoutHistory"
    )
    page.exit()
  }

  it should "escape in what it tells what would act on the terminal" in {
    val page = Page(Contact, browser = true, ended, () => ScriptedBackend.sync())
    val register = OfAWiki.replace("xx.wikipedia", "xx.wikipeda").replace("a\tA", "a\u001b[2J\tA")
    Files.writeString(page.dir.resolve("activities.tsv"), register, UTF_8)
    page.post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
    eventually(page.json("api/runs/current")("ended") shouldBe ujson.Str("incomplete"))
    page.told.asScala should contain("a\\u001b[2J: not counted: NotAWikimediaWiki")
    page.exit()
  }

  it should "be refused for a folder that is not there" in {
    val told = ConcurrentLinkedQueue[String]()
    val missing = Files.createTempDirectory("metrics").resolve("missing")
    val status = Main.serve(
      Invocation.Ui(missing, browser = true),
      Contact,
      source,
      () => fail("a backend was made"),
      told.add(_): Unit,
      Serving.Surroundings(ended, System.out, _ => fail("opened"), _ => fail("served"))
    )
    status shouldBe Some(ExitStatus.Usage)
    told.asScala.toVector shouldBe Vector(s"there is no folder \"$missing\"")
  }
