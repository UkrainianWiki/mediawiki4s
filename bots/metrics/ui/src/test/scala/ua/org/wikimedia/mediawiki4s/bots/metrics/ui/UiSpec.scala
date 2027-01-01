package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.io.IOException
import java.net.URI
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.Sheet
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  FetchProblem,
  PageAddress,
  PublishedPage,
  PublishedSource,
  SheetAddress
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget.AskPublished
import ua.org.wikimedia.mediawiki4s.bots.metrics.{FakeReads, InputFiles}
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite

class UiSpec extends AnyFlatSpec with Matchers with Eventually with InputFiles:

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(30, Seconds))

  private val LongerThanTheTest = 60_000L
  private val Later = Instant.parse("2027-01-01T00:00:00Z")

  /** The engine over wikis that have nothing. */
  private def engine(store: Path)(
      options: Options,
      control: RunControl,
      tell: RunEvent => Unit
  ): Outcome =
    val files = HistorySite(Map.empty).files(store)
    val history = HistorySource(files, tell)
    Engine(FakeReads(), history, tell, () => Later, Some(Engine.SizesPatience), Some(control)).run(
      options
    )

  private final class Fixture(readPublished: ReadPublished, source: PublishedSource):
    def this(readPublished: ReadPublished) = this(readPublished, BudgetFixture.Nowhere)
    def this() = this((_, _, _) => fail("no published report is read"))

    val dir: Path = Files.createDirectory(folder().resolve("example-project"))
    val lines: ConcurrentLinkedQueue[String] = ConcurrentLinkedQueue()
    val opened: ConcurrentLinkedQueue[URI] = ConcurrentLinkedQueue()

    def project(at: Path): ProjectFolder = ProjectFolder(at, dir.resolveSibling("cache"))

    def serving(at: Path)(use: Page => Unit): Unit =
      val server = Ui.start(
        project(at),
        engine(dir.resolveSibling("history")),
        None,
        false,
        readPublished,
        new AskPublished:
          def apply[A](use: PublishedSource => A): A = use(source)
        ,
        lines.add(_): Unit,
        opened.add(_): Unit
      )
      try
        Using.resource(HttpClient.newHttpClient())(client =>
          use(Page(client, server.address, () => server.stop()))
        )
      finally server.stop()

  private final class Page(client: HttpClient, val address: URI, val stop: () => Unit):
    def get(path: String): HttpResponse[String] =
      client.send(
        HttpRequest.newBuilder(address.resolve(path)).build(),
        BodyHandlers.ofString(UTF_8)
      )

    def post(path: String, body: String): HttpResponse[String] =
      val request = HttpRequest
        .newBuilder(address.resolve(path))
        .header("Content-Type", "application/json")
        .POST(BodyPublishers.ofString(body, UTF_8))
        .build()
      client.send(request, BodyHandlers.ofString(UTF_8))

  "Ui.start" should "tell its address, open it and answer it with the page" in {
    val fixture = Fixture()
    import fixture.*
    serving(dir) { page =>
      lines.asScala.toVector shouldBe Vector(s"metrics ui: ${page.address}")
      opened.asScala.toVector shouldBe Vector(page.address)
      // The page itself is there only where it was built.
      val answer = page.get("")
      answer.statusCode should (be(200) or be(503))
      ujson.read(page.get("api/project").body)("name").str shouldBe "example-project"
    }
  }

  it should "tell no line of a budget, nor a sum, also when a request of it fails" in {
    val secret = "Example prizes 400.5"
    val failing = new PublishedSource:
      def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
        throw IllegalStateException(secret)
      def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
        throw IllegalStateException(secret)
    val fixture = Fixture((_, _, _) => fail("no published report is read"), failing)
    import fixture.*
    BudgetFixture.kept(dir, 2026)
    serving(dir) { page =>
      page.get("api/budget/2026").body should include("Example prizes")
      val asked = ujson.Obj(
        "address" -> BudgetFixture.Address,
        "year" -> 2026,
        "fund" -> "main",
        "fills" -> "granted"
      )
      val answer = page.post("api/budget/read", ujson.write(asked))
      answer.statusCode shouldBe 500
      answer.body should not include secret
      lines.asScala.toVector should have size 2
      lines.asScala.mkString should (not include "Example prizes" and not include "123.45" and
        not include "400.5")
    }
  }

  it should "check and count a project, whose report is then there" in {
    val fixture = Fixture()
    import fixture.*
    write(
      dir.resolve("activities.tsv"),
      Vector(
        "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin",
        "photos\tExample photos\tcontests\t2025-03-10\t2025-03-20\t\ttyped\t3\tfiles\t\t"
      )
    )
    serving(dir) { page =>
      val checked = page.post("api/check", """{"year": 2025}""")
      checked.statusCode shouldBe 200
      ujson.read(checked.body)("problems") shouldBe ujson.Arr()
      page
        .post("api/runs", """{"year": 2025, "keep": false, "history": false}""")
        .statusCode shouldBe 202
      eventually {
        val run = ujson.read(page.get("api/runs/current").body)
        run("ended") shouldBe ujson.Str("done")
        run("written") shouldBe ujson.True
      }
      Files.exists(dir.resolve("report-2025").resolve("report.json")) shouldBe true
    }
  }

  it should "end the reading of a published report with the server, with nothing to tell" in {
    val asked = CountDownLatch(1)
    val fixture = Fixture { (_, _, _) =>
      asked.countDown()
      Thread.sleep(LongerThanTheTest)
      fail("it was not ended")
    }
    import fixture.*
    write(
      dir.resolve("project.json"),
      Vector(
        """{"zone": "UTC", "language": "en",
          |"links": {"reports": {"2025": "https://meta.wikimedia.org/wiki/Report_2025"}}}""".stripMargin
      )
    )
    serving(dir) { page =>
      Thread.ofVirtual().start { () =>
        try page.post("api/reports/2025/published/read", "{}"): Unit
        // The server may end before it has answered.
        catch case _: IOException => ()
      }: Unit
      asked.await(LongerThanTheTest, TimeUnit.MILLISECONDS) shouldBe true
      // The client waits for its request to end.
      page.stop()
    }
    lines.asScala.toVector should have size 1
    Files.exists(dir.resolve("published-2025.tsv")) shouldBe false
  }

  it should "refuse a folder that is not there, and a file, as a wrong use" in {
    val fixture = Fixture()
    import fixture.*
    val file = write(dir.resolve("notes.txt"), Vector("notes"))
    for at <- Vector(dir.resolve("missing"), Path.of("../no such folder"), file) do
      val refused = intercept[UsageError](serving(at)(_ => ()))
      refused.getMessage shouldBe s"there is no folder \"$at\""
    lines.asScala shouldBe empty
    opened.asScala shouldBe empty
  }
