package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.{CountDownLatch, FutureTask, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.BudgetExplained
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.PageText
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Outcome
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.BudgetFixture
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.Workspace
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Response}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** The requests of a project's budget. */
class BudgetFilesSpec extends AnyFlatSpec with Matchers with InputFiles:
  import BudgetFixture.*

  private val Lines = "budget/lines.tsv"
  private val Funds = "budget/funds.tsv"
  private val Sources = "budget/sources.tsv"
  private val Said = "budget/explained.tsv"
  private val Null = ujson.Null

  private def fixture(): BudgetFixture = fixture(None)

  private def fixture(contact: Option[String]): BudgetFixture =
    BudgetFixture(Files.createDirectory(folder().resolve("example-project")), contact)

  private def answer(response: Response, status: Int): ujson.Value =
    val text = String(response.body, UTF_8)
    withClue(text)(response.status shouldBe status)
    ujson.read(text)

  private def ok(response: Response): ujson.Value = answer(response, 200)

  /** Why nothing was done, which names no path, line or sum. */
  private def refused(of: BudgetFixture, response: Response, status: Int): String =
    val why = answer(response, status)("why").str
    why should not include of.path("").toString
    why should not include "Example prizes"
    why should not include "400"
    why

  private def strings(of: ujson.Value): Vector[String] = of.arr.map(_.str).toVector

  /** Every file of the budget, to tell what was written. */
  private def files(of: BudgetFixture): Map[String, String] =
    if !of.has("budget") then Map.empty
    else
      Using.resource(Files.list(of.path("budget")))(
        _.iterator.asScala
          .map(file => file.getFileName.toString -> Files.readString(file, UTF_8))
          .toMap
      )

  private def asking(file: String, fund: ujson.Value, fills: String): ujson.Obj =
    ujson.Obj("file" -> file, "year" -> 2026, "fund" -> fund, "fills" -> fills)

  private def fundOf(name: String, currency: String): ujson.Obj = ujson.Obj(
    "name" -> name,
    "currency" -> currency,
    "first" -> "2026-01-01",
    "last" -> "2027-12-31",
    "byYear" -> true
  )

  private val Main = fundOf("Main", "USD")

  /** A project that has the plan of its one fund, `main`. */
  private def planned(): BudgetFixture =
    val of = fixture()
    of.book("plan.xlsx", Plan)
    keep(of, ok(of.post("read", asking("plan.xlsx", Null, "granted"))), Main): Unit
    of

  private def keep(of: BudgetFixture, preview: ujson.Value, fund: ujson.Value): ujson.Value =
    ok(of.post("keep", ujson.Obj("read" -> preview("read"), "fund" -> fund)))

  /** That and the report, some sums of which differ. */
  private def reported(): BudgetFixture =
    val of = planned()
    of.book("report.xlsx", Report)
    keep(of, ok(of.post("read", asking("report.xlsx", "main", "reported"))), Null): Unit
    of

  private def shown(view: ujson.Value): ujson.Value = view("shown")(0)

  private def all(lines: ujson.Value): Vector[ujson.Value] =
    lines.arr.toVector.flatMap(line => line +: all(line("under")))

  private def line(view: ujson.Value, key: String): ujson.Value =
    all(shown(view)("lines")).find(_("key").str == key).getOrElse(fail(s"no line $key"))

  private def lineAsked(of: BudgetFixture, change: (String, ujson.Value)*): ujson.Obj =
    val asked = ujson.Obj(
      "version" -> ok(of.get(2026))("version"),
      "year" -> 2026,
      "activity" -> Null,
      "note" -> Null
    )
    change.foreach((key, value) => asked(key) = value)
    asked

  "GET api/budget" should "tell a project without a budget, and write nothing" in {
    val of = fixture()
    of.book("plan.xlsx", Plan)
    val view = ok(of.get(2026))
    (view("year").num, view("version").str, view("canSave").bool) shouldBe (2026, "", true)
    for key <- Vector("funds", "shown", "sources", "problems") do
      withClue(key)(view(key) shouldBe ujson.Arr())
    strings(view("files")) shouldBe Vector("plan.xlsx")
    view("ours")("programmes").arr.map(_("id").str) shouldBe Vector("photos", "talks")
    view("activities") shouldBe ujson.Arr(ujson.Obj("id" -> "week", "name" -> "Example week"))
    of.has("budget") shouldBe false
    of.request(Method.Get, "api/budget/26", Null).status shouldBe 404
    of.request(Method.Post, "api/budget/2026", Null).status shouldBe 405
  }

  it should "give each line with its sums, their sources and what it pays for" in {
    val of = planned()
    val view = ok(of.get(2026))
    view("funds")(0)("id").str shouldBe "main"
    val fund = shown(view)
    (fund("fund").str, fund("year").num) shouldBe ("main", 2026)
    fund("lines").arr.map(_("key").str) shouldBe Vector("example-contests", "example-lessons")
    val prizes = line(view, "example-prizes")
    prizes("granted") shouldBe ujson.Obj(
      "amount" -> "400.5",
      "sources" -> ujson.Arr("granted-2026-02-03"),
      "published" -> false,
      "atLeast" -> false
    )
    for key <- Vector("requested", "moved", "spent", "left", "reported", "pays", "activity") do
      withClue(key)(prizes(key) shouldBe Null)
    prizes("over").bool shouldBe false
    line(view, "example-postage")("note").str shouldBe "By weight"
    fund("total")("granted")("amount").str shouldBe "1000"
    view("sources") shouldBe ujson.Arr(
      ujson.Obj(
        "id" -> "granted-2026-02-03",
        "kind" -> "file",
        "where" -> "plan.xlsx",
        "sheet" -> "Budget 2026",
        "readOn" -> "2026-02-03",
        "fills" -> "granted",
        "published" -> false
      )
    )
    val other = ok(of.get(2025))
    (other("funds").arr.size, other("shown")) shouldBe (1, ujson.Arr())
  }

  it should "tell a broken table with its row, of which a check says nothing" in {
    val of = planned()
    of.write(Lines, of.text(Lines).replace("400.5", "Example prizes!"))
    val view = ok(of.get(2026))
    view("canSave").bool shouldBe false
    view("shown") shouldBe ujson.Arr()
    view("problems").arr.map(one =>
      (one("role").str, one("file").str, one("folder").str, one("line").num, one("column").str)
    ) shouldBe Vector(("budget", "lines.tsv", "budget", 3, "granted"))
    view("problems")(0)("message").str should not include "Example prizes!"
    ok(of.request(Method.Post, "api/check", ujson.Obj("year" -> 2026)))("problems") shouldBe
      ujson.Arr()
    of.write("budget/funds.tsv", "")
    val asked = lineAsked(of, "programmes" -> ujson.Arr("photos"))
    refused(of, of.put("lines/main/example-prizes", asked), 422) should include(".tsv")
  }

  it should "not open a budget behind a link" in {
    val of = planned()
    val elsewhere = folder()
    Files.move(of.path("budget"), elsewhere.resolve("budget"))
    Files.createSymbolicLink(of.path("budget"), elsewhere.resolve("budget"))
    val view = ok(of.get(2026))
    (view("canSave").bool, view("shown")) shouldBe (false, ujson.Arr())
    view("problems").arr should have size 4
  }

  it should "compare what was reported with the page of the published report, as it was kept" in {
    val of = reported()
    def published(money: Option[PublishedMoney]) = of.write(
      "published-2026.json",
      ReadingFile.write(ReadingFile(2026, Now, "", None, Vector.empty, Some(Vector.empty), money))
    )
    def checks = shown(ok(of.get(2026)))("findings").arr.map(_("check").str).toVector
    published(None)
    ok(of.get(2026))("page") shouldBe Null
    checks should not contain "published-differs"
    val rooms = NotRead("Budget overview: Example rooms", Reason.NotAmount)
    val money =
      PublishedMoney(2026, Some("USD"), Vector.empty, Some(BigDecimal("812.30")), Vector(rooms))
    published(Some(money))
    checks should contain("published-differs")
    val page = ok(of.get(2026))("page")
    (page("currency").str, page("total").str) shouldBe ("USD", "812.30")
    page("notRead")(0)("place").str shouldBe rooms.place
    published(Some(money.copy(currency = None)))
    checks should not contain "published-differs"
    shown(ok(of.get(2026)))("notCompared").str shouldBe "no-fund"
  }

  "POST api/budget/read" should "propose the fund of a first workbook, and write nothing" in {
    val of = fixture()
    of.book("plan.xlsx", Plan)
    val preview = ok(of.post("read", asking("plan.xlsx", Null, "granted")))
    preview("read").str should not be empty
    (preview("problem"), preview("sheet").str) shouldBe (Null, "Budget 2026")
    preview("newFund").bool shouldBe true
    preview("fund") shouldBe ujson.Obj(
      "id" -> Null,
      "name" -> "Example grant",
      "currency" -> "USD",
      "first" -> "2026-01-01",
      "last" -> "2026-12-31",
      "byYear" -> true
    )
    preview("added").arr.map(_("name").str) shouldBe Vector(
      "Example contests",
      "Example prizes",
      "Example postage",
      "Example lessons",
      "Total"
    )
    preview("added")(1)("granted").str shouldBe "400.5"
    for key <- Vector("changed", "gone", "reworded", "grantedDiffers", "otherFunds", "notRead") do
      withClue(key)(preview(key) shouldBe ujson.Arr())
    preview("revenues").num shouldBe 1
    of.has("budget") shouldBe false
  }

  it should "tell what a second workbook changes, and which budgeted sums it leaves out" in {
    val of = planned()
    val before = files(of)
    of.book("report.xlsx", Report)
    val preview = ok(of.post("read", asking("report.xlsx", "main", "reported")))
    (preview("newFund").bool, preview("fund")("id").str) shouldBe (false, "main")
    preview("added") shouldBe ujson.Arr()
    preview("changed").arr.map(one =>
      (one("before")("name").str, one("before")("reported"), one("now")("reported").str)
    ) shouldBe Vector(
      ("Example contests", Null, "500"),
      ("Example prizes", Null, "350.25"),
      ("Example postage", Null, "149.75"),
      ("Example lessons", Null, "300"),
      ("Total", Null, "800")
    )
    preview("totals") shouldBe ujson.Arr(ujson.Obj("of" -> "reported", "sum" -> "800"))
    preview("leavesGranted").bool shouldBe true
    preview("grantedDiffers").arr.map(one =>
      (one("line")("name").str, one("line")("granted").str, one("budgeted").str)
    ) shouldBe Vector(("Example prizes", "400.5", "390.5"), ("Example postage", "199.5", "209.5"))
    files(of) shouldBe before
  }

  it should "tell lines that are gone and those of another name" in {
    val of = planned()
    val other = sheet(
      "Budget 2026",
      row("Example grant"),
      row("No.", "Item", "Total (USD)"),
      row("1", "Example contests", "600"),
      row("1.1", "Example prizes", "400.5"),
      row("1.2", "Parcels of prizes", "199.5"),
      row("", "Total", "600")
    )
    of.book("plan-2.xlsx", other)
    val preview = ok(of.post("read", asking("plan-2.xlsx", "main", "granted")))
    preview("gone").arr.map(_("name").str) shouldBe Vector("Example lessons")
    preview("reworded").arr.map(one => (one("line")("name").str, one("name").str)) shouldBe
      Vector(("Example postage", "Parcels of prizes"))
  }

  it should "tell what a person said of a line that goes" in {
    val of = planned()
    val asked = lineAsked(of, "programmes" -> ujson.Arr("photos"), "activity" -> "week")
    ok(of.put("lines/main/example-lessons", asked)): Unit
    of.book(
      "plan-2.xlsx",
      sheet(
        "Budget 2026",
        row("Example grant"),
        row("No.", "Item", "Total (USD)"),
        row("1", "Example contests", "600"),
        row("1.1", "Example prizes", "400.5"),
        row("1.2", "Example postage", "199.5"),
        row("3", "Courses for teachers", "350"),
        row("", "Total", "950")
      )
    )
    val preview = ok(of.post("read", asking("plan-2.xlsx", "main", "granted")))
    val gone = preview("gone")(0)
    (gone("name").str, gone("activity").str) shouldBe ("Example lessons", "week")
    gone("pays") shouldBe
      ujson.Obj("programmes" -> ujson.Arr("photos"), "direction" -> Null, "inherited" -> false)
    (preview("added")(0)("pays"), preview("added")(0)("activity")) shouldBe (Null, Null)
  }

  it should "say why a workbook cannot be kept, without an id" in {
    val of = planned()
    def why(sheets: Sheet*)(change: (String, ujson.Value)*): (String, Vector[String]) =
      of.book("other.xlsx", sheets*)
      val asked = asking("other.xlsx", "main", "granted")
      change.foreach((key, value) => asked(key) = value)
      val preview = ok(of.post("read", asked))
      preview("read") shouldBe Null
      val problem = preview("problem")
      problem("text").str should not be empty
      (problem("reason").str, strings(problem("values")))
    val euros = sheet(
      "Budget 2026",
      row("Example"),
      row("Item", "Total (EUR)"),
      row("Example prizes", "5"),
      row("Total", "5")
    )
    why(euros)() shouldBe ("other-currency", Vector("EUR", "USD"))
    why(Plan)("year" -> 2030) shouldBe ("other-year", Vector("2026-01-01", "2027-12-31"))
    val second = Plan.copy(name = "Budget 2026 (2)", cells = Report.cells)
    why(Plan, second)() shouldBe ("several-sheets", Vector("Budget 2026", "Budget 2026 (2)"))
    why(Plan)("sheet" -> "Nowhere") shouldBe ("no-such-sheet", Vector("Budget 2026"))
    why(sheet("Notes", row("nothing")))() match
      case (reason, known) =>
        reason shouldBe "unknown-form"
        known should not be empty
    Files.writeString(of.path("other.xlsx"), "no workbook")
    val broken = ok(of.post("read", asking("other.xlsx", "main", "granted")))
    (broken("read"), broken("problem")("reason").str) shouldBe (Null, "not-workbook")
    // The person asks again with the sheet.
    of.book("other.xlsx", Plan, second)
    val asked = asking("other.xlsx", "main", "granted")
    asked("sheet") = "Budget 2026"
    ok(of.post("read", asked))("read") should not be Null
  }

  it should "take one of several funds, and name the others" in {
    val of = planned()
    val several = sheet(
      "Report 2026",
      row("Example grant"),
      row("Item", "Budgeted (USD)", "Spent (USD)"),
      row("Example prizes", "60", "40"),
      row("Total", "60", "40"),
      row(),
      row("Example conference"),
      row("Item", "Budgeted (EUR)", "Spent (EUR)"),
      row("Example hall", "70", "50"),
      row("Total", "70", "50")
    )
    of.book("report.xlsx", several)
    val first = ok(of.post("read", asking("report.xlsx", "main", "reported")))
    (first("fundInSheet").str, strings(first("otherFunds"))) shouldBe
      ("Example grant", Vector("Example conference"))
    val asked = asking("report.xlsx", Null, "reported")
    asked("fundInSheet") = "Example conference"
    val second = ok(of.post("read", asked))
    (second("fund")("name").str, second("fund")("currency").str) shouldBe
      ("Example conference", "EUR")
    strings(second("otherFunds")) shouldBe Vector("Example grant")
    asked("fundInSheet") = "Nowhere"
    ok(of.post("read", asked))("problem")("reason").str shouldBe "no-such-fund"
  }

  it should "tell the totals of the workbook, of what it fills" in {
    val of = fixture()
    of.book("plan.xlsx", Plan)
    of.book("report.xlsx", Report)
    def totals(file: String, fills: String): Vector[(String, String)] =
      ok(of.post("read", asking(file, Null, fills)))("totals").arr.toVector
        .map(one => (one("of").str, one("sum").str))
    totals("plan.xlsx", "requested") shouldBe Vector(("requested", "1000"))
    totals("plan.xlsx", "reported") shouldBe Vector(("reported", "1000"))
    totals("report.xlsx", "reported") shouldBe Vector(("granted", "1000"), ("reported", "800"))
  }

  it should "propose the name of a new fund without the year and the currency of a sheet" in {
    val of = fixture()
    def proposed(title: String): (String, String) =
      val rows = Vector(
        row(title),
        row("Item", "Budgeted (USD)", "Spent (USD)"),
        row("Example prizes", "60", "40"),
        row("Total", "60", "40")
      )
      of.book("report.xlsx", sheet("Report 2026", rows*))
      val preview = ok(of.post("read", asking("report.xlsx", Null, "reported")))
      (preview("fund")("name").str, preview("fundInSheet").str)
    for title <- Vector(
        "2026 Example grant (in USD)",
        "2026 Example grant (USD)",
        "2026-2028: Example grant, USD",
        "Example grant"
      )
    do withClue(title)(proposed(title) shouldBe ("Example grant", title))
    for title <- Vector("2026 (USD)", "20260 Example grants") do
      withClue(title)(proposed(title) shouldBe (title, title))
  }

  it should "find the fund of a name that was proposed by the sheet's own" in {
    val of = planned()
    val several = sheet(
      "Report 2026",
      row("2026 Example conference (in USD)"),
      row("Item", "Budgeted (USD)", "Spent (USD)"),
      row("Example hall", "70", "50"),
      row("Total", "70", "50"),
      row(),
      row("2026 Main (in USD)"),
      row("Item", "Budgeted (USD)", "Spent (USD)"),
      row("Example prizes", "60", "40"),
      row("Total", "60", "40")
    )
    of.book("report.xlsx", several)
    val preview = ok(of.post("read", asking("report.xlsx", "main", "reported")))
    preview("fundInSheet").str shouldBe "2026 Main (in USD)"
  }

  it should "take a fund by its bare name only when one alone has it, or has it of the year" in {
    val of = planned()
    def preview(titles: String*): ujson.Value =
      val rows = titles.toVector.flatMap(title =>
        Vector(
          row(title),
          row("Item", "Budgeted (USD)", "Spent (USD)"),
          row("Example prizes", "60", "40"),
          row("Total", "60", "40"),
          row()
        )
      )
      of.book("report.xlsx", sheet("Report 2026", rows*))
      ok(of.post("read", asking("report.xlsx", "main", "reported")))
    preview("2025 Main (in USD)", "2026 Main (in USD)")("fundInSheet").str shouldBe
      "2026 Main (in USD)"
    preview("2025 Main (in USD)", "Main")("fundInSheet").str shouldBe "Main"
    for titles <- Vector(
        Vector("2024 Main (in USD)", "2025 Main (in USD)"),
        Vector("2026 Main (in USD)", "2026 Main, USD")
      )
    do
      withClue(titles) {
        val several = preview(titles*)
        several("read") shouldBe Null
        several("problem")("reason").str shouldBe "no-such-fund"
        strings(several("problem")("values")) shouldBe titles
      }
  }

  it should "keep what waits until another reading takes its place" in {
    val of = planned()
    of.book("report.xlsx", Report)
    val waits = ok(of.post("read", asking("report.xlsx", "main", "reported")))
    val kept = Vector(Funds, Lines).map(file => file -> of.text(file))
    of.source.set(giving {
      kept.foreach((file, text) =>
        of.write(file, text.linesIterator.take(1).mkString("", "\n", "\n"))
      )
      Vector(Plan)
    })
    refused(of, of.post("read", askingAddress("main")), 409): Unit
    kept.foreach((file, text) => of.write(file, text))
    val elsewhere = asking("report.xlsx", "main", "reported")
    elsewhere("sheet") = "Nowhere"
    ok(of.post("read", elsewhere))("read") shouldBe Null
    keep(of, waits, Null): Unit
  }

  it should "find no workbook outside the folder or behind a link" in {
    val of = fixture()
    of.book("plan.xlsx", Plan)
    val outside = of.path("").resolveSibling("outside.xlsx")
    Files.move(of.path("plan.xlsx"), outside)
    Files.createSymbolicLink(of.path("link.xlsx"), outside)
    of.book("own.xlsx", Plan)
    Files.createSymbolicLink(of.path("own-link.xlsx"), of.path("own.xlsx"))
    for name <- Vector("../outside.xlsx", outside.toString, "link.xlsx", "own-link.xlsx", "x.xlsx")
    do withClue(name)(refused(of, of.post("read", asking(name, Null, "granted")), 404))
    strings(ok(of.get(2026))("files")) shouldBe Vector("own.xlsx")
  }

  it should "read a public sheet by its address, whose sums are then published" in {
    val of = fixture(Some("no contact"))
    of.source.set(
      new PublishedSource:
        def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
          fail("no page is asked for")
        def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
          address.url shouldBe Address
          Right(Vector(Plan))
    )
    val asked =
      ujson.Obj("address" -> Address, "year" -> 2026, "fund" -> Null, "fills" -> "granted")
    val view = keep(of, ok(of.post("read", asked)), Main)
    line(view, "example-prizes")("granted")("published").bool shouldBe true
    (view("sources")(0)("kind").str, view("sources")(0)("where").str) shouldBe
      ("address", Address)
    of.source.set(
      new PublishedSource:
        def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
          fail("no page is asked for")
        def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
          Left(FetchProblem.NotPublic)
    )
    ok(of.post("read", asked))("problem")("reason").str shouldBe "not-public"
    asked("address") = "https://example.org/plan.xlsx"
    refused(of, of.post("read", asked), 422): Unit
  }

  /** Gives this spreadsheet, and no page. */
  private def giving(sheets: => Vector[Sheet]): PublishedSource = new PublishedSource:
    def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
      fail("no page is asked for")
    def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] = Right(sheets)

  private def askingAddress(fund: ujson.Value): ujson.Obj =
    ujson.Obj("address" -> Address, "year" -> 2026, "fund" -> fund, "fills" -> "granted")

  it should "have its address as the source of what was read of the same workbook before" in {
    val of = planned()
    of.source.set(giving(Vector(Plan)))
    val preview = ok(of.post("read", askingAddress("main")))
    for key <- Vector("added", "changed", "gone", "reworded") do
      withClue(key)(preview(key) shouldBe ujson.Arr())
    preview("sourcesOnly").num shouldBe 5
    val view = keep(of, preview, Null)
    val prizes = line(view, "example-prizes")
    (prizes("namePublished").bool, prizes("granted")("published").bool) shouldBe (true, true)
    shown(view)("total")("granted")("published").bool shouldBe true
    val before = files(of)
    for asked <- Vector(askingAddress("main"), asking("plan.xlsx", "main", "granted")) do
      val again = ok(of.post("read", asked))
      again("sourcesOnly").num shouldBe 0
      keep(of, again, Null): Unit
      files(of) shouldBe before
  }

  it should "refuse a file whose name could not be kept" in {
    val of = fixture()
    for name <- Vector(" plan.xlsx", "a\tplan.xlsx") do
      of.book(name, Plan)
      withClue(name)(
        refused(of, of.post("read", asking(name, Null, "granted")), 422) should include("rename")
      )
    of.book("План (2) \"of\" 'us'.xlsx", Plan)
    ok(of.post("read", asking("План (2) \"of\" 'us'.xlsx", Null, "granted")))("read") should
      not be Null
  }

  it should "take a year of four digits alone, as the address does" in {
    val of = planned()
    for year <- Vector(2000000000, 10000, 999, 0, -5) do
      withClue(year) {
        val asked = asking("plan.xlsx", "main", "granted")
        asked("year") = year
        of.post("read", asked).status shouldBe 400
        of.post("offered", ujson.Obj("year" -> year)).status shouldBe 400
        val line = lineAsked(of, "programmes" -> ujson.Arr(), "year" -> year)
        of.put("lines/main/example-prizes", line).status shouldBe 400
        val funds = fundsAsked(of)
        funds("year") = year
        of.put("funds", funds).status shouldBe 400
      }
  }

  it should "refuse a request of another form, and a fund that is not there" in {
    val of = planned()
    of.post("read", ujson.Obj("year" -> 2026)).status shouldBe 400
    val both = asking("plan.xlsx", "main", "granted")
    both("address") = Address
    of.post("read", both).status shouldBe 400
    of.post("read", asking("plan.xlsx", "main", "spent")).status shouldBe 400
    refused(of, of.post("read", asking("plan.xlsx", "gone", "granted")), 409): Unit
  }

  it should "end when the server does, and write nothing after that" in {
    val of = fixture()
    val began = CountDownLatch(1)
    of.source.set(
      new PublishedSource:
        def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
          fail("no page is asked for")
        def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
          began.countDown()
          CountDownLatch(1).await()
          Right(Vector(Plan))
    )
    val asked =
      ujson.Obj("address" -> Address, "year" -> 2026, "fund" -> Null, "fills" -> "granted")
    val reading = FutureTask(() => of.post("read", asked))
    Thread.ofVirtual.start(reading)
    began.await(30, TimeUnit.SECONDS) shouldBe true
    refused(of, of.post("read", asked), 409) should include("already")
    of.budget.end()
    refused(of, reading.get(30, TimeUnit.SECONDS), 409) should include("ends")
    refused(of, of.post("keep", ujson.Obj("read" -> "x", "fund" -> Null)), 409): Unit
    of.has("budget") shouldBe false
  }

  "POST api/budget/offered" should "give the spreadsheets of the grant's and the report's pages" in {
    val of = fixture()
    val asked = ujson.Obj("year" -> 2026)
    refused(of, of.post("offered", asked), 422) should include("links")
    of.write(
      "project.json",
      s"""{"zone": "UTC", "language": "en", "links": {"grant": "$Grant",
         |"reports": {"2026": "https://example.org/report"}}}""".stripMargin
    )
    of.source.set(
      new PublishedSource:
        def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
          val text = s"[$Address the budget]"
          Right(
            PublishedPage(
              address.title,
              PageText(PageId(101), RevisionId(7001), Instant.parse("2026-01-02T03:04:05Z"), text)
            )
          )
        def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
          Right(Vector(Plan, Report))
        override def workbook(address: SheetAddress): Either[FetchProblem, PublishedWorkbook] =
          sheet(address).map(PublishedWorkbook(Some("Example budget"), _))
    )
    val offered = ok(of.post("offered", asked))
    offered("sheets") shouldBe ujson.Arr(
      ujson.Obj(
        "address" -> "https://docs.google.com/spreadsheets/d/Example_Sheet-1/edit",
        "title" -> "Example budget",
        "names" -> ujson.Arr("the budget"),
        "from" -> ujson.Arr("grant"),
        "tabs" -> ujson.Arr("Budget 2026", "Report 2026"),
        "problem" -> Null
      )
    )
    offered("notRead").arr.map(one => (one("place").str, one("reason").str)) shouldBe
      Vector(("report", "other-host"))
    val silent = fixture(Some("no contact"))
    silent.write("project.json", of.text("project.json"))
    refused(silent, silent.post("offered", asked), 422) should startWith(
      "MEDIAWIKI4S_USER_AGENT is set without an operator contact"
    )
  }

  "POST api/budget/keep" should "write the fund, the lines and their source, once" in {
    val of = fixture()
    of.book("plan.xlsx", Plan)
    val preview = ok(of.post("read", asking("plan.xlsx", Null, "granted")))
    val view = keep(of, preview, Main)
    view("funds") shouldBe ujson.Arr(
      ujson.Obj(
        "id" -> "main",
        "name" -> "Main",
        "currency" -> "USD",
        "first" -> "2026-01-01",
        "last" -> "2027-12-31",
        "byYear" -> true
      )
    )
    files(of).keySet shouldBe Set("lines.tsv", "funds.tsv", "sources.tsv")
    view shouldBe ok(of.get(2026))
    refused(
      of,
      of.post("keep", ujson.Obj("read" -> preview("read"), "fund" -> Main)),
      409
    ): Unit
    val before = files(of)
    val again = ok(of.post("read", asking("plan.xlsx", "main", "granted")))
    (again("added"), again("changed"), again("gone")) shouldBe
      (ujson.Arr(), ujson.Arr(), ujson.Arr())
    keep(of, again, Null): Unit
    files(of) shouldBe before
  }

  it should "write nothing once a file was changed since the reading" in {
    for name <- Vector(Lines, Funds, Sources) do
      val of = planned()
      of.book("report.xlsx", Report)
      val preview = ok(of.post("read", asking("report.xlsx", "main", "reported")))
      of.write(name, of.text(name) + "\n")
      val before = files(of)
      withClue(name) {
        refused(
          of,
          of.post("keep", ujson.Obj("read" -> preview("read"), "fund" -> Null)),
          412
        ): Unit
      }
      files(of) shouldBe before
  }

  it should "write all of the files or none" in {
    for name <- Vector(Lines, Funds, Sources) do
      val of = fixture()
      of.book("plan.xlsx", Plan)
      val preview = ok(of.post("read", asking("plan.xlsx", Null, "granted")))
      val asked = ujson.Obj("read" -> preview("read"), "fund" -> Main)
      of.failing((file, times) => file == name && times == 0)
      withClue(name)(refused(of, of.post("keep", asked), 422) should include("cannot be written"))
      files(of) shouldBe empty
      // It still waits.
      ok(of.post("keep", asked)): Unit
      files(of) should have size 3
  }

  it should "tell which files could not be put back" in {
    val of = fixture()
    of.book("plan.xlsx", Plan)
    val preview = ok(of.post("read", asking("plan.xlsx", Null, "granted")))
    of.failing((file, times) => file == Lines || file == Sources && times == 1)
    val why = refused(
      of,
      of.post("keep", ujson.Obj("read" -> preview("read"), "fund" -> Main)),
      422
    )
    why should include("sources.tsv")
  }

  it should "refuse a fund that does not fit the workbook, or that is not asked for" in {
    val of = fixture()
    of.book("plan.xlsx", Plan)
    val preview = ok(of.post("read", asking("plan.xlsx", Null, "granted")))
    def keeping(fund: ujson.Value) =
      of.post("keep", ujson.Obj("read" -> preview("read"), "fund" -> fund))
    def having(key: String, value: ujson.Value) =
      val fund = fundOf("Main", "USD")
      fund(key) = value
      fund
    for fund <- Vector(
        Null,
        having("currency", "EUR"),
        having("name", " "),
        having("first", "2027-01-01"),
        having("last", "2025-01-01")
      )
    do withClue(fund)(refused(of, keeping(fund), 422))
    keeping(having("last", "soon")).status shouldBe 400
    of.has("budget") shouldBe false
    of.book("plan.xlsx", Plan)
    keep(of, preview, Main): Unit
    val second = ok(of.post("read", asking("plan.xlsx", "main", "granted")))
    refused(
      of,
      of.post("keep", ujson.Obj("read" -> second("read"), "fund" -> Main)),
      422
    ): Unit
  }

  it should "not write over columns of a person's own" in {
    val of = planned()
    of.write(Funds, of.text(Funds).linesIterator.map(_ + "\town").mkString("", "\n", "\n"))
    val before = files(of)
    ok(of.get(2026))("canSave").bool shouldBe false
    // Nothing is asked of a site for it.
    refused(of, of.post("read", askingAddress("main")), 422) should include("funds.tsv")
    files(of) shouldBe before
  }

  "PUT api/budget/lines" should "say what a line pays for, which those under it take on" in {
    val of = planned()
    val view = ok(
      of.put(
        "lines/main/example-contests",
        lineAsked(of, "programmes" -> ujson.Arr("photos", "talks"), "note" -> " two\nlines ")
      )
    )
    val contests = line(view, "example-contests")
    contests("pays") shouldBe ujson.Obj(
      "programmes" -> ujson.Arr("photos", "talks"),
      "direction" -> Null,
      "inherited" -> false
    )
    contests("note").str shouldBe "two lines"
    val prizes = line(view, "example-prizes")
    (prizes("pays")("inherited").bool, strings(prizes("pays")("programmes"))) shouldBe
      (true, Vector("photos", "talks"))
    val own = ok(
      of.put(
        "lines/main/example-prizes",
        lineAsked(of, "direction" -> "contests", "activity" -> "week")
      )
    )
    line(own, "example-prizes")("pays") shouldBe
      ujson.Obj("programmes" -> ujson.Arr(), "direction" -> "contests", "inherited" -> false)
    line(own, "example-prizes")("activity").str shouldBe "week"
    // What was said stays when a workbook is read again.
    of.book("report.xlsx", Report)
    val kept = keep(of, ok(of.post("read", asking("report.xlsx", "main", "reported"))), Null)
    line(kept, "example-prizes")("activity").str shouldBe "week"
    val none =
      ok(of.put("lines/main/example-contests", lineAsked(of, "programmes" -> ujson.Arr())))
    line(none, "example-contests")("pays") shouldBe Null
    line(none, "example-contests")("note") shouldBe Null
  }

  it should "refuse what the project does not have, another version and a line that is gone" in {
    val of = planned()
    val before = files(of)
    val prizes = "lines/main/example-prizes"
    def put(path: String, status: Int)(change: (String, ujson.Value)*) =
      refused(of, of.put(path, lineAsked(of, change*)), status): Unit
    put(prizes, 422)("programmes" -> ujson.Arr("gone"))
    put(prizes, 422)("direction" -> "gone")
    put(prizes, 422)("programmes" -> ujson.Arr(), "activity" -> "gone")
    put(prizes, 412)("programmes" -> ujson.Arr(), "version" -> "other")
    put("lines/main/gone", 409)("programmes" -> ujson.Arr())
    put("lines/gone/example-prizes", 409)("programmes" -> ujson.Arr())
    put(prizes, 409)("programmes" -> ujson.Arr(), "year" -> 2027)
    of.put(prizes, lineAsked(of)).status shouldBe 400
    of.put(prizes, lineAsked(of, "programmes" -> ujson.Arr(), "direction" -> "contests"))
      .status shouldBe 400
    files(of) shouldBe before
  }

  it should "take a note of the total, and nothing else" in {
    val of = planned()
    val before = files(of)
    for change <- Vector[(String, ujson.Value)](
        "programmes" -> ujson.Arr("photos"),
        "direction" -> "contests",
        "activity" -> "week"
      )
    do
      val asked = lineAsked(of, change)
      if change match
          case (key, _) => key == "activity"
      then asked("programmes") = ujson.Arr()
      withClue(change)(refused(of, of.put("lines/main/total", asked), 422) should include("note"))
    files(of) shouldBe before
    val asked = lineAsked(of, "programmes" -> ujson.Arr(), "note" -> "In two parts")
    shown(ok(of.put("lines/main/total", asked)))("total")("note").str shouldBe "In two parts"
  }

  it should "take no note of a total that is made of the lines, and say why" in {
    val of = fixture()
    val last = Plan.cells.keys.map(_.row).max
    val withoutTotal = Plan.copy(cells = Plan.cells.filterNot((at, _) => at.row == last))
    of.book("plan.xlsx", withoutTotal)
    val view = keep(of, ok(of.post("read", asking("plan.xlsx", Null, "granted"))), Main)
    shown(view)("total")("own").bool shouldBe false
    val before = files(of)
    val asked = lineAsked(of, "programmes" -> ujson.Arr(), "note" -> "By hand")
    refused(of, of.put("lines/main/total", asked), 422) should include("gave no total")
    refused(of, of.put("lines/main/nowhere", asked), 409): Unit
    files(of) shouldBe before
  }

  "A remark in a file of the budget" should "be told with its line, and nothing be written" in {
    val of = reported()
    for file <- Vector(Lines, Funds, Sources) do
      val whole = of.text(file)
      of.write(file, whole + "# a remark\n")
      val view = ok(of.get(2026))
      withClue(file) {
        view("problems").arr.map(_("line").num.toInt).toSet shouldBe Set(
          whole.linesIterator.size + 1
        )
        of.put("lines/main/example-prizes", lineAsked(of, "programmes" -> ujson.Arr()))
          .status should
          not be 200
        of.text(file) shouldBe whole + "# a remark\n"
      }
      of.write(file, whole)
  }

  "An empty line in a file of the budget" should "be read over, and left out by a save" in {
    val of = reported()
    val whole = of.text(Lines)
    of.write(Lines, whole.replaceFirst("\n", "\n\n") + "\n")
    val view = ok(of.get(2026))
    view("problems").arr shouldBe empty
    def note(text: String) =
      ok(
        of.put(
          "lines/main/example-postage",
          lineAsked(of, "programmes" -> ujson.Arr(), "note" -> text)
        )
      )
    note("Another"): Unit
    note("By weight"): Unit
    of.text(Lines) shouldBe whole
  }

  "A budget whose lines are paired" should "tell which of the two files is missing" in {
    for (name, role) <- Vector("programmes.tsv" -> "programmes", "directions.tsv" -> "directions")
    do
      val of = planned()
      ok(
        of.put(
          "lines/main/example-prizes",
          lineAsked(of, "programmes" -> ujson.Arr("photos"))
        )
      ): Unit
      Files.delete(of.path(name))
      val view = ok(of.get(2026))
      view("shown") shouldBe ujson.Arr()
      view("problems").arr.map(one => one("role").str -> one("file").str) shouldBe
        Vector(role -> name)
      view("problems")(0)("message").str should include("is not there")
      val why = refused(of, of.post("read", asking("plan.xlsx", "main", "granted")), 422)
      why should include(s"$name is not there")
      // One that names nothing of them reads, but takes no pair.
      of.write(Lines, of.text(Lines).replace("\tphotos\t", "\t\t"))
      val asked = lineAsked(of, "programmes" -> ujson.Arr("photos"))
      refused(of, of.put("lines/main/example-prizes", asked), 422) should include(name)
  }

  private def fundsAsked(of: BudgetFixture, funds: ujson.Value*): ujson.Obj = ujson.Obj(
    "version" -> ok(of.get(2026))("version"),
    "year" -> 2026,
    "funds" -> ujson.Arr(funds*)
  )

  private def withId(id: ujson.Value, fund: ujson.Obj): ujson.Obj =
    ujson.Obj.from(("id" -> id) +: fund.obj.toVector)

  "PUT api/budget/funds" should "change funds and add new ones, the ids given by the bot" in {
    val of = planned()
    val camp = withId(Null, fundOf("Main", "EUR"))
    val renamed = withId("main", fundOf("Example grant", "USD"))
    val view = ok(of.put("funds", fundsAsked(of, renamed, camp)))
    view("funds").arr.map(one => (one("id").str, one("name").str)) shouldBe
      Vector(("main", "Example grant"), ("main-2", "Main"))
    ok(of.put("funds", fundsAsked(of, renamed)))("funds").arr should have size 1
  }

  it should "refuse funds by which the lines would not read" in {
    val of = planned()
    val before = files(of)
    def refusing(status: Int, funds: ujson.Obj*): Unit =
      withClue(funds)(refused(of, of.put("funds", fundsAsked(of, funds*)), status)): Unit
    def having(key: String, value: ujson.Value) =
      val fund = withId("main", fundOf("Main", "USD"))
      fund(key) = value
      fund
    refusing(422)
    refusing(422, having("currency", "EUR"))
    refusing(422, having("currency", "dollars"))
    refusing(422, having("byYear", false))
    refusing(422, having("first", "2027-01-01"))
    refusing(422, having("name", ""))
    refusing(422, having("name", "Main"), having("name", "Main"))
    refusing(409, having("name", "Main"), having("id", "gone"))
    val other = fundsAsked(of, having("name", "Main"))
    other("version") = "other"
    refused(of, of.put("funds", other), 412): Unit
    files(of) shouldBe before
  }

  "PUT api/budget/explained" should "explain a finding while its sums stay, and take it back" in {
    val of = planned()
    of.write(Lines, of.text(Lines).replace("400.5", "390.5"))
    val before = ok(of.get(2026))
    val finding = shown(before)("findings")(0)
    (finding("check").str, finding("line").str, finding("sum").str, finding("other").str) shouldBe
      ("parts-differ", "example-contests", "600", "590.0")
    def explaining(view: ujson.Value, reason: String) = ujson.Obj(
      "version" -> view("explainedVersion"),
      "year" -> 2026,
      "findings" -> ujson.Arr(
        ujson.Obj.from(Vector("key", "sum", "other").map(key => key -> finding(key)))
      ),
      "reason" -> reason
    )
    val huge = explaining(before, "a prize")
    huge("findings")(0)("sum") = "1e999999999"
    of.put("explained", huge).status shouldBe 400
    val said = ok(of.put("explained", explaining(before, "a prize\nwas returned")))
    shown(said)("findings") shouldBe ujson.Arr()
    val one = shown(said)("explained")(0)
    (one("finding"), one("reason").str) shouldBe (finding, "a prize was returned")
    of.text(Said).linesIterator.next() shouldBe BudgetExplained.Header.mkString("\t")
    refused(of, of.put("explained", explaining(before, "again")), 412): Unit
    // With another sum it is open again.
    val text = of.text(Lines)
    of.write(Lines, text.replace("390.5", "380.5"))
    val changed = ok(of.get(2026))
    shown(changed)("findings").arr should have size 1
    refused(of, of.put("explained", explaining(changed, "why")), 409): Unit
    of.write(Lines, text)
    val back = ok(of.put("explained", explaining(ok(of.get(2026)), "\u0000\u0001")))
    (shown(back)("findings").arr.size, shown(back)("explained")) shouldBe (1, ujson.Arr())
    (back("problems"), of.text(Said).linesIterator.size) shouldBe (ujson.Arr(), 1)
  }

  "Every change of the budget" should "be refused while a count runs" in {
    val of = planned()
    of.book("report.xlsx", Report)
    val preview = ok(of.post("read", asking("report.xlsx", "main", "reported")))
    val (began, ends) = (CountDownLatch(1), CountDownLatch(1))
    val busy = Workspace(
      (_, _, _) =>
        began.countDown()
        ends.await()
        Outcome.Done
      ,
      () => Now
    )
    val handlers = of.handlersOn(busy)
    val options = of.project.options(2026, false, false, None).fold(fail(_), identity)
    busy.start(options) shouldBe true
    began.await(30, TimeUnit.SECONDS) shouldBe true
    try
      val keeping = ujson.Obj("read" -> preview("read"), "fund" -> Null)
      refused(of, of.requestOn(handlers, Method.Post, "api/budget/keep", keeping), 409)
      val asked = lineAsked(of, "programmes" -> ujson.Arr())
      val path = "api/budget/lines/main/example-prizes"
      refused(of, of.requestOn(handlers, Method.Put, path, asked), 409)
      ok(of.requestOn(handlers, Method.Get, "api/budget/2026", Null)): Unit
    finally ends.countDown()
  }

  "No answer outside api/budget" should "hold a line's name or a sum" in {
    val of = reported()
    of.write(Lines, of.text(Lines).replace("350.25", "Example prizes?"))
    def get(path: String) = String(of.request(Method.Get, path, Null).body, UTF_8)
    val answers = Vector(
      get("api/project"),
      get("api/runs/current"),
      get("api/reports/2026"),
      get("api/reports/2026/published"),
      get("api/documents/register"),
      get("api/documents/budget"),
      get("api/names/budget%2Flines.tsv"),
      get("api/names/budget/lines.tsv"),
      get("budget/lines.tsv"),
      get("api/reports/2026/files/lines.tsv"),
      String(
        of.request(Method.Post, "api/check", ujson.Obj("year" -> 2026)).body,
        UTF_8
      )
    )
    for
      answer <- answers
      secret <- Vector("Example prizes", "Example postage", "400.5", "149.75", "By weight")
    do answer should not include secret
  }

  "A budget of real size" should "be shown and kept in little time" in {
    val of = fixture()
    def book(year: Int) = sheet(
      s"Budget ${year.toString}",
      (row("Example grant") +: row("No.", "Item", "Total (USD)") +:
        (1 to 120).toVector.map(at =>
          row(at.toString, s"Example item ${at.toString}", (at * 10).toString)
        ) :+ row("", "Total", "72600"))*
    )
    val fund = fundOf("Main", "USD")
    fund("last") = "2028-12-31"
    val years = Vector(2026, 2027, 2028)
    val began = System.nanoTime()
    for
      (name, id) <- Vector("Main" -> "main", "Second" -> "second")
      year <- years
    do
      of.book("plan.xlsx", book(year))
      val asked = asking("plan.xlsx", if year == years.head then Null else id, "granted")
      asked("year") = year
      fund("name") = name
      keep(of, ok(of.post("read", asked)), if year == years.head then fund else Null): Unit
    TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - began) should be < 30L
    of.text(Lines).linesIterator.size shouldBe 121 * 6 + 1
    ok(of.get(2028))("shown").arr.map(one => all(one("lines")).size) shouldBe Vector(120, 120)
  }
