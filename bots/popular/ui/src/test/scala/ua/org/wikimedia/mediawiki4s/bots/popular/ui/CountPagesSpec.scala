package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}
import java.util.concurrent.CountDownLatch

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.w3c.dom.Element
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.DisplayName
import ua.org.wikimedia.mediawiki4s.bots.ui.{Guard, Response, Routes}
import ua.org.wikimedia.mediawiki4s.id.PageId

class CountPagesSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val folder: Path = Files.createTempDirectory("count-pages")
  private val suggested: Map[PageId, DisplayName] = Map(PageId(1) -> DisplayName("First", None))

  private def handlers(sources: Sources): Handlers =
    Handlers(Workspace(tell => Engine(sources, tell), body => body()), () => today, folder)

  private def get(routes: Routes, path: String*): Response =
    routes(Sent.get(path))

  private def post(routes: Routes, fields: Vector[(String, String)], path: String*): Response =
    routes(Sent.post(fields, path))

  private def text(response: Response): String = String(response.body, UTF_8)

  private def element(markup: String, id: String): Element =
    Markup.parse(markup).byId(id).getOrElse(fail(s"no element $id"))

  /** The fake wiki's period, the review table at a path that names nothing. */
  private def form(changes: (String, String)*): Vector[(String, String)] =
    val base = Vector(
      "language" -> "xx.wiki",
      "period" -> "dates",
      "from" -> "2026-01-01",
      "to" -> "2026-02-01",
      "selection" -> "top",
      "top" -> "1",
      "spare" -> "1",
      "review" -> folder.resolve("review.tsv").toString
    )
    val changed = changes.map((name, _) => name).toSet
    base.filterNot((name, _) => changed.contains(name)) ++ changes

  "the page" should "parse, with the five steps, the form and the progress" in {
    val response = get(handlers(FakeSources(suggested)))
    response.status shouldBe 200
    response.contentType shouldBe "text/html; charset=utf-8"
    val page = text(response)
    page should startWith("<!DOCTYPE html>")
    Vector("run", "progress", "review", "cards", "write", "run-form", "progress-fragment")
      .foreach(id => element(page, id))
    element(page, "run-form").getAttribute("hx-post") shouldBe "count"
    // A failure of the bot goes to the form's message, never over the Progress step.
    element(page, "run-form").getAttribute("hx-status:5xx") shouldBe
      "target:#run-message swap:innerHTML"
    element(page, "run-message").getTextContent shouldBe ""
    page should include("""src="assets/htmx.min.js"""")
    page should include("""href="assets/codex.style.css"""")
    page should include("""href="assets/page.css"""")
  }

  it should "start the form at last year with the defaults" in {
    val page = text(get(handlers(FakeSources(suggested))))
    element(page, "input-year").getAttribute("value") shouldBe "2025"
    element(page, "input-top").getAttribute("value") shouldBe "50"
    element(page, "input-spare").getAttribute("value") shouldBe "50"
  }

  it should "offer the languages by their code, their own name and the English one" in {
    val page = text(get(handlers(FakeSources(suggested))))
    element(page, "input-language").getAttribute("list") shouldBe "languages"
    page should include("""<option value="uk">українська, Ukrainian</option>""")
    page should include("""<option value="en">English</option>""")
    element(page, "input-project").getTextContent should include("Wiktionary")
  }

  it should "explain a field in the popover its help button opens" in {
    val page = text(get(handlers(FakeSources(suggested))))
    for name <- Vector("spare", "review", "connections") do
      element(page, s"help-button-$name").getAttribute("popovertarget") shouldBe s"help-$name"
      element(page, s"help-$name").getTextContent should not be empty
  }

  /** The step whose tab is chosen in `markup`. */
  private def chosen(markup: String): Vector[String] =
    Vector("run", "progress", "review", "cards", "write", "publish").filter(step =>
      Markup.parse(markup).byId(s"step-$step").exists(_.hasAttribute("checked"))
    )

  "the review table's file" should "be asked for only under More settings" in {
    val page = text(get(handlers(FakeSources(suggested))))
    val more = element(page, "more-settings").getElementsByTagName("input")
    Vector.tabulate(more.getLength)(more.item).collect { case input: Element =>
      input.getAttribute("name")
    } should contain("review")
  }

  "the steps" should "be tabs, opened at Run, then at Progress once a count starts" in {
    val routes = handlers(FakeSources(suggested))
    val page = text(get(routes))
    chosen(page) shouldBe Vector("run")
    Markup.parse(page).byId("step-publish") shouldBe None
    val started = text(post(routes, form(), "count"))
    chosen(started) shouldBe Vector("progress")
    element(started, "steps").getAttribute("hx-swap-oob") shouldBe "true"
    // A page opened after the count is for the review.
    chosen(text(get(routes))) shouldBe Vector("review")
  }

  it should "each show its number as a chip beside its name" in {
    val labels = element(text(get(handlers(FakeSources(suggested)))), "steps")
      .getElementsByTagName("label")
    Vector.tabulate(labels.getLength)(labels.item).collect { case label: Element =>
      val chip = label.getElementsByTagName("span").item(0)
      (chip.getTextContent, chip.getNextSibling.getTextContent.trim)
    } shouldBe Vector(
      "1" -> "Run",
      "2" -> "Progress",
      "3" -> "Review",
      "4" -> "Cards",
      "5" -> "Write"
    )
  }

  /** The steps whose tab in `markup` cannot be chosen. */
  private def closed(markup: String): Vector[String] =
    Step.values.toVector
      .map(_.id)
      .filter(step => Markup.parse(markup).byId(s"step-$step").exists(_.hasAttribute("disabled")))

  it should "be closed while they have nothing to show" in {
    val routes = handlers(FakeSources(suggested))
    closed(text(get(routes))) shouldBe Vector("progress", "review", "cards", "write")
    closed(Pages.steps(counting(), Step.Progress, true, true).text) shouldBe
      Vector("review", "cards", "write", "publish")
    closed(Pages.steps(Stage.Failed("stopped"), Step.Progress, false, true).text) shouldBe
      Vector("review", "cards", "write")
    post(routes, form(), "count").status shouldBe 200
    closed(text(get(routes))) shouldBe Vector.empty[String]
  }

  it should "be opened by the progress of an ended count, the chosen one left as it is" in {
    val routes = handlers(FakeSources(suggested))
    post(routes, form(), "count").status shouldBe 200
    val polled = text(get(routes, "progress", "0-1"))
    for step <- Vector("review", "cards", "write") do
      element(polled, s"tab-$step").getAttribute("hx-swap-oob") shouldBe "true"
    closed(polled) shouldBe Vector.empty[String]
    Markup.parse(polled).byId("steps") shouldBe None
    Markup.parse(polled).byId("tab-run") shouldBe None
    Markup.parse(polled).byId("tab-progress") shouldBe None
  }

  it should "stay where they are when the form is refused" in {
    val refused = text(post(handlers(FakeSources(suggested)), form("top" -> "0"), "count"))
    Markup.parse(refused).byId("steps") shouldBe None
  }

  private val start = Instant.parse("2026-12-21T10:00:00Z")

  /** A count begun at [[start]] that was told `steps`, a minute apart. */
  private def counting(steps: Progress*): Stage.Counting =
    Stage.Counting(steps.zipWithIndex.foldLeft(Ongoing(start)) { case (count, (step, minute)) =>
      count.advanced(step, start.plusSeconds(60L * minute))
    })

  private def status(stage: Stage, minutes: Long): Element =
    val now = start.plusSeconds(60 * minutes)
    element(Pages.progress(stage, Vector.empty, now).text, "progress-status")

  /** The progress bar of `status`, which is there. */
  private def bar(status: Element): Element =
    val found = status.getElementsByTagName("div")
    Vector
      .tabulate(found.getLength)(found.item)
      .collectFirst { case e: Element if e.getAttribute("role") == "progressbar" => e }
      .getOrElse(fail("no progress bar"))

  "the progress fragment" should "poll only while a count runs" in {
    val polling = status(counting(), 0)
    polling.getAttribute("hx-get") shouldBe s"progress/${ProgressMark.of(Vector.empty)}"
    polling.getAttribute("hx-trigger") shouldBe "every 1s"
    // A poll the bot fails to answer leaves the fragment, which polls on.
    polling.getAttribute("hx-status:5xx") shouldBe "swap:none"
    polling.getTextContent should include("Starting")
    Vector(Stage.Idle, Stage.Stopped, Stage.Failed("stopped: DecodeError")).foreach { stage =>
      val still = status(stage, 0)
      still.hasAttribute("hx-get") shouldBe false
      still.hasAttribute("hx-trigger") shouldBe false
    }
  }

  it should "show the step, how much of it is done, the time so far and about how much is left" in {
    val step = status(
      counting(Progress(Phase.Targets, 0, Some(100)), Progress(Phase.Targets, 25, Some(100))),
      1
    )
    step.getTextContent should include("Step 4 of 5: following redirects")
    step.getTextContent should include("25%")
    step.getTextContent should include("1 min 0 s so far, about 3 min left in this step")
    bar(step).getAttribute("aria-valuenow") shouldBe "25"
    bar(step).getAttribute("style") shouldBe "--cdx-progress-value: 25"
  }

  it should "show a moving bar and the pages looked up when nobody knows how many there are" in {
    val step = status(counting(Progress(Phase.Articles, 1500, None)), 2)
    step.getTextContent should include("Step 5 of 5: looking up the most read articles")
    step.getTextContent should include("1,500 pages")
    step.getTextContent should include("2 min 0 s so far")
    step.getTextContent should not include "left"
    bar(step).hasAttribute("aria-valuenow") shouldBe false
  }

  it should "show a moving bar until the first of a step is done, never an empty one" in {
    val step = status(counting(Progress(Phase.Views, 0, Some(4))), 0)
    step.getTextContent should not include "0%"
    bar(step).hasAttribute("aria-valuenow") shouldBe false
  }

  it should "say that a count is stopping, and that it was stopped" in {
    val stopping = Stage.Counting(Ongoing(start).copy(stopping = true))
    status(stopping, 0).getTextContent should include("Stopping")
    status(Stage.Stopped, 0).getTextContent should include("Stopped")
    status(Stage.Stopped, 0).getTextContent should include("are kept")
  }

  it should "show the run's lines escaped" in {
    val line = """a <b> & "c" 'd'"""
    val fragment = Pages.progress(Stage.Failed("stopped: <x>"), Vector(line), start).text
    fragment should not include "<b>"
    element(fragment, "progress-lines").getTextContent shouldBe s"$line\n"
    element(fragment, "progress-fragment").getTextContent should include("stopped: <x>")
  }

  it should "be sent only the lines it lacks, after those it shows" in {
    val shown = Vector("one", "two")
    ProgressMark.added(ProgressMark.of(shown), shown :+ "three") shouldBe
      Some(Vector("three"))
    ProgressMark.added(ProgressMark.of(shown), shown) shouldBe Some(Vector.empty)
    // Another count's lines, those of a page left open, or a mark nobody gave: all of them anew.
    ProgressMark.added(ProgressMark.of(shown), Vector("one", "2", "three")) shouldBe None
    ProgressMark.added(ProgressMark.of(shown), Vector("one")) shouldBe None
    ProgressMark.added("x", shown) shouldBe None
    val sent = Pages.newLines(Vector("three")).text
    sent should include("""hx-swap-oob="beforeend:#progress-lines"""")
    sent should include("three\n")
  }

  it should "be what GET progress answers" in {
    val response = get(handlers(FakeSources(suggested)), "progress")
    response.status shouldBe 200
    element(text(response), "progress-fragment").getTextContent should include("No count yet")
  }

  "POST count" should "start the count and answer its progress" in {
    val routes = handlers(FakeSources(suggested))
    val response = post(routes, form(), "count")
    response.status shouldBe 200
    element(text(response), "progress-fragment")
    element(text(response), "progress-status").hasAttribute("hx-trigger") shouldBe false
    element(text(response), "progress-lines").getTextContent should include(
      "page views of January 2026 (1 of 2)"
    )
  }

  it should "send a clean form beside the progress, out of band, once the form is taken" in {
    val routes = handlers(FakeSources(suggested))
    post(routes, form("top" -> "0"), "count").status shouldBe 422
    val response = post(routes, form("top" -> "2"), "count")
    response.status shouldBe 200
    val markup = text(response)
    val sent = element(markup, "run-form")
    sent.getAttribute("hx-swap-oob") shouldBe "true"
    sent.getAttribute("hx-post") shouldBe "count"
    element(markup, "input-top").getAttribute("value") shouldBe "2"
    element(markup, "field-top").getAttribute("class") should not include "status-error"
    markup should not include "cdx-field__validation-message"
    element(markup, "run-message").getTextContent shouldBe ""
    element(markup, "progress-fragment")
  }

  it should "answer the form with a refusal in its field" in {
    val response = post(handlers(FakeSources(suggested)), form("top" -> "0"), "count")
    response.status shouldBe 422
    val markup = text(response)
    val field = element(markup, "field-top")
    field.getTextContent should include("Top is at least 1")
    field.getAttribute("class") should include("cdx-field--status-error")
    element(markup, "input-top").getAttribute("value") shouldBe "0"
    element(markup, "run-form").getAttribute("hx-post") shouldBe "count"
    element(markup, "run-form").hasAttribute("hx-swap-oob") shouldBe false
  }

  it should "put a period's refusal under the year when the period is a year" in {
    val response =
      post(handlers(FakeSources(suggested)), form("period" -> "year", "year" -> "202"), "count")
    element(text(response), "field-year").getTextContent should include(
      "Year is a year of four digits"
    )
  }

  it should "ask for a language at its field" in {
    val response = post(handlers(FakeSources(suggested)), form("language" -> ""), "count")
    response.status shouldBe 422
    element(text(response), "field-language").getTextContent should include(
      "choose the wiki's language"
    )
  }

  it should "open the settings seldom changed when one of them is refused" in {
    def more(change: (String, String)) =
      element(
        text(post(handlers(FakeSources(suggested)), form(change), "count")),
        "more-settings"
      ).hasAttribute("open")
    more("connections" -> "9") shouldBe true
    more("review" -> folder.toString) shouldBe true
    more("top" -> "0") shouldBe false
  }

  it should "refuse a review path that is not a path at its field" in {
    val response =
      post(handlers(FakeSources(suggested)), form("review" -> "review\u0000.tsv"), "count")
    response.status shouldBe 422
    // XML has no NUL, which the form echoes: read without it.
    element(text(response).replace("\u0000", ""), "field-review").getTextContent should include(
      "is not a path"
    )
  }

  it should "refuse a table it cannot read at the review's field" in {
    val table = Files.createTempFile(folder, "notes", ".tsv")
    Files.writeString(table, "these are notes\n", UTF_8)
    val response = post(handlers(FakeSources(suggested)), form("review" -> table.toString), "count")
    response.status shouldBe 422
    element(text(response), "field-review").getTextContent should include(table.toString)
  }

  it should "refuse a second count while one runs, with a message on the form" in {
    val entered = CountDownLatch(1)
    val open = CountDownLatch(1)
    val sources = new Sources:
      private val inner = FakeSources(suggested)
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
    post(routes, form(), "count").status shouldBe 200
    entered.await()
    val polled = element(text(get(routes, "progress")), "progress-status")
    polled.getAttribute("hx-trigger") shouldBe "every 1s"
    // Nothing new: the lines are not sent, so a text selected in them stays selected.
    val shown = polled.getAttribute("hx-get").split('/').toVector
    val again = text(get(routes, shown*))
    element(again, "progress-status")
    again should not include "progress-lines"
    val refused = post(routes, form(), "count")
    refused.status shouldBe 409
    element(text(refused), "run-message").getTextContent should include("a count is running")
    // No page offers another count meanwhile, but each a way to stop this one.
    val started = text(get(routes))
    element(started, "count-button").hasAttribute("disabled") shouldBe true
    element(started, "stop-count").getAttribute("hx-post") shouldBe "count/stop"
    open.countDown()
    threads.result().foreach(_.join())
  }

  "POST count/stop" should "stop the count, after which the page offers another" in {
    val entered = CountDownLatch(1)
    val never = CountDownLatch(1)
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report =
        entered.countDown()
        never.await()
        fail("not stopped")
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        Map.empty
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets =
        CardAssets(Map.empty, Map.empty)
    val threads = Vector.newBuilder[Thread]
    val workspace = Workspace(
      tell => Engine(sources, tell),
      body => (threads += Thread.ofPlatform().start(() => body())): Unit
    )
    val routes = Handlers(workspace, () => today, folder)
    val started = text(post(routes, form(), "count"))
    element(started, "count-button").hasAttribute("disabled") shouldBe true
    entered.await()
    post(routes, Vector.empty, "count", "stop").status shouldBe 204
    threads.result().foreach(_.join())
    val polled = text(get(routes, "progress", "0-1"))
    element(polled, "progress-status").getTextContent should include("Stopped")
    element(polled, "count-button").hasAttribute("disabled") shouldBe false
    element(polled, "count-place").getAttribute("hx-swap-oob") shouldBe "true"
    element(text(get(routes)), "count-button").hasAttribute("disabled") shouldBe false
  }

  "the routes" should "serve the pinned files and the page's CSS" in {
    val routes = handlers(FakeSources(suggested))
    val htmx = get(routes, "assets", "htmx.min.js")
    htmx.status shouldBe 200
    htmx.contentType shouldBe "text/javascript; charset=utf-8"
    htmx.body shouldBe Assets.bytes(Assets.Htmx)
    val codex = get(routes, "assets", "codex.style.css")
    codex.contentType shouldBe "text/css; charset=utf-8"
    codex.body shouldBe Assets.bytes(Assets.Codex)
    get(routes, "assets", "page.css").body shouldBe Assets.PageCss
  }

  it should "use no CSS that freezes the desktop app" in {
    // WebKitGTK 2.50 never ends its layout when a section with such a popover is hidden
    String(Assets.PageCss, UTF_8) should not include "position-try-"
  }

  it should "answer 405 for the other method of a route and 404 for no route" in {
    val routes = handlers(FakeSources(suggested))
    // Each 405 names the one method its route takes.
    val posted = Vector(Vector("count"), Vector("review", "1"), Vector("flags"), Vector("write"))
    val fetched =
      Vector(Vector.empty, Vector("progress"), Vector("progress", "x"), Vector("assets", "x"))
    for path <- posted do
      val refused = get(routes, path*)
      refused.status shouldBe 405
      refused.headers shouldBe Vector("Allow" -> "POST")
    for path <- fetched do
      val refused = post(routes, Vector.empty, path*)
      refused.status shouldBe 405
      refused.headers shouldBe Vector("Allow" -> "GET")
    // Through the guard: PUT reaches the routes and DELETE does not, with the same Allow and 404.
    val token = "0123456789abcdef0123456789abcdef"
    val guard = Guard(token, 4321, routes)
    def through(method: String, path: Vector[String]): Response =
      val own = Some("127.0.0.1:4321")
      guard(method, s"/$token/${path.mkString("/")}", own, None, Right(Vector.empty))
    for method <- Vector("PUT", "DELETE") do
      for (path, allowed) <- posted.map(_ -> "POST") ++ fetched.map(_ -> "GET") do
        val refused = through(method, path)
        refused.status shouldBe 405
        refused.headers shouldBe Vector("Allow" -> allowed)
      through(method, Vector("nothing")).status shouldBe 404
    get(routes, "assets", "other.js").status shouldBe 404
    get(routes, "nothing").status shouldBe 404
  }

  "a posted form" should "give the same field for raw UTF-8 bytes and percent-encoded ones" in {
    val routes = handlers(FakeSources(suggested))
    Vector("language=вікі", "language=%D0%B2%D1%96%D0%BA%D1%96").foreach { body =>
      val response = routes(Sent.post(body, Vector("count")))
      response.status shouldBe 422
      element(text(response), "input-language").getAttribute("value") shouldBe "вікі"
    }
  }

  it should "be refused with 400 for a malformed escape, whatever the path" in {
    val routes = handlers(FakeSources(suggested))
    Vector(Vector("count"), Vector("progress"), Vector("nothing")).foreach { path =>
      val response = routes(Sent.post("a=%E", path))
      response.status shouldBe 400
      text(response) shouldBe "the form has a malformed % escape"
    }
  }

  it should "be refused with 400 for bytes that are not UTF-8" in {
    val latin = Sent.post("", Vector("count")).copy(body = "a=é".getBytes(ISO_8859_1).toVector)
    val response = handlers(FakeSources(suggested))(latin)
    response.status shouldBe 400
    text(response) shouldBe "the form is not UTF-8 text"
  }
