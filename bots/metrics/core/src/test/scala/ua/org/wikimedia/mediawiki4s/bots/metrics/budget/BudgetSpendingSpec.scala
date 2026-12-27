package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{LocalDate, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What was moved, spent and left of made-up budgets. */
class BudgetSpendingSpec extends AnyFlatSpec with Matchers:

  import BudgetCheck.*
  import SpentNotCompared.*

  private val Year = 2025
  private val Today = LocalDate.of(2026, 2, 3)

  private def fund(id: String, currency: String, byYear: Boolean): Fund =
    Fund(id, s"Example $id", currency, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 12, 31), byYear)

  private val Main = fund("main", "USD", byYear = true)
  private val Camp = fund("camp", "EUR", byYear = false)

  private def key(of: String): LineKey = LineKey.read(of).getOrElse(fail(s"no key: $of"))

  private def sum(of: String): Option[BigDecimal] = Some(of).filter(_.nonEmpty).map(BigDecimal(_))

  /** A line of the main fund, `path` its key after those that it stands under. */
  private def line(path: String, granted: String, reported: String): Line =
    val keys = path.split('/').toVector.map(key)
    Line(
      fund = Main.id,
      year = Some(Year),
      key = keys.last,
      under = keys.dropRight(1).lastOption,
      number = None,
      name = keys.last.value,
      requested = None,
      granted = sum(granted),
      reported = sum(reported),
      of = LineOf.Nothing,
      activity = None,
      note = None,
      from = Origins(SourceId("typed"), None, None, None)
    )

  private def granted(path: String, sum: String): Line = line(path, sum, "")

  private def budget(lines: Line*): Budget =
    Budget(Vector(Main, Camp), lines.toVector, Vector.empty)

  private def row(day: String, line: String, amount: String): ExpenseRow = ExpenseRow(
    2,
    sum(day.replace("-", "")).map(_ => LocalDate.parse(day)),
    sum(amount),
    Told.NotChosen,
    Told.NotChosen,
    Told.NotChosen,
    line,
    LineCell.Text,
    Told.NotChosen
  )

  private def table(name: String, fund: Option[String], rows: ExpenseRow*): ChosenTable =
    ChosenTable(
      TableOfExpenses(name, fund, Some("USD"), Set.empty, isPlainText = false, rows.toVector),
      isRead = true,
      hasFunds = false
    )

  private def ofMain(rows: ExpenseRow*): ChosenTable = table("a.tsv", Some("main"), rows*)

  private def notRead(name: String, fund: Option[String]): ChosenTable =
    table(name, fund).copy(isRead = false)

  private def move(from: String, to: String, amount: String): Move =
    Move(Today, "main", Some(Year), key(from), key(to), BigDecimal(amount), "Example reason")

  private def spending(of: Budget, tables: ChosenTable*): Spending =
    Spending.of(tables.toVector, of, SpendingFiles.Empty, Today)

  private def view(of: Budget, moves: Vector[Move], tables: ChosenTable*): FundView =
    val spent = Option.when(tables.nonEmpty)(spending(of, tables*))
    BudgetView.of(of, Year, None, Some(moves), spent).find(_.fund == Main) match
      case Some(one) => one
      case None      => fail("no fund")

  private def all(lines: Vector[LineView]): Vector[LineView] =
    lines.flatMap(of => of +: all(of.under))

  private def one(of: FundView, name: String): LineView =
    all(of.lines).find(_.line.key.value == name).getOrElse(fail(s"no $name"))

  /** What was moved and spent, and what is left. */
  private def money(figures: LineFigures): Vector[Option[BigDecimal]] =
    Vector(figures.moved, figures.spent, figures.left)

  private def sums(of: String*): Vector[Option[BigDecimal]] = of.toVector.map(sum)

  private def told(of: FundView): Vector[(BudgetCheck, String, BigDecimal, BigDecimal)] =
    of.checks.map(one => (one.check, one.line.fold("")(_.value), one.sum, one.other))

  "What is left" should "be what was granted and moved, less what was spent" in {
    val of = budget(granted("prizes", "4000"), granted("room", "100"))
    val seen =
      view(of, Vector(move("prizes", "room", "500")), ofMain(row("2025-03-04", "prizes", "1900")))
    money(one(seen, "prizes").figures) shouldBe sums("-500", "1900", "1600")
    money(one(seen, "room").figures) shouldBe sums("500", "0", "600")
    money(seen.total) shouldBe sums("0", "1900", "2200")
    (seen.isSpentAtLeast, seen.until) shouldBe (false, Some(LocalDate.of(2025, 3, 4)))
    one(seen, "prizes").moves shouldBe Vector(move("prizes", "room", "500"))
    one(seen, "room").moves should have size 1
  }

  it should "be of a line with all under it, by the months of what was spent" in {
    val of = budget(
      granted("contests", "1000"),
      granted("contests/prizes", "600"),
      granted("contests/post", "400")
    )
    val seen = view(
      of,
      Vector.empty,
      ofMain(
        row("2025-05-04", "prizes", "100"),
        row("2025-03-04", "prizes", "30.5"),
        row("2025-03-09", "contests", "7"),
        row("2025-03-10", "post", "-2")
      )
    )
    money(one(seen, "contests").figures) shouldBe sums("", "135.5", "864.5")
    one(seen, "contests").months shouldBe Vector(
      YearMonth.of(2025, 3) -> BigDecimal("35.5"),
      YearMonth.of(2025, 5) -> BigDecimal(100)
    )
    one(seen, "post").months shouldBe Vector(YearMonth.of(2025, 3) -> BigDecimal(-2))
  }

  it should "not be known where what was granted, moved or spent is not" in {
    val of = budget(
      granted("contests", ""),
      granted("contests/prizes", "600"),
      granted("contests/post", "")
    )
    val table = ofMain(row("2025-05-04", "prizes", "100"))
    val seen = view(of, Vector.empty, table)
    money(one(seen, "post").figures) shouldBe sums("", "0", "")
    // Only the least that was granted is known.
    money(one(seen, "contests").figures) shouldBe sums("", "100", "")
    money(one(view(of, Vector.empty), "prizes").figures) shouldBe sums("", "", "")
    val unknown = BudgetView.of(of, Year, None, None, Some(spending(of, table)))
    money(one(unknown.head, "prizes").figures) shouldBe sums("", "100", "")
  }

  it should "be told as the most it can be while a payment is not counted" in {
    val of = budget(granted("prizes", "400"))
    val paid = row("2025-05-04", "prizes", "100")
    def atLeast(more: ExpenseRow) = view(of, Vector.empty, ofMain(paid, more)).isSpentAtLeast
    atLeast(row("2025-05-04", "nowhere", "5")) shouldBe true
    atLeast(row("", "prizes", "5")) shouldBe true
    // Money received is no payment, and another year is another budget.
    atLeast(row("2025-05-04", "nowhere", "-5")) shouldBe false
    atLeast(row("2026-01-04", "nowhere", "5")) shouldBe false
  }

  it should "be the same way beside a table that did not read, and never of nothing spent" in {
    val of = budget(granted("prizes", "400"))
    val alone = view(of, Vector.empty, notRead("a.tsv", Some("main")))
    money(one(alone, "prizes").figures) shouldBe sums("", "", "")
    alone.isSpentAtLeast shouldBe true
    val paid = ofMain(row("2025-05-04", "prizes", "100"))
    for lost <- Vector(notRead("b.tsv", Some("main")), notRead("b.tsv", None)) do
      val seen = view(of, Vector.empty, paid, lost)
      money(one(seen, "prizes").figures) shouldBe sums("", "100", "300")
      seen.isSpentAtLeast shouldBe true
    view(of, Vector.empty, paid, notRead("b.tsv", Some("camp"))).isSpentAtLeast shouldBe false
    val anyFund = notRead("b.tsv", Some("camp")).copy(hasFunds = true)
    view(of, Vector.empty, paid, anyFund).isSpentAtLeast shouldBe true
  }

  it should "leave out a table in whose place one stands that did not read" in {
    val of = budget(granted("prizes", "400"))
    val lost = notRead("b.tsv", Some("main"))
    val instead = lost.copy(table = lost.table.copy(replaces = Set("a.tsv")))
    val seen = view(of, Vector.empty, ofMain(row("2025-05-04", "prizes", "100")), instead)
    money(one(seen, "prizes").figures) shouldBe sums("", "", "")
  }

  "A move" should "leave the line above as it is when it is within it" in {
    val of = budget(
      granted("contests", "1000"),
      granted("contests/prizes", "600"),
      granted("contests/post", "400")
    )
    val seen = view(of, Vector(move("prizes", "post", "50")), ofMain())
    money(one(seen, "contests").figures) shouldBe sums("0", "0", "1000")
    money(one(seen, "post").figures) shouldBe sums("50", "0", "450")
    one(seen, "contests").moves shouldBe empty
  }

  it should "be refused where it says nothing, or is between a line and its part" in {
    val of = budget(
      granted("contests", "1000"),
      granted("contests/prizes", "600"),
      granted("contests/prizes/first", "400"),
      granted("room", "1"),
      granted("total", "1001"),
      granted("post", "1").copy(year = Some(2026)),
      granted("tents", "1").copy(fund = "camp", year = None)
    )
    def why(from: String, to: String) = Move.problem(move(from, to, "5"), of)
    why("first", "room") shouldBe None
    for (from, to) <- Vector("first" -> "contests", "contests" -> "first") do
      why(from, to) shouldBe Some(MoveProblem.OnePart)
    why("room", "room") shouldBe Some(MoveProblem.SameLine)
    // Of another year, of another fund, the total, and none at all.
    for other <- Vector("post", "tents", "total", "nowhere") do
      why("room", other) shouldBe Some(MoveProblem.NoLine)
      why(other, "room") shouldBe Some(MoveProblem.NoLine)
    for amount <- Vector("0", "-5") do
      Move.problem(move("first", "room", amount), of) shouldBe Some(MoveProblem.NotAbove)
    Move.problem(move("first", "room", "5").copy(reason = " "), of) shouldBe
      Some(MoveProblem.NoReason)
  }

  "A line over its budget" should "be told, also when only moves make it so" in {
    val of = budget(granted("prizes", "100"), granted("room", "100"))
    val spent = view(of, Vector.empty, ofMain(row("2025-05-04", "prizes", "100.01")))
    told(spent) shouldBe Vector((OverBudget, "prizes", 100, BigDecimal("100.01")))
    (one(spent, "prizes").isOver, one(spent, "room").isOver) shouldBe (true, false)
    told(view(of, Vector.empty, ofMain(row("2025-05-04", "prizes", "100.004")))) shouldBe empty
    val moved = view(of, Vector(move("prizes", "room", "101")))
    told(moved) shouldBe Vector((OverBudget, "prizes", -1, 0))
    one(moved, "prizes").isOver shouldBe true
  }

  it should "be told by the lowest line, and by one above only where that is over by more" in {
    val of = budget(
      granted("contests", "1000"),
      granted("contests/prizes", "600"),
      granted("contests/post", "400"),
      granted("total", "1000")
    )
    def over(rows: ExpenseRow*) =
      told(view(of, Vector.empty, ofMain(rows*))).map((_, line, _, _) => line)
    val first = row("2025-05-04", "prizes", "700")
    over(first) shouldBe Vector("prizes")
    over(first, row("2025-05-04", "post", "390")) shouldBe Vector("prizes")
    over(first, row("2025-05-04", "post", "390"), row("2025-05-04", "contests", "50")) shouldBe
      Vector("prizes", "contests")
  }

  "What was reported" should "be held against what was spent once the year is over" in {
    val of = budget(
      line("prizes", "", "101"),
      line("room", "", "50.99"),
      line("post", "7", ""),
      line("total", "", "151.99")
    )
    val rows = Vector(
      row("2025-05-04", "prizes", "100"),
      row("2025-05-04", "room", "50"),
      row("2025-12-31", "post", "5")
    )
    val seen = view(of, Vector.empty, ofMain(rows*))
    told(seen) shouldBe Vector(
      (SpentDiffers, "prizes", 101, 100),
      (SpentDiffers, "", BigDecimal("151.99"), 155)
    )
    seen.spentNotCompared shouldBe None
    def why(tables: ChosenTable*) =
      val not = view(of, Vector.empty, tables*)
      told(not) shouldBe empty
      not.spentNotCompared
    why(ofMain(rows.dropRight(1)*)) shouldBe Some(NotToTheEnd)
    why(ofMain((rows :+ row("2025-05-04", "nowhere", "1"))*)) shouldBe Some(Unused)
    why(ofMain(rows*), notRead("b.tsv", None)) shouldBe Some(NotRead)
    why(notRead("b.tsv", Some("main"))) shouldBe Some(NotRead)
    // Without a table there is nothing to compare, nor without a sum that was reported.
    why() shouldBe None
    view(budget(granted("prizes", "5")), Vector.empty, ofMain()).spentNotCompared shouldBe None
    SpentNotCompared.values.map(_.id) shouldBe
      Array("year-not-over", "not-read", "unused", "not-to-the-end")
  }

  it should "wait for the last day of the year, or of a fund that ends before" in {
    val of = budget(line("prizes", "", "101"))
    val table = ofMain(row("2025-05-04", "prizes", "100"))
    def on(day: LocalDate, budget: Budget) = BudgetView
      .of(
        budget,
        Year,
        None,
        Some(Vector.empty),
        Some(Spending.of(Vector(table), budget, SpendingFiles.Empty, day))
      )
      .head
      .spentNotCompared
    on(LocalDate.of(2025, 12, 31), of) shouldBe Some(YearNotOver)
    on(LocalDate.of(2026, 1, 1), of) shouldBe Some(NotToTheEnd)
    val short = of.copy(funds = Vector(Main.copy(last = LocalDate.of(2025, 5, 4))))
    on(LocalDate.of(2025, 5, 4), short) shouldBe Some(YearNotOver)
    on(LocalDate.of(2025, 5, 5), short) shouldBe None
  }

  "All that was spent" should "be the local money as it was paid, with the others beside it" in {
    val of = budget(
      granted("prizes", "400"),
      granted("tents", "9").copy(fund = "camp", year = None)
    )
    val files = SpendingFiles.Empty.copy(rates =
      Rates(
        for
          currency <- Vector("USD", "EUR")
          year <- Vector(2025, 2026)
        yield LocalRate(currency, "XXX", RatePeriod.Year(year), BigDecimal(4))
      )
    )
    def in(currency: String, row: ExpenseRow) = row.copy(currency = Told.Is(currency))
    val main = ofMain(
      in("XXX", row("2025-05-04", "prizes", "400")),
      in("USD", row("2025-05-04", "prizes", "30")),
      row("2025-05-04", "prizes", "").copy(inFund = Told.Is(BigDecimal(5))),
      in("XXX", row("2026-01-04", "nowhere", "7"))
    )
    val camp = table(
      "b.tsv",
      Some("camp"),
      in("XXX", row("2025-06-04", "tents", "20.5")),
      in("XXX", row("2026-01-04", "tents", "8"))
    )
    val spent = Spending.of(Vector(main, camp), of, files, Today)
    spent.all(2025, of) shouldBe Some(
      AllSpent(
        Some("XXX"),
        BigDecimal("420.5"),
        2,
        Tally(2, Map("USD" -> BigDecimal(35)), 0),
        isAtLeast = false
      )
    )
    spent.all(2026, of).map(all => (all.sum, all.isAtLeast)) shouldBe Some((BigDecimal(8), true))
    // Without rates the one currency of the tables is the local one.
    spending(of, main).all(2025, of).map(all => (all.currency, all.sum)) shouldBe
      Some((Some("USD"), BigDecimal(30)))
    spending(of, notRead("a.tsv", None)).all(2025, of) shouldBe None
  }

  "The files beside the lines" should "tell every problem, and which lines they name" in {
    val of = budget(granted("prizes", "400"), granted("room", "1"))
    val pair = LinePair("main", Some(Year), "Example fees", key("post"))
    val rates = Rates(Vector(LocalRate("USD", "XXX", RatePeriod.Year(2025), BigDecimal("12.5"))))
    val files = SpendingFiles(rates, Vector(pair), Vector(move("prizes", "room", "5")))
    val texts = Map(
      BudgetFile.LocalRates -> Rates.write(files.rates),
      BudgetFile.LinePairs -> LinePair.write(files.pairs),
      BudgetFile.Moves -> Move.write(files.moves)
    )
    def read(change: String => String) =
      SpendingFiles.of(file => Right(texts.get(file).map(change(_).getBytes(UTF_8))), of)
    read(identity) shouldBe Right(files)
    files.named("main", Some(Year)) shouldBe Set("post", "prizes", "room").map(key)
    files.named("main", None) shouldBe empty
    SpendingFiles.of(_ => Right(None), of) shouldBe Right(SpendingFiles.Empty)
    read(_.replace("main", "gone").replace("12.5", "0")).left.map(_.map(_.file)) shouldBe
      Left(Vector("rates.tsv", "expense-lines.tsv", "moves.tsv"))
  }

  "Rates that a person typed" should "be read by the rules of the file" in {
    def typed(rates: (String, String, String, String)*) =
      Rates.typed(rates.toVector.map(Rates.Typed(_, _, _, _)))
    typed(("USD", "XXX", "2025", "12,5")).map(_.all) shouldBe
      Right(Vector(LocalRate("USD", "XXX", RatePeriod.Year(2025), BigDecimal("12.5"))))
    typed() shouldBe Right(Rates.Empty)
    for wrong <- Vector("0", "-1", "", "much") do
      withClue(wrong) {
        val problems = typed(("USD", "XXX", "2025", "12.5"), ("EUR", "XXX", "2025", wrong))
        problems.left.map(_.map(of => (of.line, of.column))) shouldBe
          Left(Vector((Some(2L), Some("rate"))))
      }
    typed(("", "", "", "")).isLeft shouldBe true
  }

  "A pair" should "take the place of that of the same words in its fund and year" in {
    def pair(written: String, line: String) = LinePair("main", Some(Year), written, key(line))
    val had = Vector(pair("Example fees", "post"), pair("Example room", "room"))
    LinePair.having(had, pair("example  FEES", "prizes")) shouldBe
      Vector(pair("example  FEES", "prizes"), pair("Example room", "room"))
    LinePair.having(had, pair("Other", "room")) should have size 3
    LinePair.without(had, "main", Some(Year), "EXAMPLE fees") shouldBe had.drop(1)
    LinePair.without(had, "main", Some(2026), "Example fees") shouldBe had
  }
