package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{LocalDate, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  ExpenseRow,
  LineCell,
  PaymentAccounts,
  PaymentWords,
  Told
}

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
    Told.NotChosen,
    "",
    PaymentAccounts.Nothing,
    PaymentWords.Nothing
  )

  private def table(name: String, fund: Option[String], rows: ExpenseRow*): ChosenTable =
    ChosenTable(
      TableOfExpenses(
        name,
        fund,
        Some("USD"),
        Set.empty,
        isPlainText = false,
        namesLines = true,
        rows.toVector
      ),
      isRead = true,
      hasFunds = false
    )

  /** A row before every fund, by which a table covers a year from its beginning: money received,
    * whose fund nobody knows.
    */
  private val Before = row("2024-12-31", "", "-1").copy(fund = Told.Is("nobody"))

  /** A table of the main fund that covers all before its last row. */
  private def ofMain(rows: ExpenseRow*): ChosenTable = beginning(rows*)(Before)

  private def beginning(rows: ExpenseRow*)(first: ExpenseRow*): ChosenTable =
    table("a.tsv", Some("main"), first ++ rows*)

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

  private def viewIn(year: Int, of: Budget, tables: ChosenTable*): FundView =
    BudgetView
      .of(of, year, None, Some(Vector.empty), Some(spending(of, tables*)))
      .find(_.fund.id == Main.id)
      .getOrElse(fail("no fund"))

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
    val paid = ofMain(row("2025-05-04", "prizes", "1"))
    val seen = view(of, Vector(move("prizes", "post", "50")), paid)
    money(one(seen, "contests").figures) shouldBe sums("0", "1", "999")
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
    def why(from: String, to: String) = Move.problem(move(from, to, "5"), of, Today)
    why("first", "room") shouldBe None
    for (from, to) <- Vector("first" -> "contests", "contests" -> "first") do
      why(from, to) shouldBe Some(MoveProblem.OnePart)
    why("room", "room") shouldBe Some(MoveProblem.SameLine)
    // Of another year, of another fund, the total, and none at all.
    for other <- Vector("post", "tents", "total", "nowhere") do
      why("room", other) shouldBe Some(MoveProblem.NoLine)
      why(other, "room") shouldBe Some(MoveProblem.NoLine)
    for amount <- Vector("0", "-5") do
      Move.problem(move("first", "room", amount), of, Today) shouldBe Some(MoveProblem.NotAbove)
    Move.problem(move("first", "room", "5").copy(reason = " "), of, Today) shouldBe
      Some(MoveProblem.NoReason)
  }

  it should "be of a day of the fund, until today" in {
    val of = budget(granted("contests", "1000"), granted("room", "1"))
    def why(day: LocalDate) =
      Move.problem(move("contests", "room", "5").copy(date = day, reason = ""), of, Today)
    why(Today) shouldBe Some(MoveProblem.NoReason)
    why(LocalDate.of(2025, 1, 1)) shouldBe Some(MoveProblem.NoReason)
    why(LocalDate.of(2024, 12, 31)) shouldBe Some(MoveProblem.OutsideFund)
    why(Today.plusDays(1)) shouldBe Some(MoveProblem.InFuture)
    why(LocalDate.of(2027, 1, 1)) shouldBe Some(MoveProblem.OutsideFund)
  }

  "A line over its budget" should "be told, also when only moves make it so" in {
    val of = budget(granted("prizes", "100"), granted("room", "100"))
    val spent = view(of, Vector.empty, ofMain(row("2025-05-04", "prizes", "101")))
    told(spent) shouldBe Vector((OverBudget, "prizes", 100, 101))
    (one(spent, "prizes").isOver, one(spent, "room").isOver) shouldBe (true, false)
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

  it should "be so from a difference of 1 on, below which it is of rounding" in {
    val of = budget(
      granted("contests", "200"),
      granted("contests/prizes", "100"),
      granted("contests/post", "100"),
      granted("total", "200")
    )
    val near = view(of, Vector.empty, ofMain(row("2025-05-04", "prizes", "100.99")))
    told(near) shouldBe empty
    one(near, "prizes").isOver shouldBe false
    val moved = view(of, Vector(move("prizes", "post", "100.99")))
    (told(moved), one(moved, "prizes").isOver) shouldBe (Vector.empty, false)
    // Two that are over by rounding make one above them that is over by more.
    val both = view(
      of,
      Vector.empty,
      ofMain(row("2025-05-04", "prizes", "100.6"), row("2025-05-04", "post", "100.6"))
    )
    told(both) shouldBe Vector((OverBudget, "contests", 200, BigDecimal("201.2")))
    def above(more: String) = told(
      view(
        of,
        Vector.empty,
        ofMain(
          row("2025-05-04", "prizes", "150"),
          row("2025-05-04", "post", "100"),
          row("2025-05-04", "contests", more)
        )
      )
    ).map((_, line, _, _) => line)
    above("0.99") shouldBe Vector("prizes")
    above("1") shouldBe Vector("prizes", "contests")
  }

  it should "not be told while only the least that was granted is known" in {
    val of = budget(
      granted("contests", ""),
      granted("contests/prizes", "100"),
      granted("contests/post", ""),
      granted("room", "1")
    )
    val seen = view(of, Vector(move("contests", "room", "150")))
    told(seen) shouldBe empty
    one(seen, "contests").isOver shouldBe false
  }

  "A year without a payment" should "have nothing known of it, whatever another year has" in {
    val of = budget(
      line("prizes", "400", "390"),
      line("room", "100", "95"),
      line("prizes", "500", "7").copy(year = Some(2026))
    )
    def isUnknown(seen: FundView) =
      money(one(seen, "prizes").figures) shouldBe sums("", "", "")
      money(seen.total) shouldBe sums("", "", "")
      (told(seen), seen.until) shouldBe (Vector.empty, None)
      seen.spentNotCompared.map(_.id)
    val later = ofMain(row("2026-01-04", "prizes", "5"))
    isUnknown(viewIn(2025, of, later)) shouldBe Some("no-rows")
    spending(of, later).all(2025, of) shouldBe None
    viewIn(2026, of, later).until shouldBe Some(LocalDate.of(2026, 1, 4))
    val before = ofMain(row("2025-12-04", "prizes", "390"))
    isUnknown(viewIn(2026, of, before)) shouldBe Some("year-not-over")
    spending(of, before).all(2026, of) shouldBe None
    // A table of any fund that has nothing of this one, and one that is empty.
    val anyFund = table("a.tsv", None).copy(hasFunds = true)
    for none <- Vector(anyFund, ofMain()) do
      isUnknown(viewIn(2025, of, none)) shouldBe Some("no-rows")
    viewIn(2025, of, table("b.tsv", Some("camp"))).spentNotCompared shouldBe None
  }

  "A payment whose fund is not known" should "make every fund of its day uncertain" in {
    val of = budget(line("prizes", "400", "100"))
    val paid = row("2025-12-04", "prizes", "100")
    def why(day: String, amount: String, change: ExpenseRow => ExpenseRow) =
      val lost = change(row(day, "prizes", amount).copy(fund = Told.Is("nobody")))
      val seen = viewIn(2025, of, ofMain(paid, lost).copy(hasFunds = true))
      one(seen, "prizes").figures.left shouldBe sum("300")
      (seen.isSpentAtLeast, seen.spentNotCompared)
    why("2025-05-04", "50", identity) shouldBe (true, Some(Unused))
    why("", "50", identity) shouldBe (true, Some(Unused))
    why("2026-01-04", "50", _.copy(year = Told.Is(2025))) shouldBe (true, Some(Unused))
    // Of another year, of a day before the fund, and money received.
    why("2026-01-04", "50", identity) shouldBe (false, None)
    why("2025-12-04", "50", _.copy(year = Told.Is(2026))) shouldBe (false, None)
    why("2024-12-04", "50", identity) shouldBe (false, None)
    why("2025-05-04", "-50", identity) shouldBe (false, None)
  }

  /** A bank's statement, chosen for the main fund. */
  private def statement(rows: ExpenseRow*): ChosenTable =
    val of = table("bank.csv", Some("main"), rows*)
    of.copy(table = of.table.copy(namesLines = false))

  private def inEuro(day: String, line: String, amount: String): ExpenseRow =
    row(day, line, amount).copy(currency = Told.Is("EUR"))

  private def paid(day: String, amount: String): PaymentId =
    PaymentId.of(LocalDate.parse(day), Money(BigDecimal(amount), "EUR"), "")

  /** What is told of both funds in 2025, the camp's first, with payments of the statement put on
    * the lines of these funds.
    */
  private def both(put: (PaymentId, LineAt)*)(tables: ChosenTable*): Vector[FundView] =
    val of = budget(
      granted("prizes", "400"),
      line("tents", "90", "80").copy(fund = "camp", year = None)
    )
    val files = SpendingFiles.Empty.copy(
      choices = put.toVector.map((payment, line) =>
        PaymentChoice(
          NumberedPayment(payment, Nth.Only),
          Vector(PaymentPart(PutOn.Line(line), None, payment.amount))
        )
      )
    )
    BudgetView
      .of(of, Year, None, Some(Vector.empty), Some(Spending.of(tables.toVector, of, files, Today)))
      .sortBy(_.fund.id)

  private val Tents = LineAt("camp", None, key("tents"))
  private val Prizes = LineAt("main", Some(Year), key("prizes"))
  private val OfCamp = table("camp.tsv", Some("camp"), inEuro("2025-01-02", "tents", "5"))

  private def spentOf(views: Vector[FundView]): Vector[(Option[BigDecimal], Boolean)] =
    views.map(view => (view.total.spent, view.isSpentAtLeast))

  "A bank's statement" should "make every fund uncertain on which its payments may be" in {
    val put = paid("2025-01-10", "10") -> Tents
    val placed = inEuro("2025-01-10", "", "10")
    spentOf(both(put)(statement(placed), OfCamp)) shouldBe
      Vector((sum("15"), false), (sum("0"), false))
    // Its other payments may be of the camp too, on whose line nobody has put them.
    val open = inEuro("2025-03-10", "", "7")
    val seen = both(put)(statement(placed, open), OfCamp)
    spentOf(seen) shouldBe Vector((sum("15"), true), (sum("0"), true))
    seen.map(_.since) shouldBe Vector(
      Some(LocalDate.of(2025, 1, 2)),
      Some(LocalDate.of(2025, 1, 10))
    )
    // One that did not read may have payments of any fund.
    val lost = statement().copy(isRead = false)
    spentOf(both(put)(lost, OfCamp)) shouldBe Vector((sum("5"), true), (None, true))
  }

  it should "leave alone a fund that none of its payments can be of" in {
    def camp(open: ExpenseRow) = both()(statement(open), OfCamp).map(_.isSpentAtLeast)
    camp(inEuro("2024-12-30", "", "7")) shouldBe Vector(false, false)
    camp(inEuro("2025-01-10", "", "-7")) shouldBe Vector(false, false)
    // The row itself tells its fund.
    camp(inEuro("2025-01-10", "", "7").copy(fund = Told.Is("main"))) shouldBe Vector(false, true)
    // An empty cell of a table that names lines is of the table's fund.
    both()(table("a.tsv", Some("main"), inEuro("2025-01-10", "", "7")), OfCamp)
      .map(_.isSpentAtLeast) shouldBe Vector(false, true)
  }

  it should "not tell the days of a fund that has a table of its own" in {
    def day(month: Int, of: Int) = Some(LocalDate.of(2025, month, of))
    def camp(views: Vector[FundView]) =
      views.headOption.map(of => (of.since, of.until, of.beginLate, of.isSpentAtLeast))
    val ofMain = paid("2025-01-10", "10") -> Prizes
    val ofJune = table("camp.tsv", Some("camp"), inEuro("2025-06-02", "tents", "5"))
    camp(both(ofMain)(statement(inEuro("2025-01-10", "", "10")), ofJune)) shouldBe
      Some((day(6, 2), day(6, 2), true, true))
    // Nor its last day, though a payment of the statement is on its line.
    val inDecember = paid("2025-12-20", "10") -> Tents
    val year = statement(inEuro("2025-01-10", "", "-1"), inEuro("2025-12-20", "", "10"))
    val seen = both(inDecember)(year, OfCamp)
    camp(seen) shouldBe Some((day(1, 2), day(1, 2), false, false))
    seen.headOption.flatMap(_.total.spent) shouldBe sum("15")
    // Without such a table the statement tells them, late as it may begin.
    camp(both(inDecember)(year)) shouldBe Some((day(1, 10), day(12, 20), false, false))
    val late = statement(inEuro("2025-06-20", "", "10"))
    camp(both(paid("2025-06-20", "10") -> Tents)(late)) shouldBe
      Some((day(6, 20), day(6, 20), true, true))
    // One whose rows all are of days before the fund tells nothing of it.
    val before = table("camp.tsv", Some("camp"), inEuro("2024-06-02", "tents", "5"))
    camp(both(paid("2025-06-20", "10") -> Tents)(late, before)).map((since, _, isLate, _) =>
      (since, isLate)
    ) shouldBe Some((day(6, 20), true))
  }

  it should "tell a year in which a fund had no table of its own yet" in {
    val club = fund("club", "USD", byYear = true)
    val room = granted("room", "90").copy(fund = club.id)
    val of = Budget(
      Vector(Main, club),
      Vector(granted("prizes", "400"), room.copy(reported = sum("20"))),
      Vector.empty
    )
    val autumn = LocalDate.of(2026, 9, 1)
    val days = Vector("2025-01-10", "2025-12-20")
    val files = SpendingFiles.Empty.copy(choices =
      days.map(day =>
        PaymentChoice(
          NumberedPayment(
            PaymentId.of(LocalDate.parse(day), Money(BigDecimal(10), "USD"), ""),
            Nth.Only
          ),
          Vector(
            PaymentPart(PutOn.Line(LineAt(club.id, Some(Year), room.key)), None, BigDecimal(10))
          )
        )
      )
    )
    val later = table("club.tsv", Some(club.id), row("2026-03-02", "room", "5"))
    val year = statement(days.map(row(_, "", "10"))*)
    def spending(tables: ChosenTable*) = Spending.of(tables.toVector, of, files, autumn)
    val seen = BudgetView
      .of(of, Year, None, Some(Vector.empty), Some(spending(year, later)))
      .find(_.fund == club)
    seen.map(view => (view.since, view.until, view.beginLate, view.isSpentAtLeast)) shouldBe Some(
      (Some(LocalDate.of(2025, 1, 10)), Some(LocalDate.of(2025, 12, 20)), false, false)
    )
    seen.flatMap(_.spentNotCompared) shouldBe None
    spending(year, later).all(Year, of).map(_.isAtLeast) shouldBe Some(false)
    // Where no statement tells of the year, its own table still tells that it lacks the year.
    val ofOther = ofMain(row("2025-05-04", "prizes", "10"), row("2025-12-04", "prizes", "11"))
    spending(ofOther, later).all(Year, of).map(_.isAtLeast) shouldBe Some(true)
    // Without any table the fund, which has a line in the year, is named as missing in the sum.
    spending(ofOther).all(Year, of).map(all => (all.missing, all.isAtLeast)) shouldBe
      Some((Vector(club.id), true))
    // Nor is the year whole by a statement that has nothing of the fund: both of its own tables,
    // one with a payment of that budget year and one without, tell that its months are missing.
    val ofYear = row("2026-01-20", "room", "5").copy(year = Told.Is(Year))
    val onMain = files.copy(choices =
      files.choices.map(one => one.copy(parts = one.parts.map(_.copy(on = PutOn.Line(Prizes)))))
    )
    for (own, since, why) <- Vector(
        (ofYear, Some(LocalDate.of(2026, 1, 20)), NotFromTheStart),
        (row("2026-03-02", "room", "5"), None, NoRows)
      )
    do
      val missing =
        Spending.of(Vector(year, table("club.tsv", Some(club.id), own)), of, onMain, autumn)
      val told =
        BudgetView.of(of, Year, None, Some(Vector.empty), Some(missing)).find(_.fund == club)
      told.map(view => (view.since, view.beginLate, view.isSpentAtLeast)) shouldBe
        Some((since, since.isDefined, since.isDefined))
      told.flatMap(_.spentNotCompared) shouldBe Some(why)
      missing.all(Year, of).map(_.isAtLeast) shouldBe Some(true)
  }

  "A choice without its payment" should "make its fund uncertain while a table did not read" in {
    val put = paid("2025-01-10", "10") -> Tents
    val lost = notRead("a.tsv", Some("main"))
    spentOf(both(put)(lost, OfCamp)) shouldBe Vector((sum("5"), true), (None, true))
    // Of another fund, or with all tables read, it tells nothing of this one.
    spentOf(both(paid("2025-01-10", "10") -> Prizes)(lost, OfCamp)) shouldBe
      Vector((sum("5"), false), (None, true))
    spentOf(both(put)(OfCamp)) shouldBe Vector((sum("5"), false), (None, false))
  }

  "A fund with a payment in another's table alone" should "not be compared before it is over" in {
    val put = paid("2025-01-10", "10") -> Tents
    val read = table("a.tsv", Some("main"), inEuro("2025-01-10", "", "10"))
    for other <- Vector(read, notRead("a.tsv", Some("main"))) do
      both(put)(other).map(_.spentNotCompared) shouldBe Vector(Some(YearNotOver), None)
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
      Array(
        "year-not-over",
        "not-read",
        "unused",
        "no-rows",
        "not-from-the-start",
        "not-to-the-end"
      )
  }

  it should "wait for the last month of the year, or of a fund that ends before" in {
    val of = budget(line("prizes", "", "101"))
    def on(day: LocalDate, budget: Budget, paid: String*) = BudgetView
      .of(
        budget,
        Year,
        None,
        Some(Vector.empty),
        Some(
          Spending.of(
            Vector(ofMain(paid.map(row(_, "prizes", "100"))*)),
            budget,
            SpendingFiles.Empty,
            day
          )
        )
      )
      .head
      .spentNotCompared
    on(LocalDate.of(2025, 12, 31), of, "2025-12-04") shouldBe Some(YearNotOver)
    on(Today, of, "2025-12-01") shouldBe None
    on(Today, of, "2025-11-30") shouldBe Some(NotToTheEnd)
    // What was paid in another year tells nothing of this one.
    on(Today, of, "2025-11-30", "2026-01-04") shouldBe Some(NotToTheEnd)
    val short = of.copy(funds = Vector(Main.copy(last = LocalDate.of(2025, 5, 20))))
    on(LocalDate.of(2025, 5, 20), short, "2025-05-01") shouldBe Some(YearNotOver)
    on(LocalDate.of(2025, 5, 21), short, "2025-05-01") shouldBe None
    on(LocalDate.of(2025, 5, 21), short, "2025-04-30") shouldBe Some(NotToTheEnd)
  }

  "A table that begins late" should "tell only the least that was spent before" in {
    val of = budget(
      line("prizes", "500", "9"),
      line("prizes", "500", "9").copy(year = Some(2026))
    )
    val late = table(
      "a.tsv",
      Some("main"),
      row("2025-12-30", "prizes", "3"),
      row("2026-01-20", "prizes", "4")
    )
    val before = viewIn(2025, of, late)
    money(one(before, "prizes").figures) shouldBe sums("", "3", "497")
    (before.beginLate, before.isSpentAtLeast) shouldBe (true, true)
    before.since shouldBe Some(LocalDate.of(2025, 12, 30))
    (told(before), before.spentNotCompared) shouldBe (Vector.empty, Some(NotFromTheStart))
    spending(of, late).all(2025, of).map(_.isAtLeast) shouldBe Some(true)
    val year = viewIn(2026, of, late)
    (year.beginLate, year.isSpentAtLeast) shouldBe (false, false)
    year.since shouldBe Some(LocalDate.of(2026, 1, 1))
    spending(of, late).all(2026, of).map(_.isAtLeast) shouldBe Some(false)
    // A payment of 2025 that was made in 2026 tells nothing of the days of 2025.
    val told2025 = row("2026-01-20", "prizes", "4").copy(year = Told.Is(2025))
    viewIn(2025, of, table("a.tsv", Some("main"), told2025)).spentNotCompared shouldBe
      Some(NotFromTheStart)
  }

  it should "be one whose first row is late, of whatever fund that is" in {
    val of = budget(line("prizes", "500", "9"))
    val paid = Vector(row("2025-03-04", "prizes", "3"), row("2025-12-04", "prizes", "6"))
    def seen(first: ExpenseRow*) =
      val view = viewIn(2025, of, beginning(paid*)(first*).copy(hasFunds = true))
      (view.beginLate, view.since.map(_.toString), view.spentNotCompared)
    seen() shouldBe (true, Some("2025-03-04"), Some(NotFromTheStart))
    val camp = row("2025-01-31", "tents", "-5").copy(fund = Told.Is("camp"))
    seen(camp) shouldBe (false, Some("2025-01-31"), None)
    seen(camp.copy(fund = Told.Is("nobody"))) shouldBe (false, Some("2025-01-31"), None)
    seen(camp.copy(date = Some(LocalDate.of(2025, 2, 1)))) shouldBe
      (true, Some("2025-02-01"), Some(NotFromTheStart))
    // A row without a day tells nothing of the days.
    seen(camp.copy(date = None)) shouldBe (true, Some("2025-03-04"), Some(NotFromTheStart))
  }

  it should "not be so beside another table that covers the beginning" in {
    val of = budget(line("prizes", "500", "9"))
    def half(name: String, fund: String, first: String, last: String) =
      table(name, Some(fund), row(first, "prizes", "1"), row(last, "prizes", "2"))
    val second = half("b.tsv", "main", "2025-07-01", "2025-12-04")
    def seen(tables: ChosenTable*) =
      val view = viewIn(2025, of, tables*)
      (view.beginLate, view.spentNotCompared)
    seen(second) shouldBe (true, Some(NotFromTheStart))
    seen(half("a.tsv", "main", "2025-01-04", "2025-06-30"), second) shouldBe (false, None)
    // One of another fund, and one that ended before the year.
    seen(half("a.tsv", "camp", "2025-01-04", "2025-06-30"), second) shouldBe
      (true, Some(NotFromTheStart))
    seen(half("a.tsv", "main", "2024-01-04", "2024-12-31"), second) shouldBe
      (true, Some(NotFromTheStart))
  }

  it should "be held against the first day of a fund that begins within the year" in {
    val of = budget(line("prizes", "500", "9"))
      .copy(funds = Vector(Main.copy(first = LocalDate.of(2025, 7, 10))))
    def seen(first: String) =
      val rows = Vector(row(first, "prizes", "4"), row("2025-12-04", "prizes", "5"))
      val tables = table("a.tsv", Some("main"), rows*)
      val view = viewIn(2025, of, tables)
      (view.beginLate, view.spentNotCompared, spending(of, tables).all(2025, of).map(_.isAtLeast))
    seen("2025-07-31") shouldBe (false, None, Some(false))
    seen("2025-08-01") shouldBe (true, Some(NotFromTheStart), Some(true))
  }

  it should "be held against the first day of a fund that is not looked at by year" in {
    val of = budget(granted("tents", "9").copy(fund = "camp", year = None))
    def inEuro(day: String) = row(day, "tents", "5").copy(currency = Told.Is("EUR"))
    val paid = table("a.tsv", Some("camp"), inEuro("2025-06-04"), inEuro("2026-01-04"))
    val seen = BudgetView
      .of(of, 2026, None, Some(Vector.empty), Some(spending(of, paid)))
      .find(_.fund == Camp)
    seen.map(view => (view.beginLate, view.isSpentAtLeast)) shouldBe Some((true, true))
    // All that was spent is of the one year.
    def isAtLeast(year: Int) = spending(of, paid).all(year, of).map(_.isAtLeast)
    (isAtLeast(2025), isAtLeast(2026)) shouldBe (Some(true), Some(false))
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
      Before,
      in("XXX", row("2025-06-04", "tents", "20.5")),
      in("XXX", row("2026-01-04", "tents", "8"))
    )
    val spent = Spending.of(Vector(main, camp), of, files, Today)
    spent.all(2025, of) shouldBe Some(
      AllSpent(
        Some("XXX"),
        sum("420.5"),
        2,
        Tally(2, Map("USD" -> BigDecimal(35)), 0),
        Vector.empty,
        isAtLeast = false
      )
    )
    spent.all(2026, of).map(all => (all.sum, all.isAtLeast)) shouldBe Some((sum("8"), true))
    // Without rates the one currency of the tables is the local one. Of the camp, which has a
    // line, no table tells anything now.
    spending(of, main).all(2025, of) shouldBe Some(
      AllSpent(
        Some("USD"),
        sum("30"),
        1,
        Tally(2, Map("USD" -> BigDecimal(5), "XXX" -> BigDecimal(400)), 0),
        Vector("camp"),
        isAtLeast = true
      )
    )
    spending(of, notRead("a.tsv", None)).all(2025, of) shouldBe None
  }

  "The files beside the lines" should "tell every problem, and which lines they name" in {
    val of = budget(granted("prizes", "400"), granted("room", "1"))
    val pair = LinePair("main", Some(Year), "Example fees", key("post"))
    val rates = Rates(Vector(LocalRate("USD", "XXX", RatePeriod.Year(2025), BigDecimal("12.5"))))
    val prizes = Category(CategoryKey.of("Prizes", Set.empty), "Example prizes")
    val chosen = PaymentChoice(
      NumberedPayment(PaymentId.of(Today, Money(BigDecimal(-5), "XXX"), "12"), Nth(2, 3)),
      Vector(
        PaymentPart(
          PutOn.Line(LineAt("main", Some(Year), key("gifts"))),
          Some(prizes.key),
          BigDecimal(-3)
        ),
        PaymentPart(PutOn.NoGrant, None, BigDecimal(-2))
      )
    )
    val files = SpendingFiles(
      rates,
      Vector(pair),
      Vector(move("prizes", "room", "5")),
      Vector(chosen),
      Some(Vector(prizes))
    )
    val texts = Map(
      BudgetFile.LocalRates -> Rates.write(files.rates),
      BudgetFile.LinePairs -> LinePair.write(files.pairs),
      BudgetFile.Moves -> Move.write(files.moves),
      BudgetFile.Payments -> PaymentChoice.write(files.choices),
      BudgetFile.Categories -> "key\tname\nprizes\tExample prizes\n"
    )
    def read(change: String => String) =
      SpendingFiles.of(file => Right(texts.get(file).map(change(_).getBytes(UTF_8))), of)
    read(identity) shouldBe Right(files)
    files.named("main", Some(Year)) shouldBe Set("post", "prizes", "room", "gifts").map(key)
    files.named("main", None) shouldBe empty
    SpendingFiles.of(_ => Right(None), of) shouldBe Right(SpendingFiles.Empty)
    read(_.replace("main", "gone").replace("12.5", "0").replace("prizes\tEx", "\tEx")).left
      .map(_.map(_.file)) shouldBe
      Left(Vector("rates.tsv", "expense-lines.tsv", "moves.tsv", "payments.tsv", "categories.tsv"))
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

  it should "not be lost where a rate is only blanks" in {
    Rates.typed(Vector(Rates.Typed(" ", " ", "\t", " "))).isLeft shouldBe true
  }

  "A number of a file" should "have an end" in {
    val most = "9" * 20
    val long = s"${most}9"
    def rate(of: String) = Rates.typed(Vector(Rates.Typed("USD", "XXX", "2025", of))).isRight
    (rate(most), rate(long), rate(s"0.$most"), rate(s"0.$long")) shouldBe
      (true, false, true, false)
    val of = budget(granted("prizes", "400"), granted("room", "1"))
    def moved(amount: String) = Move
      .read(
        Move
          .write(Vector(move("prizes", "room", "777")))
          .replace("777", amount)
          .getBytes(UTF_8),
        of
      )
      .left
      .map(_.map(of => (of.line, of.column)))
      .map(_.map(_.amount))
    moved("50.25") shouldBe Right(Vector(BigDecimal("50.25")))
    moved("50.500") shouldBe Right(Vector(BigDecimal("50.5")))
    for wrong <- Vector("1.125", long, "1e999999999", "1e-999999999", "0") do
      withClue(wrong)(moved(wrong) shouldBe Left(Vector((Some(2L), Some("amount")))))
    // The cells of a table, also with marks of thousands.
    for text <- Vector(long, s"1,${"234," * 9}567.5", s"0.$long", "9" * 100000) do
      CellAmount.read(text, None) shouldBe None
    CellAmount.read("1,234,567.5", None) shouldBe Some(BigDecimal("1234567.5"))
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
