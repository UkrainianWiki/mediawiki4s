package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.attribute.FileTime

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Response}

/** The requests of what was moved and spent of a budget. */
class BudgetExpensesSpec extends AnyFlatSpec with Matchers with InputFiles:
  import BudgetFixture.*

  private val Null = ujson.Null
  private val Rates = "budget/rates.tsv"
  private val Pairs = "budget/expense-lines.tsv"
  private val Moves = "budget/moves.tsv"
  private val Table = "expenses.tsv"
  private val Settings = "project.json"
  private val Payee = "ExampleUser"

  private def answer(response: Response, status: Int): ujson.Value =
    val text = String(response.body, UTF_8)
    withClue(text)(response.status shouldBe status)
    text should not include Payee
    ujson.read(text)

  private def ok(response: Response): ujson.Value = answer(response, 200)

  private def why(response: Response, status: Int): String = answer(response, status)("why").str

  private def asking(file: String, fund: ujson.Value, fills: String): ujson.Obj =
    ujson.Obj("file" -> file, "year" -> 2026, "fund" -> fund, "fills" -> fills)

  /** A project with the plan of its one fund, `main`. */
  private def planned(): BudgetFixture =
    val of = BudgetFixture(Files.createDirectory(folder().resolve("example-project")), None)
    of.book("plan.xlsx", Plan)
    val fund = ujson.Obj(
      "name" -> "Main",
      "currency" -> "USD",
      "first" -> "2026-01-01",
      "last" -> "2027-12-31",
      "byYear" -> true
    )
    val read = ok(of.post("read", asking("plan.xlsx", Null, "granted")))("read")
    ok(of.post("keep", ujson.Obj("read" -> read, "fund" -> fund))): Unit
    of

  private def rows(of: BudgetFixture, rows: String*): Unit =
    of.write(Table, rows.map(row => s"$row\t$Payee\n").mkString("Date\tSum\tItem\tWho\n", "", ""))

  private val Columns = ujson.Obj(
    "head" -> Null,
    "separator" -> Null,
    "date" -> "Date",
    "amount" -> "Sum",
    "line" -> "Item",
    "currency" -> Null,
    "inFund" -> Null,
    "fund" -> Null,
    "year" -> Null,
    "payments" -> Null,
    "received" -> Null,
    "dates" -> Null,
    "trueDates" -> Null,
    "decimal" -> Null
  )

  private def having(of: ujson.Obj, change: (String, ujson.Value)*): ujson.Obj =
    ujson.Obj.from(of.value.toVector.filterNot((key, _) => change.toMap.contains(key)) ++ change)

  private val Chosen = ujson.Obj(
    "file" -> Table,
    "sheet" -> Null,
    "fund" -> "main",
    "currency" -> "USD",
    "replaces" -> ujson.Arr(),
    "columns" -> Columns
  )

  private def view(of: BudgetFixture): ujson.Value = ok(of.get(2026))

  private def choose(of: BudgetFixture, tables: ujson.Value*): Response = of.put(
    "expenses",
    ujson.Obj(
      "version" -> view(of)("tables")("version"),
      "year" -> 2026,
      "tables" -> ujson.Arr(tables*)
    )
  )

  /** That project with a table of these rows. */
  private def spent(payments: String*): BudgetFixture =
    val of = planned()
    rows(of, payments*)
    ok(choose(of, Chosen)): Unit
    of

  private def all(lines: ujson.Value): Vector[ujson.Value] =
    lines.arr.toVector.flatMap(line => line +: all(line("under")))

  private def line(view: ujson.Value, key: String): ujson.Value =
    all(view("shown")(0)("lines")).find(_("key").str == key).getOrElse(fail(s"no line $key"))

  private def atLeast(amount: String, is: Boolean) = ujson.Obj("amount" -> amount, "atLeast" -> is)
  private def atMost(amount: String, is: Boolean) = ujson.Obj("amount" -> amount, "atMost" -> is)

  private def changing(of: BudgetFixture, change: (String, ujson.Value)*): ujson.Obj =
    having(ujson.Obj("version" -> view(of)("version"), "year" -> 2026), change*)

  private def move(of: BudgetFixture, change: (String, ujson.Value)*): ujson.Obj = having(
    changing(
      of,
      "fund" -> "main",
      "date" -> "2026-02-01",
      "from" -> "example-prizes",
      "to" -> "example-lessons",
      "amount" -> "50.5",
      "reason" -> "Fewer prizes"
    ),
    change*
  )

  private def rate(currency: String, rate: String): ujson.Obj =
    ujson.Obj("currency" -> currency, "local" -> "XXX", "period" -> "2026", "rate" -> rate)

  "A table of expenses" should "be chosen by its columns, and give what was spent and is left" in {
    val of = planned()
    rows(of, "2026-01-10\t100.5\tExample prizes", "2026-01-20\t7\tExample contests")
    val before = view(of)
    before("tables") shouldBe ujson.Obj(
      "version" -> "",
      "files" -> ujson.Arr(Table, "plan.xlsx"),
      "chosen" -> ujson.Arr(),
      "problem" -> Null
    )
    line(before, "example-prizes")("spent") shouldBe Null
    before("allSpent") shouldBe Null
    val after = ok(choose(of, Chosen))
    val prizes = line(after, "example-prizes")
    prizes("spent") shouldBe atLeast("100.5", false)
    prizes("left") shouldBe atMost("300.0", false)
    prizes("moved") shouldBe Null
    prizes("months") shouldBe ujson.Arr(ujson.Obj("month" -> "2026-01", "amount" -> "100.5"))
    line(after, "example-contests")("spent") shouldBe atLeast("107.5", false)
    val fund = after("shown")(0)
    fund("total")("left") shouldBe atMost("892.5", false)
    fund("until").str shouldBe "2026-01-20"
    val table = after("tables")("chosen")(0)
    (table("name").str, table("rows").num, table("problem")) shouldBe (Table, 2, Null)
    table("asked") shouldBe Chosen
    (after("allSpent")("currency").str, after("allSpent")("sum").str) shouldBe ("USD", "107.5")
    ujson.read(of.text(Settings))("expenses") shouldBe ujson.Arr(Chosen)
    of.text(Settings) should not include "100.5"
    after("version") shouldBe before("version")
  }

  it should "tell the rows whose line may have lost a zero" in {
    val of = planned()
    val lines = "budget/lines.tsv"
    val changed = of.text(lines).replace("\t1.2\t", "\t1.10\t")
    changed should include("\t1.10\t")
    of.write(lines, changed)
    rows(of, "2026-01-10\t100.5\t1.1", "2026-01-11\t5\t1.10", "2026-01-12\t7\t1.1")
    val after = ok(choose(of, Chosen))
    line(after, "example-prizes")("spent") shouldBe atLeast("107.5", false)
    after("tables")("chosen")(0)("notes") shouldBe ujson.Arr(
      ujson.Obj(
        "note" -> "maybe-lost-zero",
        "heading" -> "Item",
        "rows" -> 2,
        "first" -> ujson.Arr(2, 4),
        "marks" -> ujson.Arr()
      )
    )
  }

  it should "have its columns proposed, without a row" in {
    val of = planned()
    rows(of, "2026-01-10\t100.5\tExample prizes")
    def headings(file: String, sheet: ujson.Value) = of.post(
      "expenses/headings",
      ujson.Obj("file" -> file, "sheet" -> sheet, "head" -> Null, "separator" -> Null)
    )
    val found = answer(headings(Table, Null), 200)
    found("problem") shouldBe Null
    found("columns").arr.map(_("name").str) shouldBe Vector("Date", "Sum", "Item", "Who")
    found("columns")(0)("proposal").str shouldBe "date"
    for file <- Vector("programmes.tsv", "../other.tsv", "gone.tsv") do
      why(headings(file, Null), 404) should include("no such")
    ok(headings("plan.xlsx", "Nowhere"))("problem")("problem").str shouldBe "no-sheet"
    of.has(Settings) shouldBe false
  }

  it should "be refused where it cannot be used so, and nothing be written" in {
    val of = planned()
    rows(of)
    def refused(status: Int, change: (String, ujson.Value)*) =
      why(choose(of, having(Chosen, change*)), status)
    refused(404, "file" -> "gone.tsv")
    refused(404, "file" -> "activities.tsv")
    refused(409, "fund" -> "nobody")
    refused(422, "fund" -> Null) should include("fund")
    refused(422, "currency" -> "dollars") should include("currency")
    refused(422, "replaces" -> ujson.Arr("other.tsv")) should include("replaces")
    refused(422, "replaces" -> ujson.Arr(Table)) should include("replaces")
    refused(422, "columns" -> having(Columns, "line" -> " ")) should include("columns")
    refused(400, "columns" -> having(Columns, "dates" -> "backwards"))
    why(choose(of, Chosen, Chosen), 422) should include("twice")
    val old = ujson.Obj("version" -> "old", "year" -> 2026, "tables" -> ujson.Arr())
    why(of.put("expenses", old), 412) should include("tables")
    of.has(Settings) shouldBe false
  }

  it should "be read again only when its file is another" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    val path = of.path(Table)
    val time = Files.getLastModifiedTime(path)
    def seen = line(view(of), "example-prizes")("spent")("amount").str
    seen shouldBe "100"
    // The same size and time, by which nobody can tell it from the one that was read.
    rows(of, "2026-01-10\t200\tExample prizes")
    Files.setLastModifiedTime(path, time)
    seen shouldBe "100"
    Files.setLastModifiedTime(path, FileTime.fromMillis(time.toMillis + 1000))
    seen shouldBe "200"
  }

  it should "leave what was spent unknown when it is gone, and never nothing" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    Files.delete(of.path(Table))
    val gone = view(of)
    val table = gone("tables")("chosen")(0)
    table("problem")("problem").str shouldBe "no-file"
    line(gone, "example-prizes")("spent") shouldBe Null
    line(gone, "example-prizes")("left") shouldBe Null
    (gone("canSave").bool, gone("allSpent")) shouldBe (true, Null)
    // It may stay among the tables while another comes.
    of.write("more.tsv", "Date\tSum\tItem\n2026-01-11\t5\tExample prizes\n")
    val both = ok(choose(of, Chosen, having(Chosen, "file" -> "more.tsv")))
    line(both, "example-prizes")("spent") shouldBe atLeast("5", true)
    line(both, "example-prizes")("left") shouldBe atMost("395.5", true)
  }

  it should "not be read behind a link that leads out of the project" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    val elsewhere = folder().resolve(Table)
    Files.move(of.path(Table), elsewhere)
    Files.createSymbolicLink(of.path(Table), elsewhere)
    val seen = view(of)
    seen("tables")("files") shouldBe ujson.Arr("plan.xlsx")
    seen("tables")("chosen")(0)("problem")("problem").str shouldBe "no-file"
  }

  it should "be told as a problem when the settings do not read" in {
    val of = spent()
    val settings = ujson.read(of.text(Settings))
    settings("expenses") = ujson.Arr(ujson.Obj("file" -> 5))
    of.write(Settings, ujson.write(settings))
    val seen = view(of)
    seen("tables")("problem").str should include("project.json")
    line(seen, "example-prizes")("spent") shouldBe Null
    rows(of, "2026-01-10\t100\tExample prizes")
    ok(choose(of, Chosen))("tables")("problem") shouldBe Null
  }

  "A row that is not counted" should "be told by its reason, fund and year, and without itself" in {
    val of = spent(
      "2026-01-10\t100\tExample prizes",
      "2026-01-11\t20\tSomething else",
      "2026-01-12\t30\tsomething  ELSE",
      "\t4\tExample prizes"
    )
    val seen = view(of)
    seen("unused").arr
      .map(one => (one("reason").str, one("paid")("rows").num, one("paid")("sums"))) should
      contain theSameElementsAs Vector(
        ("unknown-line", 2, ujson.Arr(ujson.Obj("currency" -> "USD", "amount" -> "50"))),
        ("no-date", 1, ujson.Arr(ujson.Obj("currency" -> "USD", "amount" -> "4")))
      )
    val way = seen("ways")(0)
    (way("fund").str, way("year").num, way("rows")("rows").num) shouldBe ("main", 2026, 2)
    (way("first").str, way("last").str) shouldBe ("2026-01-11", "2026-01-12")
    (way("changed"), way("likely")) shouldBe (Null, ujson.Arr())
    line(seen, "example-prizes")("left") shouldBe atMost("300.5", true)
  }

  "PUT api/budget/expense-lines" should "pair what the accounting writes, and take it back" in {
    val of = spent("2026-01-11\t20\tSomething else")
    def pair(written: String, key: ujson.Value, more: (String, ujson.Value)*) = of.put(
      "expense-lines",
      changing(
        of,
        ("fund" -> ujson.Str("main")) +:
          ("pairs" -> ujson.Arr(ujson.Obj("written" -> written, "key" -> key))) +: more*
      )
    )
    val paired = ok(pair("Something else", "example-prizes"))
    line(paired, "example-prizes")("spent") shouldBe atLeast("20", false)
    (paired("ways"), paired("unused")) shouldBe (ujson.Arr(), ujson.Arr())
    paired("pairs") shouldBe ujson.Arr(
      ujson.Obj(
        "fund" -> "main",
        "year" -> 2026,
        "written" -> "Something else",
        "key" -> "example-prizes",
        "gone" -> false
      )
    )
    ok(pair("SOMETHING else", "example-lessons"))("pairs").arr should have size 1
    ok(pair("Something else", Null))("pairs") shouldBe ujson.Arr()
    val before = of.text(Pairs)
    why(pair("Something else", "nowhere"), 409)
    why(pair("Something else", "total"), 409)
    why(pair("Something else", "example-prizes", "fund" -> "nobody"), 409)
    why(pair("Something else", "example-prizes", "version" -> "old"), 412)
    of.text(Pairs) shouldBe before
  }

  "PUT api/budget/rates" should "keep rates, by which local money is counted" in {
    val of = planned()
    rows(of, "2026-01-11\t100\tExample prizes")
    ok(choose(of, having(Chosen, "currency" -> "XXX")))("unused")(0)("reason").str shouldBe
      "no-rate"
    def put(rates: ujson.Value*) = of.put("rates", changing(of, "rates" -> ujson.Arr(rates*)))
    val kept = ok(put(rate("USD", "40")))
    line(kept, "example-prizes")("spent") shouldBe atLeast("2.5", false)
    kept("rates") shouldBe ujson.Arr(rate("USD", "40"))
    (kept("allSpent")("currency").str, kept("allSpent")("sum").str) shouldBe ("XXX", "100")
    val before = of.text(Rates)
    for wrong <- Vector("0", "-1", "", "much", "1e999999999") do
      withClue(wrong) {
        val told = why(put(rate("USD", "40"), rate("EUR", wrong)), 422)
        told should include("rate 2")
      }
    of.text(Rates) shouldBe before
  }

  it should "give sums that a rate makes in cents" in {
    val of = planned()
    rows(of, "2026-01-11\t100\tExample prizes")
    ok(choose(of, having(Chosen, "currency" -> "XXX"))): Unit
    val kept =
      ok(of.put("rates", changing(of, "rates" -> ujson.Arr(rate("USD", "30")))))
    val prizes = line(kept, "example-prizes")
    prizes("spent") shouldBe atLeast("3.33", false)
    prizes("left") shouldBe atMost("397.17", false)
    prizes("months")(0)("amount").str shouldBe "3.33"
    // Half a cent is not in both of the sums.
    rows(of, "2026-01-11\t99.75\tExample prizes")
    val half =
      ok(of.put("rates", changing(of, "rates" -> ujson.Arr(rate("USD", "30")))))
    line(half, "example-prizes")("spent") shouldBe atLeast("3.33", false)
    line(half, "example-prizes")("left") shouldBe atMost("397.17", false)
  }

  it should "have the rate of a workbook proposed, which is not written by itself" in {
    val of = planned()
    val report = Vector(
      row("Example grant"),
      row("No.", "Item", "Budgeted (USD)", "Spent (XYZ)", "Spent (USD, 12,5 XYZ per 1 USD)"),
      row("1", "Example contests", "600", "1000", "80"),
      row("1.1", "Example prizes", "400.5", "500", "40"),
      row("1.2", "Example postage", "199.5", "500", "40"),
      row("2", "Example lessons", "400", "0", "0"),
      row("", "Total", "1000", "1000", "80")
    )
    of.book("report.xlsx", sheet("Report 2026", report*))
    val read = ok(of.post("read", asking("report.xlsx", "main", "reported")))
    val proposed = ujson.Obj(
      "rate" ->
        ujson.Obj("currency" -> "USD", "local" -> "XYZ", "period" -> "2026", "rate" -> "12.5"),
      "where" -> "report.xlsx",
      "sheet" -> "Report 2026"
    )
    read("proposedRate") shouldBe proposed
    view(of)("proposedRates") shouldBe ujson.Arr()
    val kept = ok(of.post("keep", ujson.Obj("read" -> read("read"), "fund" -> Null)))
    kept("proposedRates") shouldBe ujson.Arr(proposed)
    ok(of.get(2025))("proposedRates") shouldBe ujson.Arr()
    of.has(Rates) shouldBe false
    val now = ok(of.put("rates", changing(of, "rates" -> ujson.Arr(proposed("rate")))))
    now("proposedRates") shouldBe ujson.Arr()
  }

  "POST api/budget/moves" should "move money between two lines, and tell one that is over" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    val moved = ok(of.post("moves", move(of)))
    val prizes = line(moved, "example-prizes")
    (prizes("moved").str, prizes("over").bool) shouldBe ("-50.5", false)
    prizes("left") shouldBe atMost("250.0", false)
    line(moved, "example-lessons")("moved").str shouldBe "50.5"
    prizes("moves") shouldBe ujson.Arr(
      ujson.Obj(
        "at" -> 0,
        "date" -> "2026-02-01",
        "from" -> "example-prizes",
        "to" -> "example-lessons",
        "amount" -> "50.5",
        "reason" -> "Fewer prizes"
      )
    )
    val over = ok(of.post("moves", move(of, "amount" -> "300")))
    line(over, "example-prizes")("over").bool shouldBe true
    line(over, "example-prizes")("left") shouldBe atMost("-50.0", false)
    over("shown")(0)("findings").arr.map(one => (one("check").str, one("line").str)) should
      contain("over-budget" -> "example-prizes")
  }

  it should "refuse one that says nothing, with the reason" in {
    val of = planned()
    def refused(status: Int, change: (String, ujson.Value)*) =
      why(of.post("moves", move(of, change*)), status)
    refused(422, "amount" -> "0") should include("above")
    refused(422, "amount" -> "-5") should include("above")
    refused(422, "reason" -> " ") should include("reason")
    refused(422, "to" -> "example-prizes")
    refused(422, "to" -> "example-contests")
    refused(409, "to" -> "nowhere")
    refused(409, "to" -> "total")
    refused(409, "fund" -> "nobody")
    refused(409, "year" -> 2027)
    refused(412, "version" -> "old")
    refused(400, "amount" -> "much")
    refused(400, "date" -> "tomorrow")
    of.has(Moves) shouldBe false
  }

  "POST api/budget/moves/remove" should "take back that very move" in {
    val of = planned()
    ok(of.post("moves", move(of))): Unit
    ok(of.post("moves", move(of, "amount" -> "7"))): Unit
    def remove(change: (String, ujson.Value)*) =
      of.post("moves/remove", move(of, ("at" -> ujson.Num(0)) +: change*))
    why(remove("at" -> 1), 409) should include("move")
    why(remove("at" -> 5), 409)
    why(remove("at" -> -1), 409)
    why(remove("reason" -> "Another"), 409)
    why(remove("version" -> "old"), 412)
    val left = ok(remove())
    line(left, "example-prizes")("moved").str shouldBe "-7"
    // It is not there any more.
    why(remove(), 409)
  }

  "A broken file beside the lines" should "leave the budget to be seen, and nothing be saved" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    ok(of.post("moves", move(of))): Unit
    val whole = of.text(Moves)
    of.write(Moves, whole.replace("50.5", "much"))
    val seen = view(of)
    seen("canSave").bool shouldBe false
    seen("problems").arr.map(one => (one("role").str, one("file").str, one("line").num)) shouldBe
      Vector(("budget", "moves.tsv", 2))
    val prizes = line(seen, "example-prizes")
    prizes("granted")("amount").str shouldBe "400.5"
    for key <- Vector("moved", "spent", "left") do withClue(key)(prizes(key) shouldBe Null)
    why(of.post("moves", move(of)), 422) should include("moves.tsv")
    // A column that a person added is kept, or the save refused.
    val more = whole.linesIterator.map(row => s"$row\tmine").mkString("", "\n", "\n")
    of.write(Moves, more)
    view(of)("canSave").bool shouldBe false
    why(of.post("moves", move(of)), 422)
    of.text(Moves) shouldBe more
  }

  "A line that a move or a pair names" should "stay when a workbook lacks it, and be told" in {
    val of = planned()
    ok(of.post("moves", move(of))): Unit
    val rows = Vector(
      row("Example grant"),
      row("", "Item", "Unit", "Units", "Price (USD)", "Total (USD)", "Notes"),
      row("", "Expenses"),
      row("2", "Example lessons", "", "", "", "400"),
      row("", "Total expenses", "", "", "", "400")
    )
    of.book("plan.xlsx", sheet("Budget 2026", rows*))
    val read = ok(of.post("read", asking("plan.xlsx", "main", "granted")))
    read("gone").arr.map(_("key").str) should contain("example-prizes")
    read("staying").arr.toVector should contain(
      ujson.Obj("key" -> "example-prizes", "moves" -> 1, "pairs" -> 0)
    )
    ok(of.post("keep", ujson.Obj("read" -> read("read"), "fund" -> Null))): Unit
    line(view(of), "example-prizes")("moves").arr should have size 1
  }

  "A fund with a move" should "keep its currency and its years" in {
    val of = planned()
    ok(of.post("moves", move(of))): Unit
    val fund = view(of)("funds")(0).obj
    def put(change: (String, ujson.Value)*) =
      of.put("funds", changing(of, "funds" -> ujson.Arr(having(ujson.Obj.from(fund), change*))))
    why(put("currency" -> "EUR"), 422)
    why(put("byYear" -> false), 422)
    ok(put("name" -> "Another"))("shown").arr should have size 1
  }

  "Requests of the expenses" should "take only their own method" in {
    val of = planned()
    for path <- Vector("expenses", "expense-lines", "rates") do
      of.post(path, Null).status shouldBe 405
      of.put(path, Null).status shouldBe 400
    for path <- Vector("expenses/headings", "moves", "moves/remove") do
      of.put(path, Null).status shouldBe 405
      of.post(path, Null).status shouldBe 400
    of.request(Method.Get, "api/budget/expenses/headings", Null).status shouldBe 405
  }
