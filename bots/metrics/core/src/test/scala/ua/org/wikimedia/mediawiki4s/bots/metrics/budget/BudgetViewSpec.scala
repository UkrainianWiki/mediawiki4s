package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form.{ReadFund, ReadLine}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.PublishedMoney

/** The sums of made-up budgets, and what does not add up in them. */
class BudgetViewSpec extends AnyFlatSpec with Matchers:

  import BudgetCheck.*
  import Fills.*

  private val Year = 2026

  private def fund(id: String, currency: String, first: Int, last: Int, byYear: Boolean): Fund =
    Fund(id, s"Example $id", currency, LocalDate.of(first, 3, 1), LocalDate.of(last, 2, 1), byYear)

  private val Main = fund("main", "USD", 2025, 2027, byYear = true)
  private val Camp = fund("camp", "EUR", 2025, 2026, byYear = false)

  private val Typed = SourceId("typed")

  private def key(of: String): LineKey = LineKey.read(of).getOrElse(fail(s"no key: $of"))

  private def sum(of: String): Option[BigDecimal] = Some(of).filter(_.nonEmpty).map(BigDecimal(_))

  /** A line of the main fund in 2026, `path` its key after those that it stands under; a sum that
    * is not known is empty.
    */
  private def line(path: String, requested: String, granted: String, reported: String): Line =
    val keys = path.split('/').toVector.map(key)
    Line(
      fund = Main.id,
      year = Some(Year),
      key = keys.last,
      under = keys.dropRight(1).lastOption,
      number = None,
      name = s"Example ${keys.last.value}",
      requested = sum(requested),
      granted = sum(granted),
      reported = sum(reported),
      of = LineOf.Nothing,
      activity = None,
      note = None,
      from = Origins(Typed, None, None, None)
    )

  private def granted(path: String, sum: String): Line = line(path, "", sum, "")
  private def reported(path: String, sum: String): Line = line(path, "", "", sum)

  private def views(funds: Vector[Fund], lines: Line*): Vector[FundView] =
    BudgetView.of(Budget(funds, lines.toVector, Vector.empty), Year, None)

  private def view(lines: Line*): FundView = views(Vector(Main), lines*) match
    case Vector(one) => one
    case all         => fail(s"${all.size.toString} funds")

  private def all(lines: Vector[LineView]): Vector[LineView] =
    lines.flatMap(of => of +: all(of.under))

  private def one(of: FundView, name: String): LineView =
    all(of.lines).find(_.line.key.value == name).getOrElse(fail(s"no $name"))

  /** What a check says, without the fund and the year. */
  private def told(of: FundView): Vector[(BudgetCheck, String, Fills, BigDecimal, BigDecimal)] =
    of.checks.map(one => (one.check, one.line.fold("")(_.value), one.column, one.sum, one.other))

  "A sum" should "come from its own source, or from those of the parts that it is made of" in {
    def from(path: String, sum: String, source: String) =
      val of = granted(path, sum)
      of.copy(from = of.from.copy(granted = Some(SourceId(source))))
    val parts = Vector(
      line("contests", "", "", ""),
      from("contests/prizes", "300", "plan"),
      from("contests/postage", "90", "public"),
      line("contests/room", "", "", ""),
      from("travel", "5", "plan")
    )
    val summed = view(parts*)
    one(summed, "prizes").sources(Granted) shouldBe Vector(SourceId("plan"))
    one(summed, "contests").sources(Granted) shouldBe
      Vector(SourceId("plan"), SourceId("public"))
    one(summed, "room").sources(Granted) shouldBe empty
    summed.sources(Granted) shouldBe Vector(SourceId("plan"), SourceId("public"))
    summed.own shouldBe None
    val total = from("total", "395", "typed")
    val whole = view((parts :+ total)*)
    whole.sources(Granted) shouldBe Vector(SourceId("typed"))
    whole.own shouldBe Some(total)
  }

  "A line" should "show its own sum, which is held against its parts" in {
    val whole = view(
      line("contests", "500", "400", ""),
      line("contests/prizes", "300", "300", ""),
      line("contests/postage", "200", "90", "")
    )
    one(whole, "contests").figures shouldBe
      LineFigures(sum("500"), sum("400"), None, None, None, None)
    one(whole, "contests").atLeast shouldBe empty
    told(whole) shouldBe Vector((PartsDiffer, "contests", Granted, 400, 390))
    whole.checks.map(of => (of.fund, of.year)) shouldBe Vector(("main", Some(Year)))
  }

  it should "have the sum of its parts where it has none" in {
    val whole = view(
      granted("contests", ""),
      granted("contests/prizes", ""),
      granted("contests/prizes/first", "20.50"),
      granted("contests/prizes/second", "10"),
      granted("contests/postage", "0")
    )
    one(whole, "prizes").figures.granted shouldBe sum("30.5")
    one(whole, "contests").figures.granted shouldBe sum("30.5")
    one(whole, "contests").figures.requested shouldBe None
    whole.total.granted shouldBe sum("30.5")
    all(whole.lines).flatMap(_.atLeast) shouldBe empty
    whole.atLeast shouldBe empty
    whole.checks shouldBe empty
  }

  it should "be told as at least its sum where that of a part is not known" in {
    val whole = view(
      granted("contests", ""),
      granted("contests/prizes", ""),
      granted("contests/prizes/first", "20"),
      granted("contests/prizes/second", ""),
      granted("contests/postage", "5"),
      granted("lessons", "7")
    )
    one(whole, "second").figures.granted shouldBe None
    one(whole, "second").atLeast shouldBe empty
    one(whole, "prizes").atLeast shouldBe Set(Granted)
    one(whole, "contests").figures.granted shouldBe sum("25")
    one(whole, "contests").atLeast shouldBe Set(Granted)
    one(whole, "lessons").atLeast shouldBe empty
    (whole.total.granted, whole.atLeast) shouldBe (sum("32"), Set(Granted))
  }

  it should "not be known where no part is" in {
    val whole = view(granted("contests", ""), granted("contests/prizes", ""))
    one(whole, "contests").figures shouldBe LineFigures(None, None, None, None, None, None)
    one(whole, "contests").atLeast shouldBe empty
    whole.total shouldBe LineFigures(None, None, None, None, None, None)
    whole.atLeast shouldBe empty
  }

  it should "not be held against parts of which one is not known, unless they are more" in {
    def contests(own: String) = view(
      reported("contests", own),
      reported("contests/prizes", "390"),
      line("contests/postage", "100", "", "")
    )
    for own <- Vector("390", "400") do
      withClue(own) {
        contests(own).checks shouldBe empty
        // Of what was asked for only the postage is known.
        one(contests(own), "contests").atLeast shouldBe Set(Requested)
      }
    val over = contests("380")
    told(over) shouldBe Vector((PartsDiffer, "contests", Reported, 380, 390))
    over.checks.map(_.isAtLeast) shouldBe Vector(true)
  }

  it should "be held both ways against parts beside an empty heading, which may have nothing" in {
    def contests(prizes: String, more: Line*) = view(
      (Vector(granted("contests", "400"), granted("contests/prizes", prizes)) ++ more)*
    )
    val heading = granted("contests/others", "")
    val within = granted("contests/others/more", "")
    for more <- Vector(Vector(heading), Vector(heading, within)) do
      for sum <- Vector("390", "410") do
        val found = contests(sum, more*)
        told(found) shouldBe Vector((PartsDiffer, "contests", Granted, 400, BigDecimal(sum)))
        found.checks.map(_.isAtLeast) shouldBe Vector(true)
      contests("400", more*).checks shouldBe empty
    // One that only the plan has may be the rest, beside an empty heading or under it.
    val planned = line("contests/room", "10", "", "")
    contests("390", heading, planned).checks shouldBe empty
    contests("390", heading, line("contests/others/room", "10", "", "")).checks shouldBe empty
    contests("390", line("contests/others", "10", "", ""), within).checks shouldBe empty
    told(contests("410", heading, planned)) should have size 1
  }

  it should "be held against its lines through the headings between them" in {
    val whole = view(
      reported("contests", "100"),
      reported("contests/gaps", ""),
      reported("contests/gaps/prizes", "60"),
      reported("contests/reach", ""),
      reported("contests/reach/room", "30")
    )
    told(whole) shouldBe Vector((PartsDiffer, "contests", Reported, 100, 90))
    one(whole, "gaps").figures.reported shouldBe sum("60")
  }

  it should "be told once, by the line whose own sum is wrong" in {
    val whole = view(
      granted("contests", "100"),
      granted("contests/gaps", "100"),
      granted("contests/gaps/prizes", "60")
    )
    told(whole) shouldBe Vector((PartsDiffer, "gaps", Granted, 100, 60))
  }

  it should "stand once in every sum when it is of two programmes" in {
    val shared =
      granted("prizes", "40").copy(of = LineOf.Programmes(Vector("contests", "lessons")))
    val whole = view(shared, granted("room", "2"))
    all(whole.lines).map(_.line.key.value) shouldBe Vector("prizes", "room")
    whole.total.granted shouldBe sum("42")
  }

  it should "differ by one of the currency before it is told, as workbooks round" in {
    def prizes(sum: String) = view(granted("contests", "100"), granted("contests/prizes", sum))
    for sum <- Vector("99.01", "100.99", "100.00") do
      withClue(sum)(prizes(sum).checks shouldBe empty)
    for sum <- Vector("99", "101") do
      withClue(sum)(
        told(prizes(sum)).map((check, _, _, _, _) => check) shouldBe Vector(PartsDiffer)
      )
  }

  "The total" should "be the workbook's own, held against the lines" in {
    val whole = view(
      granted("contests", "100"),
      granted("contests/prizes", "100"),
      granted("lessons", "60"),
      granted("total", "161")
    )
    all(whole.lines).map(_.line.key.value) should not contain "total"
    whole.total.granted shouldBe sum("161")
    told(whole) shouldBe Vector((TotalDiffers, "", Granted, 161, 160))
  }

  it should "be held against the lines beside an empty heading" in {
    val whole = view(
      granted("contests", "100"),
      granted("lessons", "60"),
      granted("others", ""),
      granted("total", "161")
    )
    told(whole) shouldBe Vector((TotalDiffers, "", Granted, 161, 160))
    whole.checks.map(_.isAtLeast) shouldBe Vector(true)
  }

  it should "be of the lines for a sum that the workbook has not" in {
    val whole = view(line("contests", "80", "100", ""), line("total", "", "100", ""))
    whole.total shouldBe LineFigures(sum("80"), sum("100"), None, None, None, None)
    whole.checks shouldBe empty
  }

  it should "be known without a line" in {
    val whole = view(line("total", "900", "", ""))
    whole.lines shouldBe empty
    whole.total.requested shouldBe sum("900")
    whole.checks shouldBe empty
  }

  "A fund" should "be shown whole in each year that it touches, unless it is by year" in {
    val ofCamp = granted("tents", "30").copy(fund = Camp.id, year = None)
    val lines = Vector(
      ofCamp,
      granted("prizes", "10"),
      granted("prizes", "20").copy(year = Some(2025))
    )
    val budget = Budget(Vector(Main, Camp), lines, Vector.empty)
    def shown(year: Int) = BudgetView
      .of(budget, year, None)
      .map(of => (of.fund.id, of.year, of.total.granted))
    shown(2024) shouldBe empty
    shown(2025) shouldBe Vector(("main", Some(2025), sum("20")), ("camp", None, sum("30")))
    shown(2026) shouldBe Vector(("main", Some(2026), sum("10")), ("camp", None, sum("30")))
    shown(2027) shouldBe Vector(("main", Some(2027), None))
  }

  private def money(total: String): PublishedMoney =
    PublishedMoney(Year, Some("USD"), Vector.empty, sum(total), Vector.empty)

  private def beside(
      money: PublishedMoney,
      funds: Vector[Fund],
      lines: Line*
  ): Vector[(BudgetCheck, String, Fills, BigDecimal, BigDecimal)] =
    BudgetView.of(Budget(funds, lines.toVector, Vector.empty), Year, Some(money)).flatMap(told)

  "The money of the published report" should "be held against what the fund reported" in {
    val total = reported("total", "1000.60")
    beside(money("1002"), Vector(Main, Camp), total) shouldBe
      Vector((PublishedDiffers, "", Reported, BigDecimal("1000.60"), 1002))
    // The page rounds to whole units, up or down.
    for page <- Vector("1000", "1001", "1000.60") do
      withClue(page)(beside(money(page), Vector(Main), total) shouldBe empty)
    beside(money("1001.60"), Vector(Main), total) should have size 1
    // Without a total of its own, by its lines.
    beside(money("50"), Vector(Main), reported("prizes", "40")) should have size 1
  }

  it should "be compared in one currency and year alone, and only when both are known" in {
    val total = reported("total", "1000")
    beside(money("5").copy(currency = Some("EUR")), Vector(Main), total) shouldBe empty
    beside(money("5").copy(currency = None), Vector(Main), total) shouldBe empty
    beside(money("5").copy(year = 2025), Vector(Main), total) shouldBe empty
    beside(money(""), Vector(Main), total) shouldBe empty
    beside(money("5"), Vector(Main), granted("total", "1000")) shouldBe empty
    beside(money("5"), Vector(Main), reported("prizes", "10"), reported("room", "")) shouldBe empty
  }

  it should "be of the one grant that is looked at by year" in {
    val whole = Camp.copy(currency = "USD")
    val ofCamp = reported("total", "1000").copy(fund = whole.id, year = None)
    beside(money("5"), Vector(whole), ofCamp) shouldBe empty
    beside(money("5"), Vector(Main, whole), ofCamp) shouldBe empty
    val second = Main.copy(id = "second")
    beside(money("5"), Vector(Main, second), reported("total", "1000")) shouldBe empty
  }

  it should "tell why it was not compared" in {
    import PageNotCompared.*
    def why(money: PublishedMoney, funds: Vector[Fund], lines: Line*) = BudgetView
      .of(Budget(funds, lines.toVector, Vector.empty), Year, Some(money))
      .map(_.notCompared)
    val total = reported("total", "1000")
    val second = Main.copy(id = "second")
    why(money("1000"), Vector(Main, Camp), total) shouldBe Vector(None, None)
    why(money("5"), Vector(Main), total) shouldBe Vector(None)
    why(money("5"), Vector(Camp), total) shouldBe Vector(Some(NoFund))
    why(money("5").copy(currency = None), Vector(Main, Camp), total) shouldBe
      Vector(Some(NoFund), Some(NoFund))
    why(money("5"), Vector(Main, Camp, second), total) shouldBe
      Vector(Some(SeveralFunds), None, Some(SeveralFunds))
    why(money("5"), Vector(Main, Camp), granted("total", "1000")) shouldBe
      Vector(Some(NothingReported), None)
    why(money("5"), Vector(Main), reported("prizes", "10"), reported("room", "")) shouldBe
      Vector(Some(NotInFull))
    // Without a page of the year that has a total there is nothing to compare.
    why(money(""), Vector(Main), granted("total", "1000")) shouldBe Vector(None)
    why(money("5").copy(year = 2025), Vector(Camp), total) shouldBe Vector(None)
    views(Vector(Main), total).map(_.notCompared) shouldBe Vector(None)
    PageNotCompared.values.map(_.id) shouldBe
      Array("no-fund", "several-funds", "nothing-reported", "not-in-full")
  }

  "A plan of many lines with its report of fewer" should "have nothing to be told" in {
    val programmes = Vector("Contests", "Lessons", "Meetings", "Partners")
    val headings = Vector("Bridging gaps", "Wider reach")
    val LinesOfEach = 27
    val Reports = 20
    def row(at: Int, name: String, under: Option[Int], budgeted: Int, spent: Option[Int]) =
      ReadLine(
        at + 1,
        under,
        None,
        name,
        Option.when(budgeted > 0)(BigDecimal(budgeted)),
        spent.map(BigDecimal(_)),
        None
      )
    def read(lines: Vector[ReadLine], budgeted: Int, spent: Option[Int]) = ReadFund(
      "Example grant",
      Some("USD"),
      None,
      None,
      Vector.empty,
      lines,
      Some(BigDecimal(budgeted)),
      spent.map(BigDecimal(_))
    )
    def cost(line: Int) = 10 + line
    val ofEach = (0 until LinesOfEach).map(cost).sum
    val spentOfEach = (0 until Reports).map(cost(_) - 1).sum
    val plan = programmes.zipWithIndex.flatMap { (programme, at) =>
      val first = at * (1 + headings.size + LinesOfEach)
      val under = headings.zipWithIndex.flatMap { (heading, part) =>
        val lines = (0 until LinesOfEach).filter(_ % headings.size == part)
        val place = first + 1 + part * (1 + LinesOfEach / headings.size + 1)
        row(place, heading, Some(first), 0, None) +:
          lines.zipWithIndex.map((line, n) =>
            row(place + 1 + n, s"$programme cost $line", Some(place), cost(line), None)
          )
      }
      row(first, programme, None, ofEach, None) +: under
    }
    val report = programmes.zipWithIndex.flatMap { (programme, at) =>
      val first = at * (1 + Reports)
      row(first, programme, None, ofEach, Some(spentOfEach)) +:
        (0 until Reports).toVector.map(line =>
          row(
            first + 1 + line,
            s"$programme cost $line",
            Some(first),
            cost(line),
            Some(cost(line) - 1)
          )
        )
    }
    (plan.size, report.size) shouldBe (120, 84)
    def source(id: String, fills: Fills) =
      Source(SourceId(id), SourceOf.Typed, None, LocalDate.of(2026, 3, 1), Some(fills))
    val total = programmes.size * ofEach
    val spent = programmes.size * spentOfEach
    val planned = source("plan", Granted)
    def merged(kept: Vector[Line], of: ReadFund, from: Source, fills: Fills) =
      Merge.of(kept, Vector(planned), of, from, Main, Some(Year), fills, Set.empty).lines
    val first = merged(Vector.empty, read(plan, total, None), planned, Granted)
    val lines =
      merged(first, read(report, total, Some(spent)), source("report", Reported), Reported)
    val whole = view(lines*)
    all(whole.lines) should have size 120
    whole.checks shouldBe empty
    whole.atLeast shouldBe empty
    whole.total.reported shouldBe Some(BigDecimal(spent))
    whole.lines.map(_.figures.reported) shouldBe
      programmes.map(_ => Some(BigDecimal(spentOfEach)))
    whole.lines.flatMap(_.atLeast) shouldBe empty
    whole.lines.flatMap(_.under).map(_.atLeast).distinct shouldBe Vector(Set(Reported))
  }

  "A finding" should "keep its key while its sums change" in {
    def found(sum: String) =
      view(granted("contests", "100"), granted("contests/prizes", sum)).checks
    val (before, now) = (found("90"), found("80"))
    before.map(_.key) shouldBe now.map(_.key)
    before.map(of => (of.sum, of.other)) should not be now.map(of => (of.sum, of.other))
    before should have size 1
  }

  it should "have a key of its own by check, column, line, fund and year" in {
    val first =
      BudgetFinding(PartsDiffer, "main", Some(Year), Some(key("prizes")), Granted, 1, 2, false)
    val others = Vector(
      first.copy(check = TotalDiffers),
      first.copy(fund = "camp"),
      first.copy(year = None),
      first.copy(year = Some(2025)),
      first.copy(line = None),
      first.copy(line = Some(key("room"))),
      first.copy(column = Reported),
      first.copy(fund = "main|2026", year = None)
    )
    (first +: others).map(_.key).distinct should have size (others.size + 1).toLong
    BudgetCheck.values.map(_.id) shouldBe
      Array("parts-differ", "total-differs", "published-differs", "spent-differs", "over-budget")
  }
