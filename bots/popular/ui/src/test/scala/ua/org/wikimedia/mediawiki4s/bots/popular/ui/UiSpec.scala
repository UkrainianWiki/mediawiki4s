package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.net.{URI, URLEncoder}
import java.net.http.{HttpClient, HttpRequest}
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.DisplayName
import ua.org.wikimedia.mediawiki4s.id.PageId

class UiSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val today = LocalDate.of(2026, 12, 21)
  private val folder: Path = Files.createTempDirectory("ui")
  private val waitSeconds = 30L

  /** The folder and what the runs left in it, deepest first. */
  override def afterAll(): Unit =
    val all = Using.resource(Files.walk(folder))(_.iterator.asScala.toVector)
    all.sortBy(_.getNameCount)(using Ordering.Int.reverse).foreach(Files.delete)

  private final case class Started(server: Server, lines: Vector[String], opened: Vector[URI])

  private def started(sources: Sources): Started =
    val lines = ConcurrentLinkedQueue[String]()
    val opened = ConcurrentLinkedQueue[URI]()
    val server =
      Ui.start(
        sources,
        () => today,
        folder.resolve("cache"),
        lines.add(_): Unit,
        opened.add(_): Unit
      )
    Started(server, lines.asScala.toVector, opened.asScala.toVector)

  private def serving[A](sources: Sources)(test: (Started, HttpClient) => A): A =
    val ui = started(sources)
    val client = HttpClient.newHttpClient()
    try test(ui, client)
    finally
      client.close()
      ui.server.stop()

  private def form(fields: (String, String)*): String =
    fields
      .map((name, value) => s"${URLEncoder.encode(name, UTF_8)}=${URLEncoder.encode(value, UTF_8)}")
      .mkString("&")

  "Ui.start" should "print its address, with the token, and open it" in {
    serving(FakeSources(Map.empty)) { (ui, _) =>
      val address = ui.server.address
      address.toString should fullyMatch regex "http://127\\.0\\.0\\.1:[0-9]+/[0-9a-f]{32}/"
      ui.lines shouldBe Vector(s"popular ui: $address")
      ui.opened shouldBe Vector(address)
    }
  }

  "Ui.guardedBrowse" should "tell a browser that cannot be opened, a linkage error too" in {
    val failures: Vector[Throwable] =
      Vector(UnsatisfiedLinkError("no awt"), IllegalStateException("headless"))
    for failure <- failures do
      val lines = Vector.newBuilder[String]
      Ui.guardedBrowse(_ => throw failure, line => (lines += line): Unit)(URI.create("http://x/"))
      lines.result() shouldBe Vector(
        s"the browser could not be opened (${failure.getClass.getSimpleName}): open the address"
      )
  }

  "Ui.start" should "answer the printed address with the page" in {
    serving(FakeSources(Map.empty)) { (ui, client) =>
      val printed = URI.create(ui.lines.head.stripPrefix("popular ui: "))
      val response =
        client.send(HttpRequest.newBuilder(printed).build(), BodyHandlers.ofString(UTF_8))
      response.statusCode shouldBe 200
      response.body should include("<title>Popular articles</title>")
    }
  }

  it should "count on a virtual thread of its own, not on the request's" in {
    val counting = CountDownLatch(1)
    val thread = AtomicReference(Option.empty[Thread])
    val fake = FakeSources(Map.empty[PageId, DisplayName])
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report =
        thread.set(Some(Thread.currentThread))
        counting.countDown()
        fake.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        fake.names(wiki, rows, tell)
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets = fake.cardAssets(cache, tell)
    serving(sources) { (ui, client) =>
      val body = form(
        "wiki" -> "xx.wiki",
        "period" -> "dates",
        "from" -> "2026-01-01",
        "to" -> "2026-02-01",
        "selection" -> "top",
        "top" -> "1",
        "spare" -> "1",
        "card-rows" -> "1",
        "review" -> folder.resolve("review.tsv").toString
      )
      val request = HttpRequest
        .newBuilder(ui.server.address.resolve("count"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString(body, UTF_8))
        .build()
      client.send(request, BodyHandlers.ofString(UTF_8)).statusCode shouldBe 200
      counting.await(waitSeconds, TimeUnit.SECONDS) shouldBe true
      val counter = thread.get.getOrElse(fail("no count"))
      counter.isVirtual shouldBe true
      counter.getName shouldBe Ui.CountThread
    }
  }
