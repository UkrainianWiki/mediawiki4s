package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.CountDownLatch

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.w3c.dom.Element
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Cards, DisplayName}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.ReviewTable
import ua.org.wikimedia.mediawiki4s.bots.ui.{Response, Routes}
import ua.org.wikimedia.mediawiki4s.id.PageId

class WritePagesSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val folder: Path = Files.createTempDirectory("write-pages")
  private val suggested: Map[PageId, DisplayName] = Map(PageId(1) -> DisplayName("First", None))

  /** The fake wiki's period: one article in the list and one spare, a card of one row. */
  private def form(review: Path): Vector[(String, String)] = Vector(
    "language" -> "xx.wiki",
    "period" -> "dates",
    "from" -> "2026-01-01",
    "to" -> "2026-02-01",
    "selection" -> "top",
    "top" -> "1",
    "spare" -> "1",
    "review" -> review.toString
  )

  /** A folder of its own for one case's files. */
  private def fresh: Path = Files.createTempDirectory(folder, "run")

  private final case class Fixture(workspace: Workspace, routes: Handlers, place: Path):
    def review: Path = place.resolve("review.tsv")
    def list: Path = place.resolve("list.txt")
    def cards: Path = place.resolve("cards")
    def table: Path = place.resolve("table.tsv")

  private final case class Served(workspace: Workspace, routes: Handlers)

  private def served(sources: Sources): Served =
    val workspace = Workspace(tell => Engine(sources, tell), body => body())
    Served(workspace, Handlers(workspace, () => today, folder))

  /** A workspace counted over `sources`, its files in a folder of their own. */
  private def counted(sources: Sources): Fixture =
    val server = served(sources)
    val place = fresh
    post(server.routes, form(place.resolve("review.tsv")), "count").status shouldBe 200
    Fixture(server.workspace, server.routes, place)

  private def get(routes: Routes, path: String*): Response =
    routes(Sent.get(path))

  private def post(routes: Routes, fields: Vector[(String, String)], path: String*): Response =
    routes(Sent.post(fields, path))

  private def write(routes: Routes, list: Path, cards: Path, table: Path): Response =
    post(
      routes,
      Vector(
        "format" -> "text",
        "list" -> list.toString,
        "cards" -> cards.toString,
        "table" -> table.toString
      ),
      "write"
    )

  private def write(fixture: Fixture): Response =
    write(fixture.routes, fixture.list, fixture.cards, fixture.table)

  private def text(response: Response): String = String(response.body, UTF_8)

  private def element(markup: String, id: String): Element =
    Markup.parse(markup).byId(id).getOrElse(fail(s"no element $id"))

  /** The texts of the write's lines in `markup`. */
  private def lines(markup: String): Vector[String] =
    val items = element(markup, "write-lines").getElementsByTagName("li")
    Vector.tabulate(items.getLength)(items.item(_).getTextContent)

  private def run(workspace: Workspace): CountedRun = workspace.stage match
    case Stage.Counted(run) => run
    case other              => fail(s"not counted: ${other.toString}")

  "the Write step" should "offer the count's format and paths named by its period" in {
    val fixture = counted(FakeSources(suggested))
    val page = text(get(fixture.routes))
    val form = element(page, "write-form")
    form.getAttribute("hx-post") shouldBe "write"
    // A failure of the bot goes to the step's message: the step stays.
    form.getAttribute("hx-status:5xx") shouldBe "target:#write-message swap:innerHTML"
    element(page, "write-message")
    element(page, "input-list").getAttribute("value") shouldBe "list-2026-01-01-to-2026-02-01.txt"
    element(page, "input-cards").getAttribute("value") shouldBe "cards-2026-01-01-to-2026-02-01"
    element(page, "input-table").getAttribute("value") shouldBe ""
    val chosen = element(page, "input-format").getElementsByTagName("option")
    val options = Vector.tabulate(chosen.getLength)(chosen.item).collect { case e: Element => e }
    options.map(_.getAttribute("value")) shouldBe Vector("text", "wiki", "tsv")
    options.filter(_.hasAttribute("selected")).map(_.getAttribute("value")) shouldBe
      Vector("text")
  }

  it should "name a whole year's files by the year" in {
    WritePage.period(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)) shouldBe "2025"
    WritePage.period(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 30)) shouldBe
      "2025-01-01-to-2025-12-30"
    WritePage.period(LocalDate.of(2025, 1, 2), LocalDate.of(2026, 1, 1)) shouldBe
      "2025-01-02-to-2026-01-01"
  }

  it should "be sent beside the progress of an ended count, and be a placeholder before" in {
    val before = served(FakeSources(suggested)).routes
    val waiting = element(text(get(before)), "write")
    waiting.getTextContent should include("once a count has ended")
    Markup.parse(text(get(before))).byId("write-form") shouldBe None
    val fixture = counted(FakeSources(suggested))
    val markup = text(get(fixture.routes, "progress"))
    val section = element(markup, "write")
    section.getAttribute("hx-swap-oob") shouldBe "true"
    element(markup, "write-form")
  }

  "a write" should "write the list, the table and the cards, each line naming its file" in {
    val fixture = counted(FakeSources(suggested))
    val response = write(fixture)
    response.status shouldBe 200
    val markup = text(response)
    element(markup, "write").hasAttribute("hx-swap-oob") shouldBe false
    lines(markup) shouldBe Vector(
      s"list: ${fixture.list.toString}",
      s"review table: ${fixture.table.toString}"
    ) ++ Cards.files(fixture.cards).map(file => s"card: ${file.toString}")
    val ended = run(fixture.workspace)
    Files.readString(fixture.list, UTF_8) shouldBe Render.list(
      ended.reviewed.list,
      Format.Text,
      Labels.forWiki("xx.wiki"),
      ended.options.flag
    )
    Files.readString(fixture.table, UTF_8) shouldBe ReviewTable.write(ended.table, false)
    Cards.files(fixture.cards).forall(Files.isRegularFile(_)) shouldBe true
    // The form keeps what was posted.
    element(markup, "input-list").getAttribute("value") shouldBe fixture.list.toString
  }

  it should "write the list in the format chosen" in {
    val fixture = counted(FakeSources(suggested))
    val fields = Vector(
      "format" -> "wiki",
      "list" -> fixture.list.toString,
      "cards" -> fixture.cards.toString,
      "table" -> fixture.table.toString
    )
    post(fixture.routes, fields, "write").status shouldBe 200
    val ended = run(fixture.workspace)
    Files.readString(fixture.list, UTF_8) shouldBe Render.list(
      ended.reviewed.list,
      Format.Wiki,
      Labels.forWiki("xx.wiki"),
      ended.options.flag
    )
  }

  it should "refuse the list file and the cards' folder at one path, at both fields" in {
    val fixture = counted(FakeSources(suggested))
    val same = fixture.place.resolve("same")
    val inside = fixture.cards.resolve("cards.csv")
    Vector(same -> same, inside -> fixture.cards).foreach { (list, cards) =>
      val response = write(fixture.routes, list, cards, fixture.table)
      response.status shouldBe 422
      val markup = text(response)
      Vector("list", "cards").foreach { name =>
        val field = element(markup, s"field-$name")
        field.getAttribute("class") should include("cdx-field--status-error")
        field.getTextContent should include("give each its place")
      }
      Files.exists(list) shouldBe false
      Files.exists(cards) shouldBe false
      Files.exists(fixture.table) shouldBe false
    }
  }

  it should "refuse the list over the review table read in, at the table's field" in {
    val fixture = counted(FakeSources(suggested))
    val response = write(fixture.routes, fixture.review, fixture.cards, fixture.table)
    response.status shouldBe 422
    element(text(response), "field-table").getTextContent should include("give each its place")
    Files.exists(fixture.review) shouldBe false
  }

  it should "refuse a blank path at its field" in {
    val fixture = counted(FakeSources(suggested))
    val fields =
      Vector("format" -> "text", "list" -> " ", "cards" -> "", "table" -> fixture.table.toString)
    val response = post(fixture.routes, fields, "write")
    response.status shouldBe 422
    val markup = text(response)
    element(markup, "field-list").getTextContent should include("give the list file's path")
    element(markup, "field-cards").getTextContent should include("give the cards folder's path")
    Files.exists(fixture.table) shouldBe false
  }

  it should "refuse a format it does not know" in {
    val fixture = counted(FakeSources(suggested))
    val fields = Vector(
      "format" -> "html",
      "list" -> fixture.list.toString,
      "cards" -> fixture.cards.toString,
      "table" -> fixture.table.toString
    )
    val response = post(fixture.routes, fields, "write")
    response.status shouldBe 422
    element(text(response), "field-format").getTextContent should include(
      "Format is text, wiki or tsv"
    )
    Files.exists(fixture.list) shouldBe false
  }

  it should "write nothing when the list is short" in {
    val fixture = counted(FakeSources(suggested))
    Vector("1", "2").foreach { id =>
      post(
        fixture.routes,
        Vector("leave_out" -> "x", "card_name" -> ""),
        "review",
        id
      ).status shouldBe
        200
    }
    val response = write(fixture)
    response.status shouldBe 422
    element(text(response), "write-message").getTextContent should include(
      "list short by 1: raise Extra articles and count again"
    )
    Files.exists(fixture.list) shouldBe false
    Files.exists(fixture.table) shouldBe false
    Files.exists(fixture.cards) shouldBe false
  }

  it should "be refused while a count runs" in {
    val entered = CountDownLatch(1)
    val open = CountDownLatch(1)
    val inner = FakeSources(suggested)
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report =
        entered.countDown()
        open.await()
        inner.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        inner.names(wiki, rows, tell)
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets = inner.cardAssets(cache, tell)
    val threads = Vector.newBuilder[Thread]
    val workspace = Workspace(
      tell => Engine(sources, tell),
      body => (threads += Thread.ofPlatform().start(() => body())): Unit
    )
    val routes = Handlers(workspace, () => today, folder)
    val place = fresh
    post(routes, form(place.resolve("review.tsv")), "count").status shouldBe 200
    entered.await()
    val list = place.resolve("list.txt")
    val refused = write(routes, list, place.resolve("cards"), place.resolve("table.tsv"))
    refused.status shouldBe 409
    element(text(refused), "write-message").getTextContent should include("a count is running")
    open.countDown()
    threads.result().foreach(_.join())
    Files.exists(list) shouldBe false
  }

  it should "be refused before any count, and be a POST" in {
    val server = served(FakeSources(suggested))
    val workspace = server.workspace
    val routes = server.routes
    val place = fresh
    val list = place.resolve("list.txt")
    val refused = write(routes, list, place.resolve("cards"), place.resolve("table.tsv"))
    refused.status shouldBe 409
    element(text(refused), "write-message").getTextContent should include("count first")
    workspace.write(Format.Text, list, place.resolve("cards"), None) shouldBe
      Left(WriteRefusal.NoRun(Workspace.CountFirst))
    Files.exists(list) shouldBe false
    get(routes, "write").status shouldBe 405
  }

  it should "write the other files when one fails, and say why without a trace" in {
    val fixture = counted(FakeSources(suggested))
    val table = fixture.place.resolve("no-such-folder").resolve("table.tsv")
    val response = write(fixture.routes, fixture.list, fixture.cards, table)
    response.status shouldBe 200
    lines(text(response)) shouldBe Vector(
      s"list: ${fixture.list.toString}",
      s"the review table could not be written: ${table.toString} (NoSuchFileException)"
    ) ++ Cards.files(fixture.cards).map(file => s"card: ${file.toString}")
    Files.exists(fixture.list) shouldBe true
    Cards.files(fixture.cards).forall(Files.isRegularFile(_)) shouldBe true
  }

  it should "save the decisions that could not be saved before, and say where" in {
    val fixture = counted(FakeSources(suggested))
    val review = run(fixture.workspace).reviewPath
    Files.deleteIfExists(review)
    Files.createDirectories(review.resolve("inside"))
    def decide(why: String) =
      post(fixture.routes, Vector("leave_out" -> "", "card_name" -> why), "review", "1")
    decide("Uno").status shouldBe 200
    fixture.workspace.unsaved should not be empty
    // Still in the way: told, and everything else written.
    val still = lines(text(write(fixture)))
    still.head should startWith(s"the review table could not be written: ${review.toString}")
    still should contain(s"list: ${fixture.list.toString}")
    Files.delete(review.resolve("inside"))
    Files.delete(review)
    val response = text(write(fixture))
    lines(response).head shouldBe s"decisions saved: ${review.toString}"
    Files.readString(review, UTF_8) should include("Uno")
    fixture.workspace.unsaved shouldBe None
    element(response, "summary").getTextContent should not include "could not be written"
    lines(text(write(fixture))).exists(_.startsWith("decisions saved")) shouldBe false
  }

  it should "put a file whose path is a folder into it, under its usual name" in {
    val fixture = counted(FakeSources(suggested))
    val folder = Files.createDirectory(fixture.place.resolve("folder"))
    val said = lines(text(write(fixture.routes, folder, fixture.cards, folder)))
    val named = WritePage.defaults(run(fixture.workspace)).toMap
    said.take(2) shouldBe Vector(
      s"list: ${folder.resolve(named("list")).toString}",
      s"review table: ${folder.resolve("review.tsv").toString}"
    )
    Files.isRegularFile(folder.resolve("review.tsv")) shouldBe true
  }

  it should "write no copy of the review table unless a path is given, and say it is kept" in {
    val fixture = counted(FakeSources(suggested))
    val field = element(text(get(fixture.routes)), "field-table")
    field.getTextContent should include("Leave it empty unless you want a copy")
    field.getTextContent should not include "already saved"
    element(text(get(fixture.routes)), "input-table").getAttribute("value") shouldBe ""
    val fields = Vector(
      "format" -> "text",
      "list" -> fixture.list.toString,
      "cards" -> fixture.cards.toString,
      "table" -> " "
    )
    val response = post(fixture.routes, fields, "write")
    response.status shouldBe 200
    lines(text(response)).filter(_.contains("table")) shouldBe empty
    Files.exists(fixture.cards) shouldBe true
  }

  it should "resolve a relative path against the working directory" in {
    val fixture = counted(FakeSources(suggested))
    val relative = Path.of("no-such-folder-of-the-write-spec", "list.txt")
    val said = fixture.workspace.write(Format.Text, relative, fixture.cards, None)
    val absolute = relative.toAbsolutePath
    said.map(_.head) shouldBe
      Right(s"the list could not be written: ${absolute.toString} (NoSuchFileException)")
  }

  it should "write the list and the table without names, and say why the cards are not" in {
    val fixture = counted(FakeSources.failing(IOException("down")))
    val response = write(fixture)
    response.status shouldBe 200
    lines(text(response)) shouldBe Vector(
      s"list: ${fixture.list.toString}",
      s"review table: ${fixture.table.toString}",
      "cards not written: no names to give them"
    )
    Files.exists(fixture.list) shouldBe true
    Files.exists(fixture.table) shouldBe true
    Files.exists(fixture.cards) shouldBe false
  }

  it should "say why the cards are not written when their fonts cannot be loaded" in {
    val inner = FakeSources(suggested)
    val error = IOException("fonts out of reach")
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report = inner.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        inner.names(wiki, rows, tell)
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets = throw error
    val fixture = counted(sources)
    lines(text(write(fixture))).last shouldBe s"cards not written: ${Cards.describe(error)}"
    Files.exists(fixture.list) shouldBe true
    Files.exists(fixture.table) shouldBe true
  }
