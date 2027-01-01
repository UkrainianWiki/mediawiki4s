package ua.org.wikimedia.mediawiki4s.pageviews

import java.nio.file.{Files, Path}
import java.time.format.DateTimeFormatter
import java.time.{LocalDate, YearMonth, ZoneOffset, ZonedDateTime}
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub, StubBody}
import sttp.model.{Header, Method, StatusCode}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The dumps and the REST API over a stubbed backend. */
class ServicesSpec extends AnyFlatSpec with Matchers:

  private final class Server(answer: PartialFunction[GenericRequest[?, ?], Response[StubBody]]):
    val sent = ConcurrentLinkedQueue[GenericRequest[?, ?]]()
    val waits = ConcurrentLinkedQueue[FiniteDuration]()
    private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        sent.add(request)
        answer.applyOrElse(request, r => fail(s"unexpected: ${r.uri}"))
      }
    val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), waits.add(_): Unit)

  private def json(body: String) = ResponseStub.adjust(body.getBytes("UTF-8"))
  private def failure(code: StatusCode, headers: Header*) =
    ResponseStub.adjust(Array.emptyByteArray, code, headers)

  private val lines =
    DumpBytes.rows("aa.example", 40000) ++ DumpBytes.rows("xx.wiki", 500) ++
      DumpBytes.rows("zz.example", 40000)
  private val file = DumpBytes.bzip2(lines)
  private val dump = DumpFile(DumpSpan.Month(YearMonth.of(2026, 1)), Agent.User)

  private val Example = DumpSource.Site(uri"https://example.org", None)

  private def range(request: GenericRequest[?, ?]): Array[Byte] =
    request.header("Range") match
      case Some(s"bytes=$from-$last") => file.slice(from.toInt, last.toInt + 1)
      case other                      => fail(s"no range: $other")

  private def withStore(test: SliceStore => Unit): Unit =
    withFolder(folder => test(SliceStore(folder)))

  private def withFolder(test: Path => Unit): Unit =
    DumpBytes.temporary(test)

  private def dumpServer(etag: Int => String) =
    val reads = AtomicInteger(0)
    Server {
      case r if r.method == Method.HEAD =>
        ResponseStub.adjust(
          Array.emptyByteArray,
          StatusCode.Ok,
          Seq(Header("ETag", "\"a\""), Header("Content-Length", file.length.toString))
        )
      case r =>
        ResponseStub.adjust(
          range(r),
          StatusCode.PartialContent,
          Seq(Header("ETag", etag(reads.incrementAndGet())))
        )
    }

  "Dumps" should "count a wiki's part of a file, and read it from the network once" in withStore {
    store =>
      val server = dumpServer(_ => "\"a\"")
      val dumps =
        Dumps(server.http, store, DumpSource.Site(uri"https://example.org/dumps", None), 3)
      val counts = dumps.counts("xx.wiki", dump)
      counts.pages.size shouldBe 500
      counts.total shouldBe (1 to 500).sum
      server.sent.asScala.map(_.uri.toString).toSet shouldBe
        Set(
          "https://example.org/dumps/other/pageview_complete/monthly/2026/2026-01/pageviews-202601-user.bz2"
        )
      server.sent.asScala.flatMap(_.header("User-Agent")).toSet shouldBe
        Set("Example/1.0 (https://example.org)")
      server.sent.clear()
      dumps.counts("xx.wiki", dump) shouldBe counts
      server.sent.asScala.map(_.method).toVector shouldBe Vector(Method.HEAD)
  }

  it should "count again from the kept lines, not from the network" in withFolder { folder =>
    val server = dumpServer(_ => "\"a\"")
    val dumps = Dumps(server.http, SliceStore(folder), Example, 3)
    val counts = dumps.counts("xx.wiki", dump)
    // As after a change of the way of counting: the counts are gone, the lines kept.
    Files.delete(folder.resolve("xx.wiki").resolve("pageviews-202601-user.counts-2.tsv.gz"))
    server.sent.clear()
    dumps.counts("xx.wiki", dump) shouldBe counts
    server.sent.asScala.map(_.method).toVector shouldBe Vector(Method.HEAD)
  }

  it should "read the network again when the kept lines are damaged" in withFolder { folder =>
    val server = dumpServer(_ => "\"a\"")
    val dumps = Dumps(server.http, SliceStore(folder), Example, 3)
    val counts = dumps.counts("xx.wiki", dump)
    val kept = folder.resolve("xx.wiki").resolve("pageviews-202601-user.lines.gz")
    Files.write(kept, Files.readAllBytes(kept).dropRight(12))
    Files.delete(folder.resolve("xx.wiki").resolve("pageviews-202601-user.counts-2.tsv.gz"))
    server.sent.clear()
    dumps.counts("xx.wiki", dump) shouldBe counts
    server.sent.asScala.count(_.method == Method.GET) should be > 0
  }

  it should "give the wiki's lines as the dump has them" in withStore { store =>
    val dumps = Dumps(dumpServer(_ => "\"a\"").http, store, Example, 3)
    val expected = DumpBytes.rows("xx.wiki", 500).toVector
    def read() =
      val got = Vector.newBuilder[String]
      dumps.lines("xx.wiki", dump)(got += _)
      got.result()
    read() shouldBe expected
    read() shouldBe expected
  }

  it should "count several files at once, in their order, through three connections" in withStore {
    store =>
      val open = AtomicInteger(0)
      val most = AtomicInteger(0)
      val server = Server { case request =>
        most.accumulateAndGet(open.incrementAndGet(), math.max): Unit
        try
          if request.method == Method.HEAD then
            ResponseStub.adjust(
              Array.emptyByteArray,
              StatusCode.Ok,
              Seq(Header("ETag", "\"a\""), Header("Content-Length", file.length.toString))
            )
          else
            ResponseStub.adjust(
              range(request),
              StatusCode.PartialContent,
              Seq(Header("ETag", "\"a\""))
            )
        finally open.decrementAndGet(): Unit
      }
      val files =
        (1 to 4).map(month => DumpFile(DumpSpan.Month(YearMonth.of(2026, month)), Agent.User))
      val seen = Vector.newBuilder[DumpFile]
      Dumps(server.http, store, Example, 3).counts("xx.wiki", files) { slice =>
        slice.total shouldBe (1 to 500).sum
        seen += slice.file
      }
      seen.result() shouldBe files
      most.get should be <= 3
  }

  it should "take another number of connections, at most the site's at its address" in withStore {
    store =>
      val http = dumpServer(_ => "\"a\"").http
      Dumps(http, store, Example, 1).counts("xx.wiki", dump).total shouldBe
        (1 to 500).sum
      an[IllegalArgumentException] should be thrownBy Dumps(
        http,
        store,
        DumpSource.Site(DatabaseDumps.Root, None),
        4
      )
      an[IllegalArgumentException] should be thrownBy Dumps(
        http,
        store,
        Example,
        0
      )
      for spelling <- Vector(
          uri"https://dumps.wikimedia.org/",
          uri"http://dumps.wikimedia.org",
          uri"https://DUMPS.wikimedia.org",
          uri"https://dumps.wikimedia.org.",
          uri"https://dumps.wikimedia.org:443/other"
        )
      do
        withClue(spelling) {
          an[IllegalArgumentException] should be thrownBy
            Dumps(http, store, DumpSource.Site(spelling, None), 4)
        }
      Dumps(http, store, DumpSource.Site(uri"https://mirror.example.org", None), 8): Unit
  }

  it should "stop when the file is replaced while it is read" in withStore { store =>
    val server = dumpServer(n => if n < 3 then "\"a\"" else "\"b\"")
    a[PageviewsError.Replaced] should be thrownBy
      Dumps(server.http, store, Example, 3).counts("xx.wiki", dump)
  }

  it should "keep nothing of a file that is replaced in the middle of a count" in withFolder {
    folder =>
      val whole = dumpServer(_ => "\"a\"")
      Dumps(whole.http, SliceStore(folder.resolve("whole")), Example, 1).counts("xx.wiki", dump)
      val reads = whole.sent.asScala.count(_.method == Method.GET)
      reads should be > 1
      for last <- 1 until reads do
        val slices = folder.resolve(s"slices-$last")
        val server = dumpServer(n => if n <= last then "\"a\"" else "\"b\"")
        a[PageviewsError.Replaced] should be thrownBy
          Dumps(server.http, SliceStore(slices), Example, 1).counts("xx.wiki", dump)
        withClue(s"after $last reads: ")(contents(slices) shouldBe empty)
  }

  it should "keep a slice whose views belong to no page" in withStore { store =>
    val only = DumpBytes.bzip2(Seq("xx.wiki Special:Search null desktop 50 A50"))
    val headers = Seq(Header("ETag", "\"a\""), Header("Content-Length", only.length.toString))
    val server = Server {
      case r if r.method == Method.HEAD =>
        ResponseStub.adjust(Array.emptyByteArray, StatusCode.Ok, headers)
      case _ => ResponseStub.adjust(only, StatusCode.PartialContent, headers)
    }
    Dumps(server.http, store, Example, 3).counts("xx.wiki", dump).total shouldBe 50
  }

  it should "tell a missing file and a missing wiki" in withStore { store =>
    a[PageviewsError.NoFile] should be thrownBy
      Dumps(
        Server { case _ => failure(StatusCode.NotFound) }.http,
        store,
        Example,
        3
      )
        .counts("xx.wiki", dump)
    a[PageviewsError.NoWiki] should be thrownBy
      Dumps(dumpServer(_ => "\"a\"").http, store, Example, 3)
        .counts("mm.wiki", dump)
  }

  /** A client whose requests all fail the test. */
  private def noNetwork: Http = Server(PartialFunction.empty).http

  /** Every file under `root` with its content. */
  private def contents(root: Path): Map[Path, Vector[Byte]] =
    Using.resource(Files.walk(root)) {
      _.iterator.asScala
        .filter(Files.isRegularFile(_))
        .map(path => path -> Files.readAllBytes(path).toVector)
        .toMap
    }

  "Dumps of a folder" should "count as those of the site, asking and writing nothing" in
    withFolder { folder =>
      val root = folder.resolve("dumps")
      DumpBytes.put(root, dump.path, file)
      val before = contents(root)
      val slices = SliceStore(folder.resolve("slices"))
      val local = Dumps(noNetwork, slices, DumpSource.folder(root)).counts("xx.wiki", dump)
      val site = Dumps(dumpServer(_ => "\"a\"").http, SliceStore(folder.resolve("site")), Example)
        .counts("xx.wiki", dump)
      local.copy(version = site.version) shouldBe site
      contents(root) shouldBe before
      contents(folder.resolve("slices")).keySet.map(_.getFileName.toString) shouldBe
        Set("pageviews-202601-user.lines.gz", "pageviews-202601-user.counts-2.tsv.gz")
    }

  it should "count a file once, and give its lines from the store" in withFolder { folder =>
    val root = folder.resolve("dumps")
    val place = DumpBytes.put(root, dump.path, file)
    val dumps = Dumps(noNetwork, SliceStore(folder.resolve("slices")), DumpSource.folder(root))
    val counts = dumps.counts("xx.wiki", dump)
    // The same file by all that is looked at, though it no longer reads.
    val time = Files.getLastModifiedTime(place)
    Files.write(place, Array.fill[Byte](file.length)(1))
    Files.setLastModifiedTime(place, time)
    dumps.counts("xx.wiki", dump) shouldBe counts
    val lines = Vector.newBuilder[String]
    dumps.lines("xx.wiki", dump)(lines += _)
    lines.result() shouldBe DumpBytes.rows("xx.wiki", 500)
  }

  it should "not use the slices of a file that another of its size and time replaced" in
    withFolder { folder =>
      def views(count: Int) = DumpBytes.bzip2(Seq(s"xx.wiki Приклад 101 desktop $count A$count"))
      val root = folder.resolve("dumps")
      val place = DumpBytes.put(root, dump.path, views(50))
      val dumps = Dumps(noNetwork, SliceStore(folder.resolve("slices")), DumpSource.folder(root))
      dumps.counts("xx.wiki", dump).total shouldBe 50
      assume(place.getFileSystem.supportedFileAttributeViews.contains("unix"), "no inodes here")
      val time = Files.getLastModifiedTime(place)
      views(60).length shouldBe views(50).length
      DumpBytes.replace(place, views(60))
      Files.getLastModifiedTime(place) shouldBe time
      dumps.counts("xx.wiki", dump).total shouldBe 60
    }

  it should "tell a missing file, and a missing root, by its place" in withFolder { folder =>
    val slices = SliceStore(folder.resolve("slices"))
    def missing(root: Path) =
      val dumps = Dumps(noNetwork, slices, DumpSource.folder(root))
      val one = the[PageviewsError.NoFile] thrownBy dumps.counts("xx.wiki", dump)
      the[PageviewsError.NoFile] thrownBy dumps.lines("xx.wiki", dump)(_ => ()) shouldBe one
      the[PageviewsError.NoFile] thrownBy dumps.counts("xx.wiki", Seq(dump))(_ => ()) shouldBe one
      one.path
    val absent = folder.resolve("absent")
    missing(absent) shouldBe absent.toString
    val root = folder.resolve("dumps")
    val place = DumpBytes.put(root, dump.path, file)
    Files.delete(place)
    missing(root) shouldBe place.toString
    Files.exists(folder.resolve("slices")) shouldBe false
  }

  it should "take any number of reads at once from one" in withFolder { folder =>
    val root = folder.resolve("dumps")
    DumpBytes.put(root, dump.path, file)
    for reads <- Vector(1, Dumps.SiteConnections + 1, 16) do
      val slices = SliceStore(folder.resolve(s"slices-$reads"))
      Dumps(noNetwork, slices, DumpSource.folder(root), reads)
        .counts("xx.wiki", dump)
        .total shouldBe (1 to 500).sum
    an[IllegalArgumentException] should be thrownBy
      Dumps(noNetwork, SliceStore(folder), DumpSource.folder(root), 0)
  }

  "Http" should "wait as the server asks and try again" in {
    val replies = Iterator(
      failure(StatusCode.TooManyRequests, Header("Retry-After", "7")),
      failure(StatusCode.ServiceUnavailable),
      json("""{"items":[{"views":3},{"views":4}]}""")
    )
    val server = Server { case _ => replies.next() }
    val api = PageviewsApi(server.http, uri"https://example.org/views")
    val day = LocalDate.of(2026, 1, 2)
    api.article("xx.wiki", PageTitle("Приклад / 1"), Agent.All, day, day.plusDays(1)) shouldBe 7
    server.waits.asScala.toVector shouldBe Vector(7.seconds, 4.seconds)
    server.sent.peek.uri.toString shouldBe
      "https://example.org/views/per-article/xx.wiki/all-access/all-agents/" +
      "%D0%9F%D1%80%D0%B8%D0%BA%D0%BB%D0%B0%D0%B4_%2F_1/daily/20260102/20260103"
  }

  it should "read a Retry-After that is a date" in {
    val at = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(90)
    val date = DateTimeFormatter.RFC_1123_DATE_TIME.format(at)
    val replies = Iterator(
      failure(StatusCode.TooManyRequests, Header("Retry-After", date)),
      json("""{"items":[{"views":3}]}""")
    )
    val server = Server { case _ => replies.next() }
    val day = LocalDate.of(2026, 1, 2)
    PageviewsApi(server.http, uri"https://example.org").total("xx.wiki", Agent.User, day, day)
    server.waits.peek.toSeconds should (be >= 80L and be <= 90L)
  }

  it should "keep no more of an answer than asked for" in {
    val server = Server { case _ => json("0123456789") }
    server.http.get(uri"https://example.org", Map.empty, 4).body.length shouldBe 4
  }

  it should "give up in the end" in {
    val server = Server { case _ => failure(StatusCode.TooManyRequests) }
    val api = PageviewsApi(server.http, uri"https://example.org")
    val day = LocalDate.of(2026, 1, 2)
    a[PageviewsError.Http] should be thrownBy api.total("xx.wiki", Agent.User, day, day)
    server.sent.size shouldBe 6
  }

  "PageviewsApi" should "read a top list, and a missing one as none" in {
    val day = LocalDate.of(2026, 1, 2)
    val server = Server {
      case r if r.uri.toString.endsWith("/top/xx.wiki/all-access/2026/01/02") =>
        json("""{"items":[{"articles":[{"article":"Приклад_1","views":5,"rank":1}]}]}""")
      case r if r.uri.toString.endsWith("/top/xx.wiki/all-access/2026/01/all-days") =>
        failure(StatusCode.NotFound)
    }
    val api = PageviewsApi(server.http, uri"https://example.org")
    api.top("xx.wiki", day) shouldBe Some(Vector(TopPage(PageTitle("Приклад 1"), 5, 1)))
    api.top("xx.wiki", YearMonth.from(day)) shouldBe None
  }
