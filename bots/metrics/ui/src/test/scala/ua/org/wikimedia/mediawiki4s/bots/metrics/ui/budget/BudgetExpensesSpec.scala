package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.attribute.FileTime

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.BudgetFixture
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
    "decimal" -> Null,
    "payee" -> Null,
    "purpose" -> Null,
    "taxNumber" -> Null,
    "document" -> Null,
    "ownAccount" -> Null,
    "otherAccount" -> Null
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
      "filesProblem" -> Null,
      "toSaveAgain" -> ujson.Arr(),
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
    (table("onLines").num, table("notOnLines").num) shouldBe (2, 0)
    (table("first").str, table("last").str) shouldBe ("2026-01-10", "2026-01-20")
    (after("allSpent")("currency").str, after("allSpent")("sum").str) shouldBe ("USD", "107.5")
    after("allSpent")("missingFunds") shouldBe ujson.Arr()
    ujson.read(of.text(Settings))("expenses") shouldBe ujson.Arr(Chosen)
    of.text(Settings) should not include "100.5"
    after("version") shouldBe before("version")
  }

  it should "tell what was spent as the least where it begins after the first month" in {
    val of = planned()
    rows(of, "2026-02-01\t100.5\tExample prizes")
    val after = ok(choose(of, Chosen))
    val fund = after("shown")(0)
    (fund("since"), fund("until"), fund("beginLate")) shouldBe
      (ujson.Str("2026-02-01"), ujson.Str("2026-02-01"), ujson.True)
    val prizes = line(after, "example-prizes")
    prizes("spent") shouldBe atLeast("100.5", true)
    prizes("left") shouldBe atMost("300.0", true)
    after("allSpent")("atLeast") shouldBe ujson.True
    rows(of, "2026-01-31\t1\tNowhere\tExample", "2026-02-01\t100.5\tExample prizes")
    val whole = view(of)("shown")(0)
    (whole("since"), whole("beginLate")) shouldBe (ujson.Str("2026-01-31"), ujson.False)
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
        "marks" -> ujson.Arr(),
        "values" -> 0
      )
    )
  }

  it should "tell of several funds in a column that is not chosen, by their number alone" in {
    val of = planned()
    of.write(
      Table,
      "Date\tSum\tItem\tGrant\n2026-01-10\t5\tExample prizes\tExample_2025\n" +
        "2026-01-11\t6\tExample prizes\tExample_2026\n"
    )
    val notes = ujson.Arr(
      ujson.Obj(
        "note" -> "several-funds",
        "heading" -> "Grant",
        "rows" -> 0,
        "first" -> ujson.Arr(),
        "marks" -> ujson.Arr(),
        "values" -> 2
      )
    )
    val asked = ujson.Obj("file" -> Table, "sheet" -> Null, "head" -> Null, "separator" -> Null)
    ok(of.post("expenses/headings", asked))("notes") shouldBe notes
    ok(choose(of, Chosen))("tables")("chosen")(0)("notes") shouldBe notes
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
    // Only the heading of a column that may name people.
    val examples = found("columns").arr.map(of => (of("proposal"), of("examples").arr.size))
    examples.map((_, size) => size) shouldBe Vector(1, 1, 0, 0)
    examples.last shouldBe (Null, 0)
    for file <- Vector("programmes.tsv", "../other.tsv", "gone.tsv") do
      why(headings(file, Null), 404) should include("no such")
    ok(headings("plan.xlsx", "Nowhere"))("problem")("problem").str shouldBe "no-sheet"
    of.has(Settings) shouldBe false
  }

  it should "be asked about at each column that may be the sum, and read once it is answered" in {
    val of = planned()
    of.write(
      Table,
      s"Date\tSum\tPaid\tItem\n2026-01-20\t5\t1.234\t2.1\n2026-01-21\t5\t$Payee\t2.1\n"
    )
    val found = ok(
      of.post(
        "expenses/headings",
        ujson.Obj("file" -> Table, "sheet" -> Null, "head" -> Null, "separator" -> Null)
      )
    )
    val paid = found("columns")(2)
    paid("examples").arr shouldBe empty
    paid("questions") shouldBe ujson.Arr(
      ujson.Obj("question" -> "thousands", "heading" -> "Paid", "examples" -> ujson.Arr())
    )
    def table(decimal: ujson.Value) = having(
      Chosen,
      "columns" -> having(Columns, "amount" -> "Paid", "decimal" -> decimal)
    )
    def chosen(decimal: ujson.Value) = ok(choose(of, table(decimal)))("tables")("chosen")(0)
    val problem = chosen(Null)("problem")
    problem("problem").str shouldBe "unanswered"
    // Nor is a value told there.
    problem("questions") shouldBe paid("questions")
    problem("text").str should not include "1.234"
    val read = chosen("comma")
    (read("problem"), read("rows").num) shouldBe (Null, 2)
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
    refused(422, "sheet" -> "Example sheet") should include("sheet")
    val old = ujson.Obj("version" -> "old", "year" -> 2026, "tables" -> ujson.Arr())
    why(of.put("expenses", old), 412) should include("tables")
    of.has(Settings) shouldBe false
  }

  it should "be refused when the file has no column of a name, which is not repeated" in {
    val of = planned()
    rows(of, "2026-01-10\t100\tExample prizes")
    def refused(table: ujson.Value) =
      val told = why(choose(of, table), 422)
      told should include(Table)
      told should not include "Example prizes"
    def named(change: (String, ujson.Value)*) =
      having(Chosen, "columns" -> having(Columns, change*))
    refused(named("payee" -> Payee))
    refused(named("purpose" -> "Example prizes"))
    refused(named("document" -> "Number"))
    refused(named("payments" -> "own-column", "received" -> "Credit"))
    // Without headings the columns have letters.
    val lettered = Vector[(String, ujson.Value)](
      "head" -> 0,
      "date" -> "A",
      "amount" -> "B",
      "line" -> "C"
    )
    refused(named(lettered :+ ("payee" -> Payee)*))
    of.has(Settings) shouldBe false
    ok(choose(of, named(lettered :+ ("payee" -> "D")*))): Unit
  }

  it should "be refused a name of a column while its file cannot be read" in {
    val of = planned()
    of.write(Table, "Date;Sum,Item\n1;2,3\n")
    why(choose(of, having(Chosen, "columns" -> having(Columns, "payee" -> Payee))), 422) should
      include(Table)
    of.has(Settings) shouldBe false
  }

  it should "stay as it is beside others when its headings are other ones now" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    of.write(Table, "Day\tMoney\n2026-01-10\t100\n")
    of.write("more.tsv", "Date\tSum\tItem\n2026-01-11\t5\tExample prizes\n")
    ok(choose(of, Chosen, having(Chosen, "file" -> "more.tsv")))("tables")("chosen")(0)(
      "problem"
    )("problem").str shouldBe "which-row"
    val other = having(Chosen, "columns" -> having(Columns, "payee" -> Payee))
    why(choose(of, other), 422) should include(Table)
    ok(choose(of)): Unit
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
    rows(of, "2026-01-10\t3000\tExample prizes")
    Files.setLastModifiedTime(path, time)
    seen shouldBe "3000"
  }

  it should "be read again when only its time is another" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    val path = of.path(Table)
    def seen = line(view(of), "example-prizes")("spent")("amount").str
    val (time, size) = (Files.getLastModifiedTime(path), Files.size(path))
    seen shouldBe "100"
    rows(of, "2026-01-10\t200\tExample prizes")
    Files.setLastModifiedTime(path, FileTime.fromMillis(time.toMillis + 1000))
    Files.size(path) shouldBe size
    seen shouldBe "200"
  }

  it should "be chosen once, however its sheet is told" in {
    val of = planned()
    val sheets = Vector("One", "Two").map(name =>
      sheet(name, row("Date", "Sum", "Item"), row("2026-01-10", "100", "Example prizes"))
    )
    of.book("one.xlsx", sheets.head)
    of.book("two.xlsx", sheets*)
    def table(file: String, name: ujson.Value) = having(Chosen, "file" -> file, "sheet" -> name)
    why(choose(of, table("one.xlsx", Null), table("one.xlsx", "One")), 422) should include("twice")
    why(choose(of, table("two.xlsx", "One"), table("two.xlsx", "One")), 422) should
      include("twice")
    of.has(Settings) shouldBe false
    val both = ok(choose(of, table("two.xlsx", "One"), table("two.xlsx", "Two")))
    line(both, "example-prizes")("spent") shouldBe atLeast("200", false)
    // Another name of the same file.
    Files.createSymbolicLink(of.path("link.xlsx"), of.path("one.xlsx"))
    why(choose(of, table("one.xlsx", "One"), table("link.xlsx", "One")), 422) should
      include("twice")
    // Nor is it counted twice where somebody wrote it so into the settings.
    val settings = ujson.read(of.text(Settings))
    settings("expenses") = ujson.Arr(table("one.xlsx", Null), table("one.xlsx", "One"))
    of.write(Settings, ujson.write(settings))
    val seen = view(of)
    seen("tables")("problem").str should include("project.json")
    line(seen, "example-prizes")("spent") shouldBe Null
  }

  "A table of an older program" should "be told by its name, since it is not read" in {
    val of = planned()
    for name <- Vector("Old.XLS", "old.dbf", "~$Old.xls", "old.txt") do of.write(name, "example")
    val tables = view(of)("tables")
    tables("toSaveAgain") shouldBe ujson.Arr("Old.XLS", "old.dbf")
    tables("files") shouldBe ujson.Arr("plan.xlsx")
  }

  "A list of accounts" should "never be offered, whatever name the register gives it" in {
    val of = planned()
    of.write("people.tsv", s"$Payee\n")
    of.write("lists/more.tsv", s"$Payee\n")
    Files.createDirectory(of.path("sub")): Unit
    Files.createSymbolicLink(of.path("inner.tsv"), of.path("people.tsv"))
    Files.createSymbolicLink(of.path("other.tsv"), of.path("lists/more.tsv"))
    rows(of)
    val register = of.text("activities.tsv")
    def named(file: String, id: String) =
      s"$id\tExample $id\tphotos\t2026-03-10\t2026-03-20\t\taccounts\t$file\t\t\t\n"
    of.write(
      "activities.tsv",
      register + named("sub/../people.tsv", "one") + named("lists/more.tsv", "two")
    )
    view(of)("tables")("files") shouldBe ujson.Arr(Table, "plan.xlsx")
    for file <- Vector("people.tsv", "inner.tsv", "other.tsv") do
      withClue(file)(why(choose(of, having(Chosen, "file" -> file)), 404) should include("no such"))
  }

  it should "keep every file from being offered while the register does not read" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    val register = of.text("activities.tsv")
    of.write("people.tsv", s"$Payee\n")
    val broken = Vector(
      "Nothing of a register\n",
      register.replace("2026-03-10", "in March"),
      // The row that names the accounts is the one that does not read.
      s"${register}fest\tExample fest\tphotos\t2026-03-10\t2026-03-20\t\tAccounts\tpeople.tsv\t\t\t\n"
    )
    for text <- broken do
      withClue(text) {
        of.write("activities.tsv", text)
        val tables = view(of)("tables")
        (tables("files"), tables("filesProblem").str) shouldBe
          (ujson.Arr(), "register-not-read")
        tables("chosen")(0)("problem")("problem").str shouldBe "not-looked-at"
        view(of)("allSpent") shouldBe Null
        val asked = ujson.Obj("sheet" -> Null, "head" -> Null, "separator" -> Null)
        why(
          of.post("expenses/headings", having(asked, "file" -> "people.tsv")),
          422
        ) should include("activities.tsv")
        why(choose(of, Chosen), 422) should include("activities.tsv")
      }
    of.write("activities.tsv", register)
    line(view(of), "example-prizes")("spent") shouldBe atLeast("100", false)
    // Without a register nothing names accounts.
    Files.delete(of.path("activities.tsv"))
    view(of)("tables")("files").arr should contain(ujson.Str("people.tsv"))
  }

  "Another year than that of the table" should "have nothing spent known, nor left" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    val lines = of.text("budget/lines.tsv")
    of.write(
      "budget/lines.tsv",
      lines + lines.linesIterator
        .drop(1)
        .mkString("", "\n", "\n")
        .replace("\t2026\t", "\t2027\t")
    )
    val seen = ok(of.get(2027))
    val prizes = line(seen, "example-prizes")
    prizes("granted")("amount").str shouldBe "400.5"
    for key <- Vector("spent", "left") do withClue(key)(prizes(key) shouldBe Null)
    val fund = seen("shown")(0)
    (fund("until"), fund("total")("spent"), seen("allSpent")) shouldBe (Null, Null, Null)
  }

  "Local money without a rate" should "be in all that was spent, and never be 0" in {
    val of = planned()
    rows(
      of,
      "2026-01-10\t400\tExample prizes",
      "2026-01-11\t-50\tExample prizes",
      "2026-01-11\t7\tSomething else"
    )
    val columns = having(Columns, "payments" -> "positive")
    val chosen = having(Chosen, "currency" -> "XXX", "columns" -> columns)
    val seen = ok(choose(of, chosen))("allSpent")
    (seen("currency").str, seen("sum").str, seen("rows").num) shouldBe ("XXX", "350", 2)
    seen("others")("rows").num shouldBe 0
    // The one whose line is not known is not in it.
    seen("atLeast").bool shouldBe true
    rows(of, "2026-01-10\t400\tExample prizes")
    view(of)("allSpent")("atLeast").bool shouldBe false
  }

  it should "tell which rate it needs, that of the fund's money in the local one" in {
    val of = planned()
    rows(of, "2026-01-10\t400\tExample prizes", "2026-01-11\t40\tExample prizes")
    val seen = ok(choose(of, having(Chosen, "currency" -> "XXX")))
    seen("ratesNeeded") shouldBe ujson.Arr(
      ujson.Obj(
        "currency" -> "USD",
        "local" -> "XXX",
        "rows" -> 2,
        "months" -> ujson.Arr(ujson.Obj("month" -> "2026-01", "rows" -> 2))
      )
    )
    ok(of.put("rates", changing(of, "rates" -> ujson.Arr(rate("USD", "40")))))(
      "ratesNeeded"
    ) shouldBe ujson.Arr()
  }

  it should "need the rate of another money in the local one, where the fund is in that" in {
    val of = planned()
    of.write(Rates, "currency\tlocal\tperiod\trate\nEUR\tUSD\t2026\t2\n")
    rows(of, "2026-01-10\t400\tExample prizes")
    ok(choose(of, having(Chosen, "currency" -> "GBP")))("ratesNeeded")(0)("currency").str shouldBe
      "GBP"
  }

  it should "have no sum where nobody told which money it is, nor where none was paid" in {
    val of = planned()
    rows(of, "2026-01-10\t400\tExample prizes")
    val seen = ok(choose(of, having(Chosen, "currency" -> Null)))("allSpent")
    (seen("currency"), seen("sum"), seen("atLeast").bool) shouldBe (Null, Null, true)
    val kept = ok(of.put("rates", changing(of, "rates" -> ujson.Arr(rate("USD", "40")))))
    kept("allSpent")("currency").str shouldBe "XXX"
    kept("allSpent")("sum") shouldBe Null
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

  "Another table with the same payments" should "be told beside each, the likeliest first" in {
    val of = planned()
    val day = "2026-01-10\t100\tExample prizes"
    val other = "2026-01-11\t7\tSomething else"
    rows(of, day, day, other, "2026-01-12\t5\tExample prizes")
    val head = "Date\tSum\tItem\tWho\n"
    of.write("newer.tsv", s"$head$day\t\n$day\t\n$other\t\n")
    of.write("small.tsv", s"$head$day\t\n")
    val newer = having(Chosen, "file" -> "newer.tsv")
    val small = having(Chosen, "file" -> "small.tsv")
    def told(seen: ujson.Value) = seen("tables")("chosen").arr.toVector.map(table =>
      (
        table("again").num,
        table("overlaps").arr.toVector.map(one => (one("table").str, one("rows").num))
      )
    )
    told(ok(choose(of, Chosen, small, newer))) shouldBe Vector(
      (1, Vector(("newer.tsv", 3), ("small.tsv", 1))),
      (0, Vector((Table, 1), ("newer.tsv", 1))),
      (1, Vector((Table, 3), ("small.tsv", 1)))
    )
    told(ok(choose(of, Chosen, having(newer, "replaces" -> ujson.Arr(Table))))) shouldBe
      Vector((0, Vector.empty), (1, Vector.empty))
  }

  "All that is not counted" should "be told in one number, what was received apart" in {
    val of = spent(
      "2026-01-10\t100\tExample prizes",
      "2026-01-11\t7\tSomething else",
      "\t5\tExample prizes",
      "2026-01-12\t-3\tNobody"
    )
    def usd(rows: Int, amount: String) = ujson.Obj(
      "rows" -> rows,
      "sums" -> ujson.Arr(ujson.Obj("currency" -> "USD", "amount" -> amount)),
      "unsummed" -> 0
    )
    val columns = having(Columns, "payments" -> "positive")
    val seen = ok(choose(of, having(Chosen, "columns" -> columns)))
    seen("uncounted") shouldBe ujson.Obj("paid" -> usd(2, "12"), "received" -> usd(1, "3"))
  }

  "The ways to write a line" should "stand with the most money first" in {
    val of = spent(
      "2026-01-10\t100\tLess",
      "2026-01-11\t700\tMost",
      "2026-01-11\t60\tLess"
    )
    view(of)("ways").arr.map(_("written").str) shouldBe Vector("Most", "Less")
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
    val blank = ujson.Obj("currency" -> " ", "local" -> " ", "period" -> " ", "rate" -> " ")
    why(put(blank), 422) should include("rate 1")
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
        "reason" -> "Fewer prizes",
        "outsideFund" -> false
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
    val wrong = Vector(
      "much",
      "1.125",
      "1,125",
      "1e999999999",
      "1e-999999999",
      "1e30000000",
      "1e100000",
      "9" * 21,
      "9" * 100000
    )
    for amount <- wrong do
      withClue(amount.take(20))(refused(422, "amount" -> amount) should startWith("amount"))
    refused(400, "date" -> "tomorrow")
    of.has(Moves) shouldBe false
  }

  it should "refuse a day that is not of the fund, or after today, and tell an older one" in {
    val of = planned()
    // Today is 3 February 2026.
    for day <- Vector("1999-01-01", "2028-01-01", "2026-02-04") do
      withClue(day) {
        why(of.post("moves", move(of, "date" -> day)), 422) should startWith("date")
        why(of.post("moves/tried", move(of, "date" -> day)), 422) should startWith("date")
      }
    of.has(Moves) shouldBe false
    ok(of.post("moves", move(of, "date" -> "2026-02-03"))): Unit
    // A file that was written before, or by hand.
    of.write(Moves, of.text(Moves).replace("2026-02-03", "1999-01-01"))
    val seen = ok(of.post("moves", move(of)))
    line(seen, "example-prizes")("moves").arr
      .map(one => (one("date").str, one("outsideFund").bool)) shouldBe
      Vector(("1999-01-01", true), ("2026-02-01", false))
    val old = move(of, "date" -> "1999-01-01", "at" -> 0)
    line(ok(of.post("moves/remove", old)), "example-prizes")("moves").arr should have size 1
  }

  "POST api/budget/moves/tried" should "tell what both lines would have, and keep nothing" in {
    val of = spent("2026-01-10\t100\tExample prizes")
    def tried(change: (String, ujson.Value)*) =
      val asked = move(of, ("reason" -> ujson.Str("")) +: change*)
      ok(of.post("moves/tried", asked))
    def after(granted: ujson.Value, left: ujson.Value, over: Boolean) =
      ujson.Obj("granted" -> granted, "left" -> left, "over" -> over)
    tried() shouldBe ujson.Obj(
      "from" -> after("350.0", atMost("250.0", false), false),
      "to" -> after("450.5", atMost("450.5", false), false)
    )
    tried("amount" -> "300.5")("from") shouldBe after("100.0", atMost("0.0", false), false)
    tried("amount" -> "300.51")("from") shouldBe after("99.99", atMost("-0.01", false), false)
    tried("amount" -> "302")("from") shouldBe after("98.5", atMost("-1.5", false), true)
    of.has(Moves) shouldBe false
    why(of.post("moves/tried", move(of, "amount" -> "much")), 422) should startWith("amount")
    why(of.post("moves/tried", move(of, "to" -> "nowhere")), 409)
    why(of.post("moves/tried", move(of, "version" -> "old")), 412)
  }

  it should "tell nothing left where nothing is known of what was spent" in {
    val of = planned()
    val from = ok(of.post("moves/tried", move(of)))("from")
    (from("granted").str, from("left")) shouldBe ("350.0", Null)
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
      ujson.Obj("key" -> "example-prizes", "moves" -> 1, "pairs" -> 0, "payments" -> 0)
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
    for path <- Vector("expenses/headings", "moves", "moves/tried", "moves/remove") do
      of.put(path, Null).status shouldBe 405
      of.post(path, Null).status shouldBe 400
    of.request(Method.Get, "api/budget/expenses/headings", Null).status shouldBe 405
  }
