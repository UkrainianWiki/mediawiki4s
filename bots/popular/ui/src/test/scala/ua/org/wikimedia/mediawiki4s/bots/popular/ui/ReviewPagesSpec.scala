package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.{IOException, StringReader}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.nio.file.attribute.FileTime
import java.time.LocalDate
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.w3c.dom.Element
import org.xml.sax.InputSource
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.DisplayName
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Decision, Review, ReviewTable}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Response, Routes}
import ua.org.wikimedia.mediawiki4s.id.PageId

class ReviewPagesSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val folder: Path = Files.createTempDirectory("review-pages")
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

  /** A review path that names nothing yet, in a folder of its own. */
  private def freshReview: Path =
    Files.createTempDirectory(folder, "run").resolve("review.tsv")

  private final case class Fixture(workspace: Workspace, routes: Handlers, review: Path)

  /** A workspace counted over `sources` with the review table at `review`. */
  private def counted(sources: Sources, review: Path): Fixture =
    val workspace = Workspace(tell => Engine(sources, tell), body => body())
    val routes = Handlers(workspace, () => today, folder)
    post(routes, form(review), "count").status shouldBe 200
    Fixture(workspace, routes, review)

  private def counted(sources: Sources): Fixture = counted(sources, freshReview)

  private def get(routes: Routes, path: String*): Response =
    routes(Sent.get(path))

  private def post(routes: Routes, fields: Vector[(String, String)], path: String*): Response =
    routes(Sent.post(fields, path))

  private def decide(fixture: Fixture, id: String, leaveOut: String, cardName: String): Response =
    post(fixture.routes, Vector("leave_out" -> leaveOut, "card_name" -> cardName), "review", id)

  private def text(response: Response): String = String(response.body, UTF_8)

  private def element(markup: String, id: String): Element =
    Markup.parse(markup).byId(id).getOrElse(fail(s"no element $id"))

  private def run(workspace: Workspace): CountedRun = workspace.stage match
    case Stage.Counted(run) => run
    case other              => fail(s"not counted: ${other.toString}")

  /** The elements `name` inside `parent`, in order. */
  private def within(parent: Element, name: String): Vector[Element] =
    val found = parent.getElementsByTagName(name)
    Vector.tabulate(found.getLength)(found.item).collect { case child: Element => child }

  /** The previews' images in `markup`, in order. */
  private def previews(markup: String): Vector[Element] =
    within(element(markup, "cards"), "figure").flatMap(within(_, "img").headOption)

  /** The SVG of a preview's data address, read as XML. */
  private def svg(image: Element): Element =
    val prefix = "data:image/svg+xml;base64,"
    val source = image.getAttribute("src")
    source should startWith(prefix)
    val decoded = String(Base64.getDecoder.decode(source.drop(prefix.length)), UTF_8)
    val builder = DocumentBuilderFactory.newInstance.newDocumentBuilder()
    builder.parse(InputSource(StringReader(decoded))).getDocumentElement

  private def table(fixture: Fixture, decisions: Vector[Decision]): String =
    val counted = run(fixture.workspace)
    ReviewTable.write(
      Review.table(
        counted.report.ranking.rows,
        decisions,
        Map(PageId(1) -> "First"),
        counted.options.flag
      ),
      false
    )

  "the page after a count" should "show a row per counted article, the summary and the cards" in {
    val sources = FakeSources(suggested)
    val fixture = counted(sources)
    val page = text(get(fixture.routes))
    element(page, "row-1").getTextContent should include("One")
    element(page, "row-2").getTextContent should include("Two")
    Markup.parse(page).byId("row-3") shouldBe None
    element(page, "summary").getTextContent should include(
      "list: 1 of 1 articles (0 left out, 1 spare unused)"
    )
    // The cards ask for themselves once on the page: the page does not wait for fonts and logos.
    val placeholder = element(page, "cards")
    placeholder.getAttribute("hx-get") shouldBe "cards"
    placeholder.getAttribute("hx-trigger") shouldBe "load"
    placeholder.getAttribute("hx-swap") shouldBe "outerHTML"
    // A failure to draw them is told inside the step, which stays for the later previews.
    placeholder.getAttribute("hx-status:5xx") shouldBe "target:#drawing-message swap:innerHTML"
    element(page, "drawing-message").getTextContent shouldBe "Drawing the cards."
    element(page, "review-message")
    sources.calls.filter(_.startsWith("cardAssets")) shouldBe Vector.empty[String]
    val drawn = get(fixture.routes, "cards")
    drawn.status shouldBe 200
    element(text(drawn), "cards").hasAttribute("hx-get") shouldBe false
    previews(text(drawn)).map(_.getAttribute("alt")) shouldBe Vector(
      "Blue square card",
      "Blue story card",
      "Codex square card",
      "Codex story card"
    )
    Files.exists(fixture.review) shouldBe false
  }

  it should "send the review and the cards' placeholder beside the progress of an ended count" in {
    val sources = FakeSources(suggested)
    val fixture = counted(sources)
    val markup = text(get(fixture.routes, "progress"))
    element(markup, "progress-fragment")
    element(markup, "review").getAttribute("hx-swap-oob") shouldBe "true"
    val cards = element(markup, "cards")
    cards.getAttribute("hx-swap-oob") shouldBe "true"
    cards.getAttribute("hx-get") shouldBe "cards"
    cards.getAttribute("hx-trigger") shouldBe "load"
    cards.getElementsByTagName("img").getLength shouldBe 0
    // Neither the count's answer nor the poll loads the cards' fonts and logos.
    sources.calls.filter(_.startsWith("cardAssets")) shouldBe Vector.empty[String]
  }

  "GET cards" should "answer a placeholder before a count has ended" in {
    val workspace = Workspace(tell => Engine(FakeSources(suggested), tell), body => body())
    val routes = Handlers(workspace, () => today, folder)
    val response = get(routes, "cards")
    response.status shouldBe 200
    element(text(response), "cards").getTextContent should include("once a count has ended")
  }

  it should "post a row's two inputs on change, and flag a row outside the cut-offs" in {
    val page = text(get(counted(FakeSources(suggested)).routes))
    Vector("leave_out", "card_name").foreach { name =>
      val input = element(page, s"input-$name-1")
      input.getAttribute("name") shouldBe name
      input.getAttribute("hx-post") shouldBe "review/1"
      input.getAttribute("hx-trigger") shouldBe "change"
      // The answer swaps nothing into the row, where the person may be typing in its other input:
      // the summary and the cards come out of band, a refusal or a failure to the review's message.
      input.hasAttribute("hx-target") shouldBe false
      input.getAttribute("hx-swap") shouldBe "none"
      input.getAttribute("hx-include") shouldBe "closest tr"
      input.getAttribute("hx-status:4xx") shouldBe "target:#review-message swap:innerHTML"
      input.getAttribute("hx-status:5xx") shouldBe "target:#review-message swap:innerHTML"
    }
    element(page, "input-card_name-1").getAttribute("placeholder") shouldBe "First"
    element(page, "input-leave_out-1").getAttribute("placeholder") shouldBe "e.g. main page"
    element(page, "review").getTextContent should include("An empty field keeps it.")
    element(page, "row-2").getElementsByTagName("svg").getLength shouldBe 1
    element(page, "row-1").getElementsByTagName("svg").getLength shouldBe 0
  }

  "a card's preview" should "open the card in full at a click and offer its file" in {
    val fixture = counted(FakeSources(suggested))
    val markup = text(get(fixture.routes, "cards"))
    val figures = within(element(markup, "cards"), "figure")
    figures should have size 4
    val files = figures.map { figure =>
      val image = within(figure, "img").head
      val open = within(figure, "button").head
      open.getAttribute("aria-label") should endWith("in full")
      within(open, "img").head shouldBe image
      val full = element(markup, open.getAttribute("popovertarget"))
      full.hasAttribute("popover") shouldBe true
      within(full, "img").map(_.getAttribute("src")) shouldBe Vector(image.getAttribute("src"))
      within(full, "button").map(_.getAttribute("popovertargetaction")) shouldBe Vector("hide")
      val file = within(figure, "a").head
      val name = file.getAttribute("download")
      // Never the image's data address, which the desktop app's window does not open
      file.getAttribute("href") shouldBe s"download/cards/$name"
      val saved = get(fixture.routes, "download", "cards", name)
      saved.status shouldBe 200
      val shown = image.getAttribute("src").drop("data:image/svg+xml;base64,".length)
      Base64.getEncoder.encodeToString(saved.body) shouldBe shown
      name
    }
    files shouldBe
      Vector("blue-square.svg", "blue-story.svg", "codex-square.svg", "codex-story.svg")
  }

  "a decision" should "leave an article out: the row, the summary, the previews and the table" in {
    val fixture = counted(FakeSources(suggested))
    val response = decide(fixture, "1", "a duplicate", "")
    response.status shouldBe 200
    val markup = text(response)
    element(markup, "input-leave_out-1").getAttribute("value") shouldBe "a duplicate"
    val summary = element(markup, "summary")
    summary.getAttribute("hx-swap-oob") shouldBe "true"
    summary.getTextContent should include("list: 1 of 1 articles (1 left out, 0 spare unused)")
    element(markup, "cards").getAttribute("hx-swap-oob") shouldBe "true"
    val first = svg(previews(markup).head).getTextContent
    first should include("Two")
    first should not include "First"
    val decisions = Vector(Decision(Some(PageId(1)), PageTitle("One"), None, Some("a duplicate")))
    Files.readString(fixture.review, UTF_8) shouldBe table(fixture, decisions)
    run(fixture.workspace).decisions shouldBe decisions
    fixture.workspace.reviewed.map(_.list.map(_.article.title)) shouldBe Some(Vector("Two"))
  }

  it should "clear a refusal's message once a decision is taken" in {
    val fixture = counted(FakeSources(suggested))
    val message = element(text(decide(fixture, "1", "a duplicate", "")), "review-message")
    message.getAttribute("hx-swap-oob") shouldBe "true"
    message.getChildNodes.getLength shouldBe 0
  }

  it should "carry a card name escaped to the row, as text to the cards and as one cell" in {
    val fixture = counted(FakeSources(suggested))
    val markup = text(decide(fixture, "1", "", " A & <B>\tC "))
    markup should not include "<B>"
    markup should include("""value="A &amp; &lt;B&gt; C"""")
    element(markup, "input-card_name-1").getAttribute("value") shouldBe "A & <B> C"
    svg(previews(markup).head).getTextContent should include("A & <B> C")
    val decisions = Vector(Decision(Some(PageId(1)), PageTitle("One"), Some("A & <B> C"), None))
    val written = Files.readString(fixture.review, UTF_8)
    written shouldBe table(fixture, decisions)
    val one = written.linesIterator.find(_.contains("\tOne\t")).getOrElse(fail("no row for One"))
    one.split("\t", -1).toVector.length shouldBe ReviewTable.Columns.size - 1
  }

  it should "keep a decision the table had by title, now with its page id" in {
    val review = freshReview
    Files.writeString(review, "title\tleave_out\tcard_name\nTwo\t\tSecond one\n", UTF_8)
    val fixture = counted(FakeSources(suggested), review)
    decide(fixture, "1", "", "Uno").status shouldBe 200
    run(fixture.workspace).decisions shouldBe Vector(
      Decision(None, PageTitle("Two"), Some("Second one"), None),
      Decision(Some(PageId(1)), PageTitle("One"), Some("Uno"), None)
    )
    decide(fixture, "2", "", "Deux").status shouldBe 200
    run(fixture.workspace).decisions shouldBe Vector(
      Decision(Some(PageId(2)), PageTitle("Two"), Some("Deux"), None),
      Decision(Some(PageId(1)), PageTitle("One"), Some("Uno"), None)
    )
  }

  it should "tell in the summary how short the list is" in {
    val fixture = counted(FakeSources(suggested))
    decide(fixture, "1", "a duplicate", "").status shouldBe 200
    val short = text(decide(fixture, "2", "a list", ""))
    element(short, "summary").getTextContent should include(
      "list short by 1: raise Extra articles and count again"
    )
    element(text(get(fixture.routes)), "summary").getTextContent should include(
      "list short by 1: raise Extra articles and count again"
    )
    element(text(decide(fixture, "2", "", "")), "summary").getTextContent should not include
      "list short"
  }

  it should "keep a row for an article this count lacks when it writes a decision" in {
    val review = freshReview
    Files.writeString(review, "page_id\ttitle\tleave_out\tcard_name\n9\tNine\tgone\t\n", UTF_8)
    val fixture = counted(FakeSources(suggested), review)
    decide(fixture, "1", "", "Uno").status shouldBe 200
    val decisions = Vector(
      Decision(Some(PageId(9)), PageTitle("Nine"), None, Some("gone")),
      Decision(Some(PageId(1)), PageTitle("One"), Some("Uno"), None)
    )
    run(fixture.workspace).decisions shouldBe decisions
    val written = Files.readString(review, UTF_8)
    written shouldBe table(fixture, decisions)
    written.linesIterator.toVector.last.split("\t", -1).toVector shouldBe
      Vector("", "9", "Nine", "", "", "", "", "", "gone")
  }

  it should "answer 404 for a page id the count does not hold" in {
    val fixture = counted(FakeSources(suggested))
    Vector("3", "0", "-1", "+1", "one", "99999999999999999999").foreach { id =>
      val response = decide(fixture, id, "x", "")
      response.status shouldBe 404
      text(response) should include("not in this count")
    }
    Files.exists(fixture.review) shouldBe false
    fixture.workspace.decide(PageId(3), Some("x"), None) shouldBe Left(Workspace.NotInCount)
  }

  it should "be a POST" in {
    get(counted(FakeSources(suggested)).routes, "review", "1").status shouldBe 405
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
    val review = freshReview
    post(routes, form(review), "count").status shouldBe 200
    entered.await()
    val refused = post(routes, Vector("leave_out" -> "x"), "review", "1")
    refused.status shouldBe 409
    text(refused) should include("a count is running")
    workspace.decide(PageId(1), Some("x"), None) shouldBe Left(Workspace.Running)
    open.countDown()
    threads.result().foreach(_.join())
    Files.exists(review) shouldBe false
  }

  it should "be refused before any count" in {
    val workspace = Workspace(tell => Engine(FakeSources(suggested), tell), body => body())
    workspace.decide(PageId(1), Some("x"), None) shouldBe Left(Workspace.NoCount)
    workspace.reviewed shouldBe None
    workspace.previews shouldBe Left(Workspace.NoCount)
  }

  it should "show the titles of a table with two rows for one article in the summary" in {
    val review = freshReview
    Files.writeString(review, "page_id\ttitle\tleave_out\n1\tOne\t\n\tOne\told\n", UTF_8)
    val fixture = counted(FakeSources(suggested), review)
    // The engine's line, and the UI's clause about the decisions it saves.
    val conflict = Engine.conflict(review.toString, PageTitle("One")) +
      ", then count again; a decision saved before that writes both back"
    element(text(get(fixture.routes)), "summary").getTextContent should include(conflict)
    element(text(decide(fixture, "2", "", "")), "summary").getTextContent should include(conflict)
  }

  it should "keep the decision when the table cannot be written, and say so" in {
    val review = folder.resolve("no-such-folder").resolve("review.tsv")
    val fixture = counted(FakeSources(suggested), review)
    val response = decide(fixture, "1", "a duplicate", "")
    response.status shouldBe 200
    val markup = text(response)
    element(markup, "input-leave_out-1").getAttribute("value") shouldBe "a duplicate"
    val summary = element(markup, "summary").getTextContent
    summary should include("the review table could not be written:")
    summary should not include "\tat "
    fixture.workspace.unsaved.map(_.startsWith("the review table could not be written:")) shouldBe
      Some(true)
    run(fixture.workspace).decisions shouldBe Vector(
      Decision(Some(PageId(1)), PageTitle("One"), None, Some("a duplicate"))
    )
  }

  it should "keep both of two decisions made at once" in {
    val fixture = counted(FakeSources(suggested))
    val ready = CountDownLatch(2)
    val go = CountDownLatch(1)
    val threads = Vector("1" -> "first", "2" -> "second").map { (id, why) =>
      Thread.ofPlatform().start { () =>
        ready.countDown()
        go.await()
        decide(fixture, id, why, ""): Unit
      }
    }
    ready.await()
    go.countDown()
    threads.foreach(_.join())
    run(fixture.workspace).decisions.map(_.leaveOut).toSet shouldBe Set(
      Some("first"),
      Some("second")
    )
    val decisions = run(fixture.workspace).decisions
    Files.readString(fixture.review, UTF_8) shouldBe table(fixture, decisions)
  }

  "the previews" should "say why when no names could be looked up" in {
    val fixture = counted(FakeSources.failing(IOException("down")))
    fixture.workspace.previews shouldBe Left(Workspace.NoNames)
    element(text(decide(fixture, "1", "", "")), "cards").getTextContent should include(
      "no names to give them"
    )
  }

  it should "load the card assets once, and try again after a failure" in {
    val inner = FakeSources(suggested)
    val calls = AtomicInteger()
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report = inner.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        inner.names(wiki, rows, tell)
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets =
        if calls.incrementAndGet() == 1 then throw IOException("fonts out of reach")
        else inner.cardAssets(cache, tell)
    val workspace = Workspace(tell => Engine(sources, tell), body => body())
    val routes = Handlers(workspace, () => today, folder)
    post(routes, form(freshReview), "count").status shouldBe 200
    calls.get shouldBe 0
    val failed = element(text(get(routes, "cards")), "cards")
    failed.getTextContent should include("cards not drawn")
    failed.getElementsByTagName("img").getLength shouldBe 0
    val fixture = Fixture(workspace, routes, freshReview)
    previews(text(decide(fixture, "1", "", "Uno"))).size shouldBe 4
    previews(text(decide(fixture, "1", "", "Una"))).size shouldBe 4
    fixture.workspace.previews.map(_.svgs.size) shouldBe Right(4)
    calls.get shouldBe 2
  }

  "counting" should "leave an existing review table as it is until the first decision" in {
    val review = freshReview
    val kept = "page_id\ttitle\tleave_out\tcard_name\n2\tTwo\t\tSecond one\n"
    Files.writeString(review, kept, UTF_8)
    val modified = FileTime.fromMillis(1_700_000_000_000L)
    Files.setLastModifiedTime(review, modified)
    val fixture = counted(FakeSources(suggested), review)
    Vector(Vector.empty[String], Vector("progress"), Vector("cards")).foreach { path =>
      get(fixture.routes, path*).status shouldBe 200
    }
    Files.readAllBytes(review) shouldBe kept.getBytes(UTF_8)
    Files.getLastModifiedTime(review) shouldBe modified
    decide(fixture, "1", "", "Uno").status shouldBe 200
    Files.readString(review, UTF_8) should include("Uno")
    Files.readString(review, UTF_8) should include("Second one")
  }

  "the Review step" should "say that the decisions are kept, and where" in {
    val fixture = counted(FakeSources(suggested))
    val kept = element(text(get(fixture.routes)), "review-kept").getTextContent
    kept should include("saved as you make them")
    kept should include(fixture.review.toString)
  }

  "POST cards" should "draw the cards anew with the settings, and keep them for the next count" in {
    val fixture = counted(FakeSources(suggested))
    val before = text(get(fixture.routes, "cards"))
    element(before, "input-card-rows").getAttribute("value") shouldBe "1"
    val changed =
      post(fixture.routes, Vector("card-rows" -> "1", "bar-width" -> "600"), "cards")
    changed.status shouldBe 200
    // The form is left as it stands: a person may be typing in it.
    Markup.parse(text(changed)).byId("input-bar-width") shouldBe None
    element(text(changed), "cards-message").getAttribute("hx-swap-oob") shouldBe "true"
    val shown = text(get(fixture.routes, "cards"))
    element(shown, "input-bar-width").getAttribute("value") shouldBe "600"
    val figma = element(shown, "figma-settings")
    figma.hasAttribute("open") shouldBe true
    figma.getTextContent should include("only the file cards.csv")
    within(figma, "input").map(_.getAttribute("name")) shouldBe Vector("bar-width")
    element(text(changed), "card-drawings").getElementsByTagName("figure").getLength shouldBe 4
    run(fixture.workspace).options.cards.flatMap(_.barWidth) shouldBe Some(600)
    post(fixture.routes, form(fixture.review), "count").status shouldBe 200
    run(fixture.workspace).options.cards.flatMap(_.barWidth) shouldBe Some(600)
  }

  it should "be applied while they are typed, without Enter" in {
    val markup = text(get(counted(FakeSources(suggested)).routes, "cards"))
    val form = within(element(markup, "cards"), "form").headOption.getOrElse(fail("no form"))
    form.getAttribute("hx-trigger") shouldBe "input delay:700ms, change"
    // What is replaced holds no field, and of two requests the later one counts.
    form.getAttribute("hx-target") shouldBe "#card-drawings"
    form.getAttribute("hx-sync") shouldBe "this:replace"
    within(element(markup, "card-drawings"), "input") shouldBe Vector.empty
    val page = text(get(counted(FakeSources(suggested)).routes))
    val limits = within(element(page, "review"), "form").headOption.getOrElse(fail("no form"))
    limits.getAttribute("hx-target") shouldBe "#review-table"
    within(element(page, "review-table"), "input").map(_.getAttribute("name")).distinct shouldBe
      Vector("leave_out", "card_name")
  }

  it should "refuse a setting beside its field, which stays, and the cards as they were" in {
    val fixture = counted(FakeSources(suggested))
    val refused = post(fixture.routes, Vector("card-rows" -> "40", "bar-width" -> ""), "cards")
    refused.status shouldBe 422
    val markup = text(refused)
    markup should include("Card rows is 1 to 13")
    markup should not include "<input"
    run(fixture.workspace).options.cards.map(_.rows) shouldBe Some(1)
  }

  it should "be refused before a count has ended" in {
    val workspace = Workspace(tell => Engine(FakeSources(suggested), tell), body => body())
    val routes = Handlers(workspace, () => today, folder)
    post(routes, Vector("card-rows" -> "1"), "cards").status shouldBe 409
    post(routes, Vector("flag-below" -> "1"), "flags").status shouldBe 409
  }

  "POST flags" should "mark the articles by the new limits, in the page and the table" in {
    val fixture = counted(FakeSources(suggested))
    // Every article has some mobile share under 100 and over 0, so one of the two marks them all.
    val changed =
      post(fixture.routes, Vector("flag-below" -> "99", "flag-above" -> "100"), "flags")
    changed.status shouldBe 200
    Markup.parse(text(changed)).byId("input-flag-below") shouldBe None
    element(text(changed), "review-table").getTextContent should include("One")
    element(text(changed), "flags-message").getAttribute("hx-swap-oob") shouldBe "true"
    element(text(changed), "summary").getAttribute("hx-swap-oob") shouldBe "true"
    element(text(get(fixture.routes)), "input-flag-below").getAttribute("value") shouldBe "99"
    run(fixture.workspace).options.flag shouldBe MobileFlag(99, 100)
    run(fixture.workspace).table.exists(_.flagged) shouldBe true
    Files.readString(fixture.review) shouldBe table(fixture, Vector.empty)
    val refused =
      post(fixture.routes, Vector("flag-below" -> "96", "flag-above" -> "95"), "flags")
    refused.status shouldBe 422
    text(refused) should include("Flag mobile below is less than Flag mobile above")
    text(refused) should not include "<input"
    run(fixture.workspace).options.flag shouldBe MobileFlag(99, 100)
  }
