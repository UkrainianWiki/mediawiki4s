package ua.org.wikimedia.mediawiki4s.codegen

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{ResponseStub, StubBody, SyncBackendStub}
import sttp.model.StatusCode

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.Using

class ScanSnapshotSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val Today = LocalDate.parse("2026-12-18")
  private val ScanEndpoint = Some("http://localhost:8090/api.php")
  private val Agent = "ExampleBot/1.0 (https://example.org/ExampleBot)"

  private val temp = TempDirs()

  override protected def afterAll(): Unit = temp.deleteAll()

  // the wiki

  /** A module object of source `MediaWiki` whose one parameter selects the given submodules. */
  private def mod(path: String, submodules: (String, String)*): ujson.Value =
    ujson.Obj(
      "path" -> path,
      "name" -> path.split('+').last,
      "prefix" -> "",
      "source" -> "MediaWiki",
      "parameters" -> ujson.Arr(
        ujson.Obj(
          "index" -> 1,
          "name" -> "module",
          "type" -> ujson.Arr.from(submodules.map((name, _) => ujson.Str(name))),
          "submodules" -> ujson.Obj.from(submodules.map((name, p) => name -> ujson.Str(p)))
        )
      )
    )

  private def json(value: ujson.Value, code: StatusCode = StatusCode.Ok): Response[StubBody] =
    ResponseStub.adjust(ujson.write(value), code)

  private def siteinfo(generator: String): ujson.Value =
    ujson.Obj("query" -> ujson.Obj("general" -> ujson.Obj("generator" -> generator)))

  private def paraminfo(modules: ujson.Value*): ujson.Value =
    ujson.Obj("paraminfo" -> ujson.Obj("modules" -> ujson.Arr.from(modules)))

  private val BadValue = ujson.read("""{"error":{"code":"badvalue","info":"x"}}""")

  /** A stub wiki that keeps every request it receives. */
  private final class FakeWiki(answer: Map[String, String] => Response[StubBody]):
    val requests: ArrayBuffer[GenericRequest[?, ?]] = ArrayBuffer.empty
    def recorded: Vector[Map[String, String]] = requests.toVector.map(_.uri.paramsMap)
    val backend: SyncBackend = SyncBackendStub.whenRequestMatchesPartial { case request =>
      requests += request
      answer(request.uri.paramsMap)
    }

  /** Answers siteinfo with `generator`, the wildcard with `wildcard`, any other paraminfo with the
    * modules of `others` it asks for, and with `badvalue` a request that names one of `broken`.
    */
  private def wiki(
      generator: String,
      wildcard: Seq[ujson.Value],
      others: Seq[ujson.Value] = Seq.empty,
      broken: Set[String] = Set.empty
  ): FakeWiki =
    val byPath = (wildcard ++ others).map(m => m("path").str -> m).toMap
    FakeWiki { params =>
      (params.get("action"), params.get("modules")) match
        case (Some("query"), _)                        => json(siteinfo(generator))
        case (Some("paraminfo"), Some("main|main+**")) => json(paraminfo(wildcard*))
        case (Some("paraminfo"), Some(list))           =>
          val asked = list.split('|').toSeq
          if asked.exists(broken) then json(BadValue)
          else json(paraminfo(asked.flatMap(byPath.get)*))
        case _ => json(ujson.Obj(), StatusCode.BadRequest)
    }

  private val main = mod("main", "query" -> "query")
  private val query = mod("query", "list" -> "query+allpages", "meta" -> "query+broken")
  private val allpages = mod("query+allpages")
  private val broken = mod("query+broken")

  private def stub(generator: String): FakeWiki =
    wiki(generator, Seq(main, query), Seq(allpages, broken), broken = Set("query+broken"))

  // the repository

  private def copyTree(from: Path, to: Path): Unit =
    Using.resource(Files.walk(from))(_.iterator().asScala.toVector).foreach { p =>
      val target = to.resolve(from.relativize(p).toString)
      if Files.isDirectory(p) then Files.createDirectories(target)
      else Files.copy(p, target)
    }

  /** A temporary repository root holding a copy of the golden set as `snapshots/sample`. */
  private def tempRepo(): Path =
    val root = temp.create("scan-snapshot-spec")
    val golden = Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    copyTree(golden, root.resolve("snapshots/sample"))
    root

  /** Every regular file under `dir`, relative to it, with `/` between names, sorted. */
  private def filesUnder(dir: Path): Vector[String] =
    if !Files.isDirectory(dir) then Vector.empty
    else
      Using
        .resource(Files.walk(dir))(_.iterator().asScala.toVector)
        .filter(Files.isRegularFile(_))
        .map(p => dir.relativize(p).iterator().asScala.mkString("/"))
        .sorted

  /** Every regular file under `dir` with its bytes as text. */
  private def contents(dir: Path): Map[String, String] =
    filesUnder(dir).map(f => f -> Files.readString(dir.resolve(f))).toMap

  /** Runs `scanCrawl`, returning what it printed. */
  private def scanCrawl(
      root: Path,
      version: String,
      endpoint: Option[String],
      env: Map[String, String],
      fake: FakeWiki
  ): String =
    val out = ByteArrayOutputStream()
    Console.withOut(out)(Main.scanCrawl(root, version, endpoint, env, fake.backend, Today))
    out.toString(StandardCharsets.UTF_8)

  private val Paraminfo135 = "target/version-scan/1.35/paraminfo"

  "ScanSnapshot" should "write only under target/version-scan/{version}/paraminfo, with no set.json" in {
    val root = tempRepo()
    val before = contents(root.resolve("snapshots"))
    val printed = scanCrawl(root, "1.35", ScanEndpoint, Map.empty, stub("MediaWiki 1.35.14"))
    filesUnder(root).filterNot(_.startsWith("snapshots/")) shouldBe Vector(
      s"$Paraminfo135/modules/main.json",
      s"$Paraminfo135/modules/query+allpages.json",
      s"$Paraminfo135/modules/query.json",
      s"$Paraminfo135/scan.json"
    )
    contents(root.resolve("snapshots")) shouldBe before
    filesUnder(root).exists(_.endsWith("set.json")) shouldBe true
    filesUnder(root.resolve("target")).exists(_.endsWith("set.json")) shouldBe false
    filesUnder(root.resolve("target")).exists(_.endsWith("manifest.json")) shouldBe false
    printed shouldBe
      s"$Paraminfo135: 3 modules of MediaWiki 1.35.14; 1 failures; 0 repairs\n"

    val manifest = ujson.read(Files.readString(root.resolve(s"$Paraminfo135/scan.json")))
    manifest shouldBe ujson.Obj(
      "date" -> "2026-12-18",
      "droppedKeys" -> ujson.Arr(),
      "failures" -> ujson.Arr(
        ujson.Obj(
          "message" -> "the wiki answered with badvalue",
          "what" -> "paraminfo of query+broken"
        )
      ),
      "mediawiki" -> "1.35.14",
      "modules" -> ujson.Arr("main", "query", "query+allpages"),
      "repairs" -> ujson.Arr(),
      "version" -> "1.35"
    )
    // the module files as a set's snapshot keeps them
    Files.readString(root.resolve(s"$Paraminfo135/modules/main.json")) shouldBe
      Snapshot.render(Snapshot.normalise(main).kept)
  }

  it should "replace the folder whole on a second crawl" in {
    val root = tempRepo()
    scanCrawl(root, "1.35", ScanEndpoint, Map.empty, stub("MediaWiki 1.35.14"))
    val stray = root.resolve(s"$Paraminfo135/modules/query+gone.json")
    Files.writeString(stray, "{}")
    Files.writeString(root.resolve(s"$Paraminfo135/notes.txt"), "x")
    val fewer = wiki("MediaWiki 1.35.14", Seq(mod("main")))
    scanCrawl(root, "1.35", ScanEndpoint, Map.empty, fewer)
    filesUnder(root.resolve(Paraminfo135)) shouldBe Vector("modules/main.json", "scan.json")
  }

  it should "leave generate to the sets of snapshots/" in {
    val crawled = tempRepo()
    val plain = tempRepo()
    Main.generate(plain) shouldBe empty
    scanCrawl(crawled, "1.35", ScanEndpoint, Map.empty, stub("MediaWiki 1.35.14"))
    Main.generate(crawled) shouldBe empty
    val generated = contents(crawled).filterNot((file, _) => file.startsWith("target/"))
    generated shouldBe contents(plain)
  }

  it should "refuse a version that would leave target/version-scan" in {
    val root = tempRepo()
    Seq("../snapshots/core", "1.26", "1.49", "1.35/..", "1.35/../1.36", "", "1.3", "1.350", " 1.35")
      .foreach { v =>
        withClue(v) {
          val e = the[CrawlError] thrownBy ScanPaths.of(root, v)
          e.getMessage should include("not a version of the scan")
        }
      }
    ScanPaths.of(root, "1.27") shouldBe root.resolve("target/version-scan/1.27")
    ScanPaths.of(root, "1.48") shouldBe root.resolve("target/version-scan/1.48")
    ScanPaths.root(root) shouldBe root.resolve("target/version-scan")
    ScanPaths.requireVersion("1.39") shouldBe "1.39"

    val idle = stub("MediaWiki 1.35.14")
    the[CrawlError] thrownBy scanCrawl(root, "../x", ScanEndpoint, Map.empty, idle)
    idle.requests shouldBe empty
    Files.exists(root.resolve("target")) shouldBe false
  }

  it should "refuse a wiki that reports another version" in {
    val root = tempRepo()
    Seq("MediaWiki 1.43.14", "MediaWiki 1.350.0", "MediaWiki 1.3.5").foreach { generator =>
      withClue(generator) {
        val e = the[CrawlError] thrownBy
          scanCrawl(root, "1.35", ScanEndpoint, Map.empty, stub(generator))
        e.getMessage shouldBe
          s"the wiki reports MediaWiki ${generator.stripPrefix("MediaWiki ")}, not 1.35"
      }
    }
    Files.exists(root.resolve("target")) shouldBe false
  }

  it should "refuse a wiki that reports another version after a failed paraminfo of main" in {
    val root = tempRepo()
    val mainFails = FakeWiki { params =>
      if params.get("action").contains("query") then json(siteinfo("MediaWiki 1.43.14"))
      else json(BadValue)
    }
    the[CrawlError] thrownBy scanCrawl(root, "1.35", ScanEndpoint, Map.empty, mainFails)
    Files.exists(root.resolve("target")) shouldBe false
  }

  it should "refuse an endpoint that is not on a loopback host, before any request" in {
    val root = tempRepo()
    val idle = stub("MediaWiki 1.35.14")
    Seq(
      "https://example.org/w/api.php",
      "http://localhost.example.org/api.php",
      "http://localhost@example.org/api.php"
    ).foreach { endpoint =>
      withClue(endpoint) {
        (the[CrawlError] thrownBy scanCrawl(
          root,
          "1.35",
          Some(endpoint),
          Map.empty,
          idle
        )).getMessage should include("loopback")
      }
    }
    idle.requests shouldBe empty
    Files.exists(root.resolve("target")) shouldBe false
  }

  it should "take the endpoint from the argument, else the scan's port, never the container's URL" in {
    val root = tempRepo()
    val default = stub("MediaWiki 1.35.14")
    scanCrawl(root, "1.35", None, Map.empty, default)
    default.requests.map(r => (r.uri.host, r.uri.port)).distinct shouldBe
      Seq((Some("localhost"), Some(8090)))
    default.requests.map(_.headers.filter(_.is("User-Agent")).map(_.value)).distinct shouldBe
      Seq(Seq(Main.ProjectAgent))

    // the everyday wiki's URL, as the container's `env` sets it, is ignored
    val everyday = Map(
      "MEDIAWIKI4S_CONTAINER_URL" -> "http://127.0.0.1:8080/api.php",
      "MEDIAWIKI4S_USER_AGENT" -> Agent
    )
    val ignored = stub("MediaWiki 1.35.14")
    scanCrawl(root, "1.35", None, everyday, ignored)
    ignored.requests.map(r => (r.uri.host, r.uri.port)).distinct shouldBe
      Seq((Some("localhost"), Some(8090)))
    ignored.requests.map(_.headers.filter(_.is("User-Agent")).map(_.value)).distinct shouldBe
      Seq(Seq(Agent))

    val port = everyday + ("MEDIAWIKI4S_SCAN_PORT" -> "9090")
    val fromPort = stub("MediaWiki 1.35.14")
    scanCrawl(root, "1.35", None, port, fromPort)
    fromPort.requests.map(r => (r.uri.host, r.uri.port)).distinct shouldBe
      Seq((Some("localhost"), Some(9090)))

    val fromArgument = stub("MediaWiki 1.35.14")
    scanCrawl(root, "1.35", Some("http://localhost:8181/api.php"), port, fromArgument)
    fromArgument.requests.map(r => (r.uri.host, r.uri.port)).distinct shouldBe
      Seq((Some("localhost"), Some(8181)))

    val idle = stub("MediaWiki 1.35.14")
    Seq("", "0", "65536", "80a", "8090/x", "example.org:80").foreach { bad =>
      withClue(bad) {
        (the[CrawlError] thrownBy scanCrawl(
          root,
          "1.35",
          None,
          Map("MEDIAWIKI4S_SCAN_PORT" -> bad),
          idle
        )).getMessage should include("MEDIAWIKI4S_SCAN_PORT")
      }
    }
    idle.requests shouldBe empty
  }

  "crawlTolerant" should "record a module paraminfo refuses and read the rest" in {
    val fake = stub("MediaWiki 1.35.14")
    val crawl = Crawler.crawlTolerant(
      uri"http://localhost:8090/api.php",
      Agent,
      fake.backend,
      CrawlLimits.Scan
    )
    crawl.mediawiki shouldBe Some("1.35.14")
    crawl.modules.map(_("path").str) shouldBe Vector("main", "query", "query+allpages")
    crawl.failures shouldBe
      Vector(CrawlFailure("paraminfo of query+broken", "the wiki answered with badvalue"))
    // the batch, then each module alone; no help is asked
    fake.recorded.map(_.get("modules")) shouldBe Vector(
      None,
      Some("main|main+**"),
      Some("query+allpages|query+broken"),
      Some("query+allpages"),
      Some("query+broken")
    )
    fake.recorded.flatMap(_.get("helpformat")).distinct shouldBe Vector("none")
  }

  it should "record a module a batch leaves out, asking it alone" in {
    val fake = wiki("MediaWiki 1.35.14", Seq(main, query), Seq(allpages))
    val crawl = Crawler.crawlTolerant(
      uri"http://localhost:8090/api.php",
      Agent,
      fake.backend,
      CrawlLimits.Scan
    )
    crawl.modules.map(_("path").str) shouldBe Vector("main", "query", "query+allpages")
    crawl.failures.map(_.what) shouldBe Vector("paraminfo of query+broken")
    crawl.failures.map(_.message) shouldBe Vector("the reply does not hold it")
    fake.recorded.flatMap(_.get("modules")).count(_ == "query+broken") shouldBe 1
  }

  it should "fail the whole crawl when siteinfo fails" in {
    val noVersion = FakeWiki(_ => json(siteinfo("SomethingElse 1.0")))
    Crawler.crawlTolerant(
      uri"http://localhost:8090/api.php",
      Agent,
      noVersion.backend,
      CrawlLimits.Scan
    ) shouldBe TolerantCrawl(
      None,
      Vector.empty,
      Vector(CrawlFailure("siteinfo", "no MediaWiki version in generator SomethingElse 1.0"))
    )
    noVersion.requests should have size 1

    val unavailable = FakeWiki(_ => json(ujson.Obj(), StatusCode.ServiceUnavailable))
    Crawler.crawlTolerant(
      uri"http://localhost:8090/api.php",
      Agent,
      unavailable.backend,
      CrawlLimits.Scan
    ) shouldBe
      TolerantCrawl(None, Vector.empty, Vector(CrawlFailure("siteinfo", "HTTP 503")))
  }

  it should "ask main alone when the wildcard request fails, and read on from it" in {
    val byPath = Seq(main, query, allpages, broken).map(m => m("path").str -> m).toMap
    val wildcardFails = FakeWiki { params =>
      (params.get("action"), params.get("modules")) match
        case (Some("query"), _)                        => json(siteinfo("MediaWiki 1.35.14"))
        case (Some("paraminfo"), Some("main|main+**")) => json(BadValue)
        case (Some("paraminfo"), Some(list))           =>
          json(paraminfo(list.split('|').toSeq.flatMap(byPath.get)*))
        case _ => json(ujson.Obj(), StatusCode.BadRequest)
    }
    val crawl = Crawler.crawlTolerant(
      uri"http://localhost:8090/api.php",
      Agent,
      wildcardFails.backend,
      CrawlLimits.Scan
    )
    crawl.mediawiki shouldBe Some("1.35.14")
    crawl.modules.map(_("path").str) shouldBe
      Vector("main", "query", "query+allpages", "query+broken")
    crawl.failures shouldBe empty
    wildcardFails.recorded.map(_.get("modules")) shouldBe Vector(
      None,
      Some("main|main+**"),
      Some("main"),
      Some("query"),
      Some("query+allpages|query+broken")
    )
  }

  it should "fail the whole crawl, keeping the version, when paraminfo of main fails" in {
    val mainFails = FakeWiki { params =>
      if params.get("action").contains("query") then json(siteinfo("MediaWiki 1.35.14"))
      else json(BadValue)
    }
    Crawler.crawlTolerant(
      uri"http://localhost:8090/api.php",
      Agent,
      mainFails.backend,
      CrawlLimits.Scan
    ) shouldBe TolerantCrawl(
      Some("1.35.14"),
      Vector.empty,
      Vector(CrawlFailure("paraminfo of main", "the wiki answered with badvalue"))
    )
  }

  it should "still stop at a cap" in {
    val limits = CrawlLimits(maxRequests = 2, maxModules = 5000, maxBodyBytes = 1 << 20)
    val fake = stub("MediaWiki 1.35.14")
    (the[CrawlError] thrownBy Crawler.crawlTolerant(
      uri"http://localhost:8090/api.php",
      Agent,
      fake.backend,
      limits
    )).getMessage should include("maxRequests")
    CrawlLimits.Scan shouldBe
      CrawlLimits(maxRequests = 1000, maxModules = 5000, maxBodyBytes = 32 * 1024 * 1024)
  }

  "scan-crawl" should "write the manifest alone when siteinfo fails" in {
    val root = tempRepo()
    val unavailable = FakeWiki(_ => json(ujson.Obj(), StatusCode.ServiceUnavailable))
    val printed = scanCrawl(root, "1.35", ScanEndpoint, Map.empty, unavailable)
    filesUnder(root.resolve("target")) shouldBe Vector(s"version-scan/1.35/paraminfo/scan.json")
    val manifest = ujson.read(Files.readString(root.resolve(s"$Paraminfo135/scan.json")))
    manifest("mediawiki") shouldBe ujson.Null
    manifest("modules") shouldBe ujson.Arr()
    manifest("failures") shouldBe
      ujson.Arr(ujson.Obj("message" -> "HTTP 503", "what" -> "siteinfo"))
    printed shouldBe s"$Paraminfo135: 0 modules of MediaWiki (unknown); 1 failures; 0 repairs\n"
  }

  it should "be a command of Main, named in its usage" in {
    val err = ByteArrayOutputStream()
    val status = Main.execute(List("scan-crawl"), tempRepo(), PrintStream(err))
    status shouldBe 2
    err.toString(StandardCharsets.UTF_8) should include("scan-crawl {version} [{endpoint}]")
    val refused = ByteArrayOutputStream()
    Main.execute(List("scan-crawl", "1.26"), tempRepo(), PrintStream(refused)) shouldBe 1
    refused.toString(StandardCharsets.UTF_8) should include("not a version of the scan")
  }

  "repair" should "give parameters without index their position, and record the repair" in {
    val old = ujson.Obj(
      "path" -> "query+old",
      "name" -> "old",
      "prefix" -> "o",
      "parameters" -> ujson.Arr(
        ujson.Obj("name" -> "first", "type" -> "string"),
        ujson.Obj("name" -> "second", "type" -> "string", "tokentype" -> false),
        ujson.Obj("name" -> "third", "type" -> "string", "index" -> 7)
      ),
      "templatedparameters" -> ujson.Arr(
        ujson.Obj("name" -> "t-{x}", "type" -> "string", "templatevars" -> ujson.Obj("x" -> "y"))
      )
    )
    val (repaired, repairs) = ScanSnapshot.repair(old)
    repairs shouldBe Vector(
      "query+old:first:index",
      "query+old:second:index",
      "query+old:second:tokentype",
      "query+old:t-{x}:index"
    )
    repaired("parameters").arr.map(p => p("index").num.toInt) shouldBe Seq(1, 2, 7)
    repaired("parameters")(1).obj.contains("tokentype") shouldBe false
    repaired("templatedparameters")(0)("index").num.toInt shouldBe 1
    // a module that needs nothing is left as it is
    ScanSnapshot.repair(main) shouldBe ((main, Vector.empty))
  }

  it should "be written into scan.json and the module file" in {
    val root = tempRepo()
    val old = ujson.Obj(
      "path" -> "main",
      "name" -> "main",
      "parameters" -> ujson.Arr(ujson.Obj("name" -> "action", "type" -> "string"))
    )
    val printed =
      scanCrawl(root, "1.35", ScanEndpoint, Map.empty, wiki("MediaWiki 1.35.14", Seq(old)))
    printed should endWith("; 0 failures; 1 repairs\n")
    val manifest = ujson.read(Files.readString(root.resolve(s"$Paraminfo135/scan.json")))
    manifest("repairs") shouldBe ujson.Arr("main:action:index")
    val set = ScanSnapshot.read(root.resolve(Paraminfo135))
    set.modules.map(_.parameters.map(p => p.name -> p.index)) shouldBe Vector(Vector("action" -> 1))
    set.repairs shouldBe Vector("main:action:index")
  }

  "ScanSnapshot.read" should "read back what it wrote, putting a file that cannot be read among unreadable" in {
    val root = tempRepo()
    val withKey = ujson.Obj.from(allpages.obj.toSeq :+ ("newkey" -> ujson.True))
    val fake = wiki(
      "MediaWiki 1.35.14",
      Seq(main, query),
      Seq(withKey, broken),
      broken = Set("query+broken")
    )
    scanCrawl(root, "1.35", ScanEndpoint, Map.empty, fake)
    val directory = root.resolve(Paraminfo135)
    val set = ScanSnapshot.read(directory)
    set.version shouldBe "1.35"
    set.mediawiki shouldBe Some("1.35.14")
    set.modules.map(_.path) shouldBe Vector("main", "query", "query+allpages")
    set.modules.head shouldBe Snapshot.readModules(directory).head
    set.failures shouldBe
      Vector(CrawlFailure("paraminfo of query+broken", "the wiki answered with badvalue"))
    set.unreadable shouldBe empty
    set.repairs shouldBe empty
    ujson.read(Files.readString(directory.resolve("scan.json")))("droppedKeys") shouldBe
      ujson.Arr("module:newkey")

    // a parameter without a type cannot be read
    Files.writeString(
      directory.resolve("modules/query.json"),
      """{"name": "query", "path": "query", "parameters": [{"index": 1, "name": "list"}]}"""
    )
    Files.writeString(directory.resolve("modules/main.json"), "not json")
    val damaged = ScanSnapshot.read(directory)
    damaged.modules.map(_.path) shouldBe Vector("query+allpages")
    damaged.unreadable.map(_.what) shouldBe Vector("modules/main.json", "modules/query.json")
    damaged.unreadable.head.message shouldBe "not valid JSON"
    damaged.unreadable(1).message should include("missing or wrong key")

    Files.delete(directory.resolve("modules/query+allpages.json"))
    Files.writeString(directory.resolve("modules/query+extra.json"), "{}")
    val mismatched = ScanSnapshot.read(directory)
    mismatched.unreadable.map(_.what) shouldBe Vector(
      "modules/main.json",
      "modules/query+allpages.json",
      "modules/query+extra.json",
      "modules/query.json"
    )
    mismatched.unreadable(1).message shouldBe "scan.json lists it, but there is no file"
    mismatched.unreadable(2).message shouldBe "scan.json does not list it"
  }

  it should "refuse a folder without scan.json" in {
    val e = the[IllegalArgumentException] thrownBy ScanSnapshot.read(temp.create("no-scan"))
    e.getMessage should include("scan.json")
  }

  "Snapshot.readModules" should "read the module files of a set as read reads them" in {
    val golden = Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    Snapshot.readModules(golden) shouldBe Snapshot.read(golden).modules
  }

  "ScanSnapshot.write" should "refuse a folder that is not a version's paraminfo folder" in {
    val root = tempRepo()
    val crawl = TolerantCrawl(Some("1.35.14"), Vector(main), Vector.empty)
    Seq(
      root.resolve("snapshots/sample"),
      root.resolve("target/version-scan/1.36/paraminfo"),
      root.resolve("target/other/1.35/paraminfo"),
      root.resolve("paraminfo")
    ).foreach { folder =>
      withClue(folder) {
        the[CrawlError] thrownBy ScanSnapshot.write(folder, "1.35", crawl, Today)
      }
    }
    filesUnder(root.resolve("snapshots/sample")) should contain("set.json")
    Files.exists(root.resolve("target")) shouldBe false
  }
