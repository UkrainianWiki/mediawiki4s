package ua.org.wikimedia.mediawiki4s.codegen

import java.io.InputStream
import java.net.ConnectException
import java.util.Arrays
import java.util.concurrent.atomic.AtomicLong

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{ResponseStub, StubBody, SyncBackendStub}
import sttp.model.{Header, Method, StatusCode}

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.Using

class CrawlerSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val Agent = "ExampleBot/1.0 (https://example.org/ExampleBot)"
  private val Endpoint = uri"http://localhost:8080/api.php"
  private val Today = LocalDate.parse("2026-11-30")
  private val ProjectAgent = Main.ProjectAgent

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

  /** A stub wiki that keeps every request it receives. */
  private final class FakeWiki(answer: GenericRequest[?, ?] => Response[StubBody]):
    val requests: ArrayBuffer[GenericRequest[?, ?]] = ArrayBuffer.empty
    def recorded: Vector[Map[String, String]] = requests.toVector.map(_.uri.paramsMap)
    val backend: SyncBackend = SyncBackendStub.whenRequestMatchesPartial { case request =>
      requests += request
      answer(request)
    }

  /** Answers siteinfo with `generator`, the wildcard with `wildcard`, and any other paraminfo with
    * the modules of `others` that it asks for.
    */
  private def wiki(generator: String, wildcard: Seq[ujson.Value], others: ujson.Value*): FakeWiki =
    val byPath = (wildcard ++ others).map(m => m("path").str -> m).toMap
    FakeWiki { request =>
      val params = request.uri.paramsMap
      (params.get("action"), params.get("modules")) match
        case (Some("query"), _)                        => json(siteinfo(generator))
        case (Some("paraminfo"), Some("main|main+**")) => json(paraminfo(wildcard*))
        case (Some("paraminfo"), Some(list))           =>
          val format = params.get("helpformat").filter(_ != "none")
          json(paraminfo(list.split('|').toSeq.flatMap(byPath.get).map(marked(_, format))*))
        case _ => json(ujson.Obj(), StatusCode.BadRequest)
    }

  /** The module object as a help pass of `format` answers it: marked with the format. */
  private def marked(module: ujson.Value, format: Option[String]): ujson.Value =
    format.fold(module)(f => ujson.Obj.from(module.obj.toSeq :+ ("help" -> ujson.Str(f))))

  private val twoModules = Seq(mod("main", "query" -> "query"), mod("query"))

  "crawl" should "read the version and every module of main+**" in {
    val fake = wiki("MediaWiki 1.43.5", twoModules)
    Crawler.crawl(Endpoint, Agent, fake.backend) shouldBe Crawl(
      "1.43.5",
      twoModules.toVector,
      twoModules
        .map(m => m("path").str -> HelpReply(marked(m, Some("raw")), marked(m, Some("wikitext"))))
        .toMap
    )
    fake.recorded.take(2) shouldBe Vector(
      Map(
        "action" -> "query",
        "meta" -> "siteinfo",
        "siprop" -> "general",
        "format" -> "json",
        "formatversion" -> "2"
      ),
      Map(
        "action" -> "paraminfo",
        "modules" -> "main|main+**",
        "helpformat" -> "none",
        "format" -> "json",
        "formatversion" -> "2"
      )
    )
    fake.requests.map(_.method).distinct shouldBe Seq(Method.GET)
    fake.requests.map(_.headers.filter(_.is("User-Agent")).map(_.value)).distinct shouldBe
      Seq(Seq(Agent))
    // a module path's + reaches the server as %2B, not as a space
    fake.requests(1).uri.toString should include("modules=main%7Cmain%2B**")
  }

  it should "ask raw and wikitext help, in English, for every module it holds" in {
    val fake = wiki("MediaWiki 1.43.5", twoModules)
    val crawl = Crawler.crawl(Endpoint, Agent, fake.backend)
    crawl.help.keySet shouldBe crawl.modules.map(_("path").str).toSet
    val help = fake.recorded.filter(_.get("helpformat").exists(_ != "none"))
    help.map(_("helpformat")).distinct shouldBe Vector("raw", "wikitext")
    help.foreach(_("uselang") shouldBe "en")
    crawl.help.values.map(_.raw("help").str).toSet shouldBe Set("raw")
    crawl.help.values.map(_.wikitext("help").str).toSet shouldBe Set("wikitext")
    help.foreach(_("modules") shouldBe "main|query")
    fake.recorded
      .filter(_.get("helpformat").contains("none"))
      .foreach(_.contains("uselang") shouldBe false)
  }

  it should "ask help only for the modules the set keeps" in {
    val ext = mod("query+ext")
    ext("source") = "Example"
    val fake = wiki(
      "MediaWiki 1.43.5",
      Seq(mod("main", "query" -> "query"), mod("query", "ext" -> "query+ext"), ext)
    )
    val keeps = Snapshot.keeps(Vector("MediaWiki"))
    val crawl = Crawler.crawl(Endpoint, Agent, fake.backend, CrawlLimits.Default, keeps)
    crawl.modules.map(_("path").str) shouldBe Vector("main", "query", "query+ext")
    crawl.help.keySet shouldBe Set("main", "query")
    val help = fake.recorded.filter(_.get("helpformat").exists(_ != "none"))
    help.map(_("modules")) shouldBe Vector("main|query", "main|query")
  }

  "keeps" should "keep a module of a listed source, leave out others, and refuse a source that is no string" in {
    val keeps = Snapshot.keeps(Vector("MediaWiki"))
    keeps(ujson.Obj("path" -> "main", "source" -> "MediaWiki")) shouldBe true
    keeps(ujson.Obj("path" -> "query+ext", "source" -> "Example")) shouldBe false
    keeps(ujson.Obj("path" -> "query+none")) shouldBe false
    val e =
      the[IllegalArgumentException] thrownBy keeps(ujson.Obj("path" -> "query+odd", "source" -> 7))
    e.getMessage should (include("modules/query+odd.json") and include("source"))
    val unnamed = the[IllegalArgumentException] thrownBy keeps(ujson.Obj("source" -> ujson.Null))
    unnamed.getMessage should include("source")
  }

  "crawl" should "not stop on a module the set leaves out that a help pass does not return" in {
    val ext = mod("query+ext")
    ext("source") = "Example"
    val fake = FakeWiki { request =>
      val params = request.uri.paramsMap
      (params.get("modules"), params.get("helpformat")) match
        case (None, _)               => json(siteinfo("MediaWiki 1.43.5"))
        case (Some(_), Some("none")) => json(paraminfo(mod("main"), ext))
        case (Some(_), Some(format)) => json(paraminfo(marked(mod("main"), Some(format))))
        case (Some(_), None)         => json(ujson.Obj(), StatusCode.BadRequest)
    }
    val keeps = Snapshot.keeps(Vector("MediaWiki"))
    Crawler.crawl(Endpoint, Agent, fake.backend, CrawlLimits.Default, keeps).help.keySet shouldBe
      Set("main")
  }

  it should "fail, writing nothing, when a help pass leaves out a module" in {
    val fake = FakeWiki { request =>
      val params = request.uri.paramsMap
      (params.get("modules"), params.get("helpformat")) match
        case (None, _)                   => json(siteinfo("MediaWiki 1.43.5"))
        case (Some("main|main+**"), _)   => json(paraminfo(mod("main"), mod("query+samples")))
        case (Some(_), Some("wikitext")) => json(paraminfo(mod("main")))
        case (Some(_), _)                => json(paraminfo(mod("main"), mod("query+samples")))
    }
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend)).getMessage shouldBe
      "help (wikitext) did not return query+samples"
  }

  it should "count the help passes against maxRequests" in {
    val fake = wiki("MediaWiki 1.43.5", twoModules)
    val limits = CrawlLimits(maxRequests = 2, maxModules = 5000, maxBodyBytes = 1 << 20)
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend, limits)).getMessage shouldBe
      ("the crawl needs more than 2 paraminfo requests (cap maxRequests = 2); " +
        "the wiki keeps naming modules")
  }

  it should "fetch a submodule the wildcard did not return" in {
    val fake = wiki(
      "MediaWiki 1.43.5",
      Seq(mod("main", "query" -> "query"), mod("query", "users" -> "query+users")),
      mod("query+users")
    )
    val crawl = Crawler.crawl(Endpoint, Agent, fake.backend)
    crawl.modules.map(_("path").str) shouldBe Vector("main", "query", "query+users")
    fake.recorded.size shouldBe 5 // siteinfo, two module requests, two help passes
    fake.recorded(2)("modules") shouldBe "query+users"
    fake.recorded(2)("helpformat") shouldBe "none"
  }

  it should "ask for missing modules in batches of 50" in {
    val names = (0 until 120).map(i => f"s$i%03d").reverse
    val fake = wiki(
      "MediaWiki 1.43.5",
      Seq(mod("main", names.map(n => n -> n)*)),
      names.map(mod(_))*
    )
    val crawl = Crawler.crawl(Endpoint, Agent, fake.backend)
    crawl.modules.size shouldBe 121
    fake.recorded.size shouldBe 11 // five module requests, then two passes of three batches
    val batches = fake.recorded.slice(2, 5).map(_("modules").split('|').toVector)
    batches.map(_.size) shouldBe Vector(50, 50, 20)
    batches.foreach(batch => batch shouldBe batch.sorted)
    batches.flatten shouldBe names.sorted.toVector
  }

  it should "hold a module once when a batch returns one it already has" in {
    val fake = FakeWiki { request =>
      request.uri.paramsMap.get("modules") match
        case None                 => json(siteinfo("MediaWiki 1.43.5"))
        case Some("main|main+**") => json(paraminfo(mod("main", "query" -> "query")))
        case Some(_)              => json(paraminfo(mod("query"), mod("main", "query" -> "query")))
    }
    Crawler.crawl(Endpoint, Agent, fake.backend).modules.map(_("path").str) shouldBe
      Vector("main", "query")
  }

  it should "fail when a module cannot be fetched or the wiki answers with an error" in {
    val empty = FakeWiki { request =>
      request.uri.paramsMap.get("modules") match
        case None                 => json(siteinfo("MediaWiki 1.43.5"))
        case Some("main|main+**") =>
          json(paraminfo(mod("main", "query" -> "query"), mod("query", "users" -> "query+users")))
        case Some(_) => json(ujson.Obj())
    }
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, empty.backend)).getMessage should
      include("query+users")

    val denied = FakeWiki { _ =>
      json(ujson.read("""{"errors":[{"code":"readapidenied","text":"x","module":"main"}]}"""))
    }
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, denied.backend)).getMessage should
      include("readapidenied")

    val legacy = FakeWiki(_ => json(ujson.read("""{"error":{"code":"badvalue","info":"x"}}""")))
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, legacy.backend)).getMessage should
      include("badvalue")

    val unavailable = FakeWiki(_ => json(ujson.Obj(), StatusCode.ServiceUnavailable))
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, unavailable.backend)).getMessage should
      include("503")

    val refused = FakeWiki { request =>
      throw new SttpClientException.ConnectException(
        request,
        new ConnectException("Connection refused")
      )
    }
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, refused.backend)).getMessage should
      include("localhost:8080")

    val notJson = FakeWiki(_ => ResponseStub.adjust("<html>", StatusCode.Ok))
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, notJson.backend))

    val array = FakeWiki(_ => json(ujson.Arr()))
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, array.backend))

    val oddModules = FakeWiki { request =>
      request.uri.paramsMap.get("modules") match
        case None    => json(siteinfo("MediaWiki 1.43.5"))
        case Some(_) => json(ujson.Obj("paraminfo" -> ujson.Obj("modules" -> "x")))
    }
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, oddModules.backend)).getMessage should
      include("main")
  }

  it should "not follow a redirect, naming the status and only the host it points to" in {
    val fake = FakeWiki { _ =>
      ResponseStub.adjust(
        "",
        StatusCode.Found,
        Seq(Header.location("https://example.org/w/api.php?secret=x"))
      )
    }
    val message = intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend)).getMessage
    message should (include("302") and include("example.org"))
    message should not include ("/w/api.php")
    message should not include ("secret")
    fake.requests.size shouldBe 1
    fake.requests.map(_.options.followRedirects) shouldBe Seq(false)
  }

  it should "fail when siteinfo names no MediaWiki version" in {
    val fake = wiki("SomethingElse 1.0", twoModules)
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend)).getMessage should
      include("SomethingElse")
  }

  it should "refuse a generator string whose rest is not a version, writing nothing" in {
    val long = "1.43.13" + "a" * 193
    for rest <- Seq("1.43.13\n@example", "1.43.13 <b>", "1.43", "", long, "1.43.13\r") do
      val fake = wiki("MediaWiki " + rest, twoModules)
      val message = intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend)).getMessage
      message should include("not a version")
      message should not include "\n"
      message.length should be < 200
      fake.requests.size shouldBe 1
  }

  it should "accept a release and a pre-release version" in {
    for version <- Seq("1.43.13", "1.46.0-wmf.3") do
      val fake = wiki("MediaWiki " + version, twoModules)
      Crawler.crawl(Endpoint, Agent, fake.backend).mediawiki shouldBe version
  }

  // limits and escaping

  /** A wiki whose every answer names one more module that it has not shown yet. */
  private def endless: FakeWiki =
    FakeWiki { request =>
      val params = request.uri.paramsMap
      params.get("modules") match
        case None                 => json(siteinfo("MediaWiki 1.43.5"))
        case Some("main|main+**") => json(paraminfo(mod("main", "s0" -> "s0")))
        case Some(list)           =>
          val n = list.split('|').head.drop(1).toInt + 1
          json(paraminfo(mod(list.split('|').head, s"s$n" -> s"s$n")))
    }

  it should "stop with an error naming the cap when the wiki keeps naming new modules" in {
    val fake = endless
    val limits = CrawlLimits(maxRequests = 5, maxModules = 1000, maxBodyBytes = 1 << 20)
    val message =
      intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend, limits)).getMessage
    message should (include("maxRequests") and include("5"))
    fake.requests.size shouldBe 6 // siteinfo and five paraminfo requests
  }

  it should "write nothing when the crawl is over a cap" in {
    val root = rootWith(coreSet)
    intercept[CrawlError](snapshot(root, None, Enabled, endless)).getMessage should
      include("maxRequests")
    Files.exists(root.resolve("snapshots/core/manifest.json")) shouldBe false
    Files.exists(root.resolve("snapshots/core/modules")) shouldBe false
  }

  it should "refuse a cap that is not positive" in {
    an[IllegalArgumentException] should be thrownBy CrawlLimits(0, 1, 1)
    an[IllegalArgumentException] should be thrownBy CrawlLimits(1, -1, 1)
    an[IllegalArgumentException] should be thrownBy CrawlLimits(1, 1, 0)
  }

  it should "stop with an error naming the cap when the modules pass the module cap" in {
    val fake = wiki("MediaWiki 1.43.5", (0 until 4).map(i => mod(s"m$i")))
    val limits = CrawlLimits(maxRequests = 10, maxModules = 3, maxBodyBytes = 1 << 20)
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend, limits)).getMessage should
      (include("maxModules") and include("3"))
  }

  it should "have caps that a wiki of a few hundred modules does not reach" in {
    CrawlLimits.Default.maxRequests should be >= 50
    CrawlLimits.Default.maxModules should be >= 2000
    CrawlLimits.Default.maxBodyBytes should be >= (8 << 20)
  }

  it should "refuse a response body over the byte cap, naming the cap" in {
    val limits = CrawlLimits(maxRequests = 10, maxModules = 100, maxBodyBytes = 100)
    val big = FakeWiki(_ => ResponseStub.adjust("x" * 1000, StatusCode.Ok))
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, big.backend, limits)).getMessage should
      (include("maxBodyBytes") and include("100"))
    val exact = FakeWiki(_ => ResponseStub.adjust("[" + " " * 98 + "]", StatusCode.Ok))
    // a body of exactly the cap is read (and is not the JSON object the crawl needs)
    intercept[CrawlError](Crawler.crawl(Endpoint, Agent, exact.backend, limits)).getMessage should
      not include "maxBodyBytes"
  }

  it should "read only the cap from a body" in {
    val limits = CrawlLimits(maxRequests = 10, maxModules = 100, maxBodyBytes = 100)
    val served = AtomicLong(0L)
    val stream = new InputStream:
      def read(): Int =
        served.incrementAndGet()
        'x'.toInt
      override def read(b: Array[Byte], off: Int, len: Int): Int =
        val n = math.min(len, 64)
        Arrays.fill(b, off, off + n, 'x'.toByte)
        served.addAndGet(n.toLong)
        n
    intercept[CrawlError](Crawler.readLimited(stream, limits.maxBodyBytes)).getMessage should
      include("maxBodyBytes")
    served.get should be <= 300L
  }

  it should "show wiki text in a message with control and bidi characters escaped and cut" in {
    val hostile = "a\nb\u001b[31m\u202ex\u2066y"
    val fake = FakeWiki { request =>
      request.uri.paramsMap.get("modules") match
        case None                 => json(siteinfo("MediaWiki 1.43.5"))
        case Some("main|main+**") => json(paraminfo(mod("main", hostile -> hostile)))
        case Some(_)              => json(ujson.Obj("warnings" -> ujson.Str(hostile * 100)))
    }
    val message = intercept[CrawlError](Crawler.crawl(Endpoint, Agent, fake.backend)).getMessage
    message should include("did not return")
    message.foreach { c =>
      withClue(f"U+${c.toInt}%04x") {
        c.isControl shouldBe false
        Character.getType(c) should not be Character.FORMAT
      }
    }
    message should (include("\\u000a") and include("\\u001b") and include("\\u202e"))
    message.length should be < 700

    val generator = wiki("MediaWiki " + hostile, twoModules)
    val bad = intercept[CrawlError](Crawler.crawl(Endpoint, Agent, generator.backend)).getMessage
    bad.exists(c => c.isControl || Character.getType(c) == Character.FORMAT) shouldBe false
    val other = wiki(hostile, twoModules)
    val none = intercept[CrawlError](Crawler.crawl(Endpoint, Agent, other.backend)).getMessage
    none.exists(c => c.isControl || Character.getType(c) == Character.FORMAT) shouldBe false

    val coded =
      FakeWiki(_ => json(ujson.Obj("errors" -> ujson.Arr(ujson.Obj("code" -> ujson.Str(hostile))))))
    val codeMessage =
      intercept[CrawlError](Crawler.crawl(Endpoint, Agent, coded.backend)).getMessage
    codeMessage.exists(c => c.isControl || Character.getType(c) == Character.FORMAT) shouldBe false
  }

  "Shown" should "escape controls, bidi marks and line separators and cut with a marker" in {
    Shown("a\nb") shouldBe "a\\u000ab"
    Shown("\u202e\u2028\u0085") shouldBe "\\u202e\\u2028\\u0085"
    Shown("plain é") shouldBe "plain é"
    Shown("a\\b") shouldBe "a\\\\b"
    // supplementary: a Tags-block character, private use of plane 15, an unassigned code point
    Shown("\ud83d\ude00") shouldBe "\ud83d\ude00"
    Shown(new String(Character.toChars(0xe0041))) shouldBe "\\udb40\\udc41"
    Shown(new String(Character.toChars(0xf0000))) shouldBe "\\udb80\\udc00"
    Shown(new String(Character.toChars(0x2fffe))) shouldBe "\\ud87f\\udffe"
    Shown("\ud800x") shouldBe "\\ud800x"
    // a cut never splits a pair or an escape
    Shown("ab" + new String(Character.toChars(0x1f600)) + "c", 3) shouldBe "ab..."
    Shown("ab\u202ec", 5) shouldBe "ab..."
    ApiModel.quote("a\"\\\u202e") shouldBe "\"a\\\"\\\\\\u202e\""
    Shown("x" * 100, 10) shouldBe "x" * 10 + "..."
    Shown("x" * 10, 10) shouldBe "x" * 10
  }

  it should "cut a long list of names" in {
    val names = (1 to 100).map(i => f"module$i%03d")
    val shown = Shown.list(names)
    shown should startWith("module001, module002")
    shown should endWith("...")
    shown.length should be < 250
  }

  // snapshot

  private val temp = TempDirs()

  override protected def afterAll(): Unit = temp.deleteAll()

  private val coreSet: String =
    val stream = getClass.getResourceAsStream("/core/set.json")
    try new String(stream.readAllBytes(), StandardCharsets.UTF_8)
    finally stream.close()

  /** The release the core set is recorded from (`mediawiki` of its `set.json`): the crawl refuses a
    * wiki of another.
    */
  private val CoreRelease: String = ujson.read(coreSet)("mediawiki").str

  /** A temporary repository root holding `snapshots/core/set.json`. */
  private def rootWith(setJson: String): Path =
    val root = temp.create("crawler-spec")
    val dir = root.resolve("snapshots").resolve("core")
    Files.createDirectories(dir)
    Files.writeString(dir.resolve("set.json"), setJson)
    root

  private val Enabled = Map("MEDIAWIKI4S_CONTAINER" -> "1")

  /** Runs `snapshot` for the set `core`, returning its result and what it printed. */
  private def snapshot(
      root: Path,
      endpoint: Option[String],
      env: Map[String, String],
      fake: FakeWiki
  ): (Boolean, String) =
    val out = ByteArrayOutputStream()
    val changed = Console.withOut(out) {
      Main.snapshot(root, "core", endpoint, env, fake.backend, Today)
    }
    (changed, out.toString(StandardCharsets.UTF_8))

  "snapshot" should "refuse to run against the container unless enabled, and refuse another version" in {
    val root = rootWith(coreSet)
    val idle = wiki(s"MediaWiki $CoreRelease.5", twoModules)
    intercept[CrawlError](snapshot(root, None, Map.empty, idle)).getMessage should
      include("MEDIAWIKI4S_CONTAINER=1")
    idle.requests shouldBe empty

    val other = wiki("MediaWiki 1.44.0", twoModules)
    intercept[CrawlError](snapshot(root, None, Enabled, other)).getMessage should include(
      CoreRelease
    )
    val longer = wiki(s"MediaWiki ${CoreRelease}0.0", twoModules)
    intercept[CrawlError](snapshot(root, None, Enabled, longer)).getMessage should include(
      s"${CoreRelease}0.0"
    )
    Files.exists(root.resolve("snapshots/core/manifest.json")) shouldBe false
    Files.exists(root.resolve("snapshots/core/modules")) shouldBe false
  }

  it should "refuse a container endpoint that is not on a loopback host, before any request" in {
    val root = rootWith(coreSet)
    val idle = wiki(s"MediaWiki $CoreRelease.5", twoModules)
    intercept[CrawlError](
      snapshot(root, Some("https://example.org/w/api.php"), Enabled, idle)
    ).getMessage should include("loopback")
    intercept[CrawlError](
      snapshot(
        root,
        None,
        Enabled + ("MEDIAWIKI4S_CONTAINER_URL" -> "http://192.0.2.1/api.php"),
        idle
      )
    ).getMessage should include("loopback")
    Seq(
      "http://localhost.example.org/api.php",
      "http://127.0.0.1.example.org/api.php",
      "http://localhost@example.org/api.php"
    ).foreach { endpoint =>
      withClue(endpoint) {
        intercept[CrawlError](snapshot(root, Some(endpoint), Enabled, idle)).getMessage should
          include("loopback")
      }
    }
    idle.requests shouldBe empty
  }

  it should "write the set and report no change on a second run" in {
    val root = rootWith(coreSet)
    val first = wiki(s"MediaWiki $CoreRelease.5", twoModules)
    val (changed, printed) = snapshot(root, None, Enabled, first)
    changed shouldBe true
    printed should (include("2 modules") and include(s"$CoreRelease.5") and include(
      "dropped keys: none"
    ))
    printed should (include("changed") and not include ("unchanged"))
    val modules = root.resolve("snapshots/core/modules")
    Using
      .resource(Files.list(modules))(_.iterator().asScala.map(_.getFileName.toString).toVector)
      .sorted shouldBe
      Vector("main.json", "query.json")
    first.requests.map(r => (r.uri.host, r.uri.port)).distinct shouldBe
      Seq((Some("localhost"), Some(8080)))
    first.requests.map(_.headers.filter(_.is("User-Agent")).map(_.value)).distinct shouldBe
      Seq(Seq(ProjectAgent))

    val second = wiki(s"MediaWiki $CoreRelease.5", twoModules)
    val (again, printedAgain) = snapshot(root, None, Enabled, second)
    again shouldBe false
    printedAgain should include("unchanged")
  }

  it should "take the container endpoint from the argument, else the environment" in {
    val root = rootWith(coreSet)
    val env = Enabled ++ Map(
      "MEDIAWIKI4S_CONTAINER_URL" -> "http://127.0.0.1:9090/api.php",
      "MEDIAWIKI4S_USER_AGENT" -> Agent
    )
    val fromEnv = wiki(s"MediaWiki $CoreRelease.5", twoModules)
    snapshot(root, None, env, fromEnv)
    fromEnv.requests.map(r => (r.uri.host, r.uri.port)).distinct shouldBe
      Seq((Some("127.0.0.1"), Some(9090)))
    fromEnv.requests.map(_.headers.filter(_.is("User-Agent")).map(_.value)).distinct shouldBe
      Seq(Seq(Agent))

    val fromArgument = wiki(s"MediaWiki $CoreRelease.5", twoModules)
    snapshot(root, Some("http://localhost:8181/api.php"), env, fromArgument)
    fromArgument.requests.map(r => (r.uri.host, r.uri.port)).distinct shouldBe
      Seq((Some("localhost"), Some(8181)))
  }

  it should "require an endpoint for any other source, before any request" in {
    val other = ujson.read(coreSet)
    other("source") = "example-wiki"
    other.obj.remove("mediawiki")
    val root = rootWith(ujson.write(other))
    val idle = wiki("MediaWiki 1.44.0", twoModules)
    intercept[CrawlError](snapshot(root, None, Enabled, idle)).getMessage should include("endpoint")
    idle.requests shouldBe empty
  }

  it should "name the project as the contact of a live crawl, unless the environment names one" in {
    val other = ujson.read(coreSet)
    other("source") = "example-wiki"
    other.obj.remove("mediawiki")
    val root = rootWith(ujson.write(other))
    val project = wiki("MediaWiki 1.44.0", twoModules)
    snapshot(root, Some("https://example.org/w/api.php"), Map.empty, project) match
      case (changed, _) => changed shouldBe true
    project.requests.map(_.headers.filter(_.is("User-Agent")).map(_.value)).distinct shouldBe
      Seq(Seq(ProjectAgent))
    ProjectAgent should include("(https://github.com/UkrainianWiki/mediawiki4s;")

    val fake = wiki("MediaWiki 1.44.0", twoModules)
    val env = Map("MEDIAWIKI4S_USER_AGENT" -> Agent)
    snapshot(root, Some("https://example.org/w/api.php"), env, fake)
    fake.requests.map(r => r.uri.host).distinct shouldBe Seq(Some("example.org"))
    fake.requests.map(_.headers.filter(_.is("User-Agent")).map(_.value)).distinct shouldBe
      Seq(Seq(Agent))
  }

  it should "refuse a set without set.json" in {
    val root = rootWith(coreSet)
    val idle = wiki("MediaWiki 1.43.5", twoModules)
    intercept[CrawlError](
      Main.snapshot(root, "absent", None, Enabled, idle.backend, Today)
    ).getMessage should include("snapshots/absent/set.json")
    intercept[CrawlError](
      Main.snapshot(root, "../core", None, Enabled, idle.backend, Today)
    )
    idle.requests shouldBe empty
  }

  "recordedLine" should "give the counts of the manifest, the dropped examples included" in {
    val manifest = ujson.Obj(
      "modules" -> ujson.Arr("main", "query", "query+samples"),
      "droppedKeys" -> ujson.Arr("module:newkey"),
      "unpairedHelp" -> ujson.Arr("main", "query:prop"),
      "droppedExamples" -> ujson.Arr("query#1")
    )
    Main.recordedLine("core", "1.43.13", manifest, changed = true) shouldBe
      "snapshots/core: 3 modules of MediaWiki 1.43.13; help: 3 files, 2 texts unpaired, " +
      "1 examples dropped; dropped keys: module:newkey; changed"
    manifest("droppedKeys") = ujson.Arr()
    Main.recordedLine("core", "1.43.13", manifest, changed = false) should endWith(
      "dropped keys: none; unchanged"
    )
  }
