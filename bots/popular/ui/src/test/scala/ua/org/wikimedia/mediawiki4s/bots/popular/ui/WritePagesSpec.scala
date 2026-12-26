package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.CountDownLatch

import scala.util.Using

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

  /** How the files of the count are named: its wiki and its period. */
  private val Named = "xx.wiki-2026-01-01-to-2026-02-01"

  /** A folder of its own for one case's files. */
  private def fresh: Path = Files.createTempDirectory(folder, "run")

  private final case class Fixture(workspace: Workspace, routes: Handlers, place: Path):
    def review: Path = place.resolve("review.tsv")
    def list: Path = place.resolve(s"list-$Named.txt")
    def cards: Path = place.resolve(s"cards-$Named")
    def table: Path = place.resolve(s"review-$Named.tsv")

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

  private def write(routes: Routes, place: Path, more: (String, String)*): Response =
    post(routes, Vector("format" -> "text", "folder" -> place.toString) ++ more, "write")

  /** A write with the copy of the review table. */
  private def write(fixture: Fixture): Response =
    write(fixture.routes, fixture.place, "copy" -> "on")

  /** The elements `tag` in the element `id`. */
  private def within(markup: String, id: String, tag: String): Vector[Element] =
    val found = element(markup, id).getElementsByTagName(tag)
    Vector.tabulate(found.getLength)(found.item).collect { case e: Element => e }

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

  "the Write step" should "offer the count's format and one folder, and name its files" in {
    val fixture = counted(FakeSources(suggested))
    val page = text(get(fixture.routes))
    val form = element(page, "write-form")
    form.getAttribute("hx-post") shouldBe "write"
    // A failure of the bot goes to the step's message: the step stays.
    form.getAttribute("hx-status:5xx") shouldBe "target:#write-message swap:innerHTML"
    element(page, "write-message")
    element(page, "input-folder").getAttribute("value") shouldBe Path.of("").toAbsolutePath.toString
    element(page, "input-copy").hasAttribute("checked") shouldBe false
    val files = element(page, "write-files").getTextContent
    files should include(s"list-$Named.txt")
    files should include(s"review-$Named.tsv")
    files should include(s"cards-$Named")
    within(page, "write-files", "a").map(_.getAttribute("href")) shouldBe
      Vector("download/list/text", "download/table") ++
      Cards.files(Path.of("")).map(file => s"download/cards/${file.toString}")
    within(page, "write-files", "a").forall(_.hasAttribute("download")) shouldBe true
    val chosen = element(page, "input-format").getElementsByTagName("option")
    val options = Vector.tabulate(chosen.getLength)(chosen.item).collect { case e: Element => e }
    options.map(_.getAttribute("value")) shouldBe Vector("text", "wiki", "tsv")
    options.filter(_.hasAttribute("selected")).map(_.getAttribute("value")) shouldBe
      Vector("text")
  }

  it should "name a whole year's files by the year" in {
    WriteFiles.period(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)) shouldBe "2025"
    WriteFiles.period(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 30)) shouldBe
      "2025-01-01-to-2025-12-30"
    WriteFiles.period(LocalDate.of(2025, 1, 2), LocalDate.of(2026, 1, 1)) shouldBe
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
    element(markup, "input-folder").getAttribute("value") shouldBe fixture.place.toString
    element(markup, "input-copy").hasAttribute("checked") shouldBe true
  }

  it should "write the list in the format chosen" in {
    val fixture = counted(FakeSources(suggested))
    post(
      fixture.routes,
      Vector("format" -> "wiki", "folder" -> fixture.place.toString),
      "write"
    ).status shouldBe 200
    val ended = run(fixture.workspace)
    Files.readString(fixture.list, UTF_8) shouldBe Render.list(
      ended.reviewed.list,
      Format.Wiki,
      Labels.forWiki("xx.wiki"),
      ended.options.flag
    )
  }

  it should "refuse the list over the review table read in, at the folder" in {
    val server = served(FakeSources(suggested))
    val place = fresh
    val review = place.resolve(s"list-$Named.txt")
    post(server.routes, form(review), "count").status shouldBe 200
    val response = write(server.routes, place)
    response.status shouldBe 422
    element(text(response), "field-folder").getTextContent should include("give each its place")
    Files.exists(review) shouldBe false
  }

  it should "refuse a blank folder, one that is not there and a file, at its field" in {
    val fixture = counted(FakeSources(suggested))
    val file = Files.writeString(fixture.place.resolve("notes.txt"), "mine", UTF_8).toString
    val missing = fixture.place.resolve("no-such-folder").toString
    val told = Vector(
      " " -> "choose a folder",
      missing -> s"there is no folder $missing",
      file -> s"there is no folder $file"
    )
    told.foreach { (typed, why) =>
      val response =
        post(fixture.routes, Vector("format" -> "text", "folder" -> typed), "write")
      response.status shouldBe 422
      val field = element(text(response), "field-folder")
      field.getAttribute("class") should include("cdx-field--status-error")
      field.getTextContent should include(why)
      element(text(response), "input-folder").getAttribute("value") shouldBe typed
    }
    Files.exists(fixture.cards) shouldBe false
  }

  it should "refuse a format it does not know" in {
    val fixture = counted(FakeSources(suggested))
    val fields = Vector("format" -> "html", "folder" -> fixture.place.toString)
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
    element(text(response), "write-held").getTextContent should include(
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
    val refused = write(routes, place)
    refused.status shouldBe 409
    element(text(refused), "write-message").getTextContent should include("a count is running")
    open.countDown()
    threads.result().foreach(_.join())
    Files.exists(place.resolve(s"list-$Named.txt")) shouldBe false
  }

  it should "be refused before any count, and be a POST" in {
    val server = served(FakeSources(suggested))
    val workspace = server.workspace
    val routes = server.routes
    val place = fresh
    val refused = write(routes, place)
    refused.status shouldBe 409
    element(text(refused), "write-message").getTextContent should include("count first")
    workspace.write(Format.Text, place, false) shouldBe
      Left(WriteRefusal.NoRun(Workspace.CountFirst))
    Using.resource(Files.list(place))(_.count) shouldBe 0
    get(routes, "write").status shouldBe 405
  }

  it should "write the other files when one fails, and say why without a trace" in {
    val fixture = counted(FakeSources(suggested))
    Files.createDirectories(fixture.list.resolve("inside"))
    val response = write(fixture)
    response.status shouldBe 200
    lines(text(response)) shouldBe Vector(
      s"the list could not be written: ${fixture.list.toString} (FileSystemException)",
      s"review table: ${fixture.table.toString}"
    ) ++ Cards.files(fixture.cards).map(file => s"card: ${file.toString}")
    Files.exists(fixture.table) shouldBe true
    Cards.files(fixture.cards).forall(Files.isRegularFile(_)) shouldBe true
  }

  it should "save the decisions that could not be saved before, and say where" in {
    val fixture = counted(FakeSources(suggested))
    val review = run(fixture.workspace).reviewPath
    Files.deleteIfExists(review)
    Files.createDirectories(review.resolve("inside"))
    def decide(why: String) =
      post(fixture.routes, Vector("reason" -> "", "card_name" -> why), "review", "1")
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

  it should "write no copy of the review table unless it is asked for" in {
    val fixture = counted(FakeSources(suggested))
    val response = write(fixture.routes, fixture.place)
    response.status shouldBe 200
    lines(text(response)).filter(_.contains("table")) shouldBe empty
    Files.exists(fixture.table) shouldBe false
    Files.exists(fixture.cards) shouldBe true
  }

  it should "offer the folder of the last write afterwards" in {
    val fixture = counted(FakeSources(suggested))
    write(fixture).status shouldBe 200
    element(text(get(fixture.routes)), "input-folder").getAttribute("value") shouldBe
      fixture.place.toString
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

  "a list held back" should "be told in the Write step as soon as a decision leaves it short" in {
    val fixture = counted(FakeSources(suggested))
    element(text(get(fixture.routes)), "write-held").getTextContent shouldBe ""
    def decide(id: String, ticked: Boolean): String =
      val tick = Option.when(ticked)("leave_out" -> "on").toVector
      text(post(fixture.routes, tick :+ ("card_name" -> ""), "review", id))
    decide("1", true): Unit
    val held = element(decide("2", true), "write-held")
    held.getAttribute("hx-swap-oob") shouldBe "true"
    held.getTextContent should include("list short by 1")
    get(fixture.routes, "download", "list", "text").status shouldBe 409
    get(fixture.routes, "download", "table").status shouldBe 200
    element(decide("2", false), "write-held").getTextContent shouldBe ""
    get(fixture.routes, "download", "list", "text").status shouldBe 200
  }

  it should "be told with the reasons a refused write gave, not those of an earlier run" in {
    val counted = run(this.counted(FakeSources(suggested)).workspace)
    val none = Vector.empty
    val fields = WritePage.defaults(counted, folder)
    val why = Vector("list short by 1")
    val step = WritePage.section(Some(counted), fields, none, why, none, none, false)
    element(step.text, "write-held").getTextContent should include("list short by 1")
  }

  "the format" should "change the list's name and download as it is chosen" in {
    val fixture = counted(FakeSources(suggested))
    val changed = post(fixture.routes, Vector("format" -> "tsv"), "write", "files")
    changed.status shouldBe 200
    element(text(changed), "write-files").getTextContent should include(s"list-$Named.tsv")
    within(text(changed), "write-files", "a").head.getAttribute("href") shouldBe "download/list/tsv"
    post(fixture.routes, Vector("format" -> "html"), "write", "files").status shouldBe 422
    val before = served(FakeSources(suggested)).routes
    post(before, Vector("format" -> "tsv"), "write", "files").status shouldBe 409
  }

  "a download" should "be the file a write would write, by its name" in {
    val fixture = counted(FakeSources(suggested))
    write(fixture).status shouldBe 200
    def same(file: Path, name: String, path: String*) =
      val response = get(fixture.routes, "download" +: path*)
      response.status shouldBe 200
      response.headers shouldBe Vector("Content-Disposition" -> s"attachment; filename=\"$name\"")
      text(response) shouldBe Files.readString(file, UTF_8)
    same(fixture.list, s"list-$Named.txt", "list", "text")
    same(fixture.table, s"review-$Named.tsv", "table")
    Cards.files(fixture.cards).foreach { file =>
      val name = file.getFileName.toString
      same(file, name, "cards", name)
    }
  }

  it should "be nothing for another name, and be refused before a count has ended" in {
    val routes = counted(FakeSources(suggested)).routes
    Vector(Vector("cards", "other.svg"), Vector("list", "html"), Vector("other")).foreach { path =>
      get(routes, "download" +: path*).status shouldBe 404
    }
    post(routes, Vector.empty, "download", "table").status shouldBe 405
    val before = served(FakeSources(suggested)).routes
    Vector(Vector("cards", "cards.csv"), Vector("list", "text"), Vector("table")).foreach { path =>
      get(before, "download" +: path*).status shouldBe 409
    }
  }

  it should "not be offered for cards that cannot be drawn" in {
    val fixture = counted(FakeSources.failing(IOException("down")))
    within(text(get(fixture.routes)), "write-files", "a").map(_.getAttribute("href")) shouldBe
      Vector("download/list/text", "download/table")
    get(fixture.routes, "download", "cards", "cards.csv").status shouldBe 409
  }

  /** The folder a button sends: htmx leaves out the value of a button inside a form. */
  private def sent(button: Element): String = ujson.read(button.getAttribute("hx-vals"))("at").str

  "browsing" should "show the folders of the one typed, and lead into them and out" in {
    val fixture = counted(FakeSources(suggested))
    val place = fixture.place
    Vector("beta", "Alpha", ".hidden").foreach(name => Files.createDirectory(place.resolve(name)))
    Files.writeString(place.resolve("notes.txt"), "mine", UTF_8)
    val shown = text(post(fixture.routes, Vector("folder" -> place.toString), "write", "folders"))
    val buttons = within(shown, "folder-list", "button")
    buttons.map(sent) shouldBe
      Vector(place.getParent, place.resolve("Alpha"), place.resolve("beta")).map(_.toString)
    buttons.map(_.getAttribute("type")).distinct shouldBe Vector("button")
    element(shown, "folder-list").getTextContent should not include "notes.txt"
    element(shown, "folder-at").getTextContent should include(place.toString)
    // A click on a folder wins over the one in the field.
    val inside = Vector("folder" -> place.toString, "at" -> place.resolve("beta").toString)
    val beta = text(post(fixture.routes, inside, "write", "folders"))
    element(beta, "folder-at").getTextContent should include(place.resolve("beta").toString)
    sent(element(beta, "folder-use")) shouldBe place.resolve("beta").toString
  }

  it should "begin at the nearest folder that is there" in {
    val fixture = counted(FakeSources(suggested))
    val missing = fixture.place.resolve("no").resolve("such")
    val shown = text(post(fixture.routes, Vector("folder" -> missing.toString), "write", "folders"))
    sent(element(shown, "folder-use")) shouldBe fixture.place.toString
    val nothing = text(post(fixture.routes, Vector("folder" -> " "), "write", "folders"))
    sent(element(nothing, "folder-use")) shouldBe
      Path.of("").toAbsolutePath.toString
  }

  it should "put the folder chosen in the field and remember it" in {
    val fixture = counted(FakeSources(suggested))
    val fields = Vector("folder" -> "/else", "at" -> fixture.place.toString)
    val chosen = post(fixture.routes, fields, "write", "folder")
    chosen.status shouldBe 200
    element(text(chosen), "folder-place")
    element(text(chosen), "input-folder").getAttribute("value") shouldBe fixture.place.toString
    element(text(get(fixture.routes)), "input-folder").getAttribute("value") shouldBe
      fixture.place.toString
  }
