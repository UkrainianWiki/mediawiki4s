package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import java.time.LocalDate

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.*

/** Made-up budgets in the forms that affiliates have theirs in. */
class BudgetFormsSpec extends AnyFlatSpec with Matchers:

  private val Year = 2026

  private val Formula = "=(.*) -> (.*)".r

  /** A sheet of these rows, the first its row 1. A cell that begins with `=` is a formula, its
    * value after ` -> `.
    */
  private def grid(name: String, rows: Vector[String]*): Sheet =
    val cells = for
      (row, at) <- rows.toVector.zipWithIndex
      (text, column) <- row.zipWithIndex
      if text.nonEmpty
    yield CellRef(column, at) -> (text match
      case Formula(formula, value) => SheetCell(value, Some(formula), None)
      case value                   => SheetCell(value, None, None))
    Sheet(name, cells.toMap)

  private def row(cells: String*): Vector[String] = cells.toVector
  private val Empty = Vector.empty[String]

  extension (sheet: Sheet)
    /** As another program saves it: the values without their formulas. */
    private def withoutFormulas: Sheet =
      sheet.copy(cells = sheet.cells.view.mapValues(_.copy(formula = None)).toMap)
    private def having(cell: String, value: SheetCell): Sheet =
      sheet.copy(cells = sheet.cells.updated(CellRef.read(cell).getOrElse(fail(cell)), value))
    private def merging(range: String): Sheet =
      sheet.copy(merged = sheet.merged ++ CellRange.read(range))

  /** Without the check of a whole workbook, for one that has something wrong or missing. */
  private def readAsIs(sheets: Sheet*): BudgetRead =
    BudgetForms.read(sheets.toVector, Year).fold(why => fail(s"not read: $why"), identity)

  private def fund(sheet: Sheet): ReadFund = only(read(sheet))

  private def fundAsIs(sheet: Sheet): ReadFund = only(readAsIs(sheet))

  private def only(read: BudgetRead): ReadFund = read.funds match
    case Vector(one) => one
    case several     => fail(s"${several.size} funds")

  /** Each line's row, and that of the line that it stands under. */
  private def tree(lines: Vector[ReadLine]): Vector[(Int, Option[Int])] =
    lines.map(line => line.at -> line.under.map(lines(_).at))

  private def read(sheets: Sheet*): BudgetRead = whole(readAsIs(sheets*))

  /** What a line comes to, one without a sum of its own by those that stand under it. */
  private def amount(lines: Vector[ReadLine], of: Int): BigDecimal =
    lines(of).budgeted.getOrElse(
      lines.indices.filter(lines(_).under.contains(of)).map(amount(lines, _)).sum
    )

  /** That nothing of a whole workbook is lost or counted twice: the lines under none add up to the
    * total of their fund, and no line is a mere total.
    */
  private def whole(read: BudgetRead): BudgetRead =
    read.funds.foreach { of =>
      withClue(s"${of.name}: ${of.lines.mkString("\n", "\n", "\n")}") {
        val tops = of.lines.indices.filter(of.lines(_).under.isEmpty)
        of.budgeted shouldBe Some(tops.map(amount(of.lines, _)).sum)
        (of.revenues ++ of.lines).map(_.name) should not contain "Total"
        Vector(of.revenues, of.lines).foreach(lines =>
          lines.flatMap(_.under).filterNot(lines.indices.contains) shouldBe empty
        )
      }
    }
    read.notes.filter(_.contains(Differ)) shouldBe empty
    read

  /** Of each note that some sums do not add up. */
  private val Differ = "lines add up to"

  private def told(read: BudgetRead): Vector[(String, String)] =
    read.notRead.map(of => of.place -> of.reason.id)

  private def sum(of: String): Option[BigDecimal] = Some(BigDecimal(of))

  // A plan.

  private val PlanHead =
    row("", "Item", "Unit", "Number of units", "Price (USD)", "Total (USD)", "Notes")

  private val Plan = grid(
    "Example budget",
    row("Example budget 2026"),
    Empty,
    PlanHead,
    row("", "Revenues"),
    row("", "Example grant", "", "", "", "900"),
    row("", "Example donations", "", "", "", "100", "Not certain yet"),
    row("", "Total revenues", "", "", "", "=SUM(F5:F6) -> 1000"),
    Empty,
    row("", "Expenses"),
    row("1", "Example contests", "", "", "", "=SUM(F11:F13) -> 600"),
    row("1.1", "Example prizes", "prize", "10", "40", "=D11*E11 -> 400"),
    row("1.2", "Example postage", "parcel", "10", "20.5", "=D12*E12 -> 205", "By weight"),
    row("1.X", "Example reserve", "", "", "", "-5"),
    row("2", "Example lessons", "", "", "", "=F15 -> 400"),
    row("2.1", "Example room", "day", "4", "100", "=D15*E15 -> 400"),
    row("3", "Example volunteers", "", "", "", "0", "Nobody is paid"),
    row("", "Total expenses", "", "", "", "=F10+F14+F16 -> 1000")
  )

  "A plan" should "give its revenues apart, its lines under their headings, notes and total" in {
    val all = read(Plan)
    all.form shouldBe BudgetForm.Plan
    all.notRead shouldBe empty
    all.notes shouldBe empty
    val of = fund(Plan)
    of.name shouldBe "Example budget 2026"
    of.currency shouldBe Some("USD")
    (of.local, of.rate, of.spent) shouldBe (None, None, None)
    of.budgeted shouldBe sum("1000")
    of.revenues shouldBe Vector(
      ReadLine(5, None, None, "Example grant", sum("900"), None, None),
      ReadLine(6, None, None, "Example donations", sum("100"), None, Some("Not certain yet"))
    )
    of.lines shouldBe Vector(
      ReadLine(10, None, Some("1"), "Example contests", sum("600"), None, None),
      ReadLine(11, Some(0), Some("1.1"), "Example prizes", sum("400"), None, None),
      ReadLine(12, Some(0), Some("1.2"), "Example postage", sum("205"), None, Some("By weight")),
      ReadLine(13, Some(0), Some("1.X"), "Example reserve", sum("-5"), None, None),
      ReadLine(14, None, Some("2"), "Example lessons", sum("400"), None, None),
      ReadLine(15, Some(4), Some("2.1"), "Example room", sum("400"), None, None),
      ReadLine(16, None, Some("3"), "Example volunteers", sum("0"), None, Some("Nobody is paid"))
    )
  }

  it should "read the same without formulas, by the numbers of the lines" in {
    read(Plan.withoutFormulas) shouldBe read(Plan)
  }

  it should "take a number that stands before the name" in {
    val lines = fundAsIs(
      grid(
        "Example",
        row("Item", "Total"),
        row("1 Example contests", "30"),
        row("1.1. Example prizes", "20"),
        row("1.2 Example postage", "10"),
        row("10 example workshops", "5")
      )
    ).lines
    lines.map(line => line.number -> line.name) shouldBe Vector(
      Some("1") -> "Example contests",
      Some("1.1") -> "Example prizes",
      Some("1.2") -> "Example postage",
      None -> "10 example workshops"
    )
    tree(lines) shouldBe Vector(2 -> None, 3 -> Some(2), 4 -> Some(2), 5 -> None)
  }

  it should "have lines without numbers under the heading above them" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example programmes"),
      row("Example prizes", "prize", "20"),
      row("Example postage", "parcel", "10"),
      row("Total for programmes", "", "=SUM(C3:C4) -> 30"),
      row("Example office"),
      row("Example rent", "month", "40"),
      row("Total", "", "=C5+C7 -> 70")
    )
    fund(sheet).lines shouldBe Vector(
      ReadLine(2, None, None, "Example programmes", sum("30"), None, None),
      ReadLine(3, Some(0), None, "Example prizes", sum("20"), None, None),
      ReadLine(4, Some(0), None, "Example postage", sum("10"), None, None),
      ReadLine(6, None, None, "Example office", None, None, None),
      ReadLine(7, Some(3), None, "Example rent", sum("40"), None, None)
    )
    read(sheet).notes shouldBe empty
    fund(sheet.withoutFormulas) shouldBe fund(sheet)
  }

  it should "be read of the sheet with prices, not of one that repeats its sums alone" in {
    val sums = grid(
      "Summary",
      row("Item", "Total (USD)"),
      row("Example contests", "600.3"),
      row("Example lessons", "400"),
      row("Total", "1000")
    )
    Vector(readAsIs(sums, Plan), readAsIs(Plan, sums)).foreach { both =>
      both.funds shouldBe readAsIs(Plan).funds
      both.notes shouldBe Vector("Summary: it repeats the sums of Example budget, and is not read")
    }
    withClue("alone it is a plan too:") {
      fundAsIs(sums).lines.map(_.name) shouldBe Vector("Example contests", "Example lessons")
    }
    withClue("with a sum of its own it repeats nothing:") {
      BudgetForms.read(
        Vector(Plan, sums.having("B3", SheetCell("450", None, None))),
        Year
      ) shouldBe Left(FormProblem.Several(Vector("Example budget", "Summary")))
    }
  }

  it should "be read of the year's own sheet" in {
    val before = Plan.copy(name = "Budget 2025")
    val own = Plan.copy(name = "Budget 2026")
    val both = read(before, own)
    both.funds shouldBe read(own).funds
    both.sheet shouldBe "Budget 2026"
    both.notes shouldBe Vector("Budget 2025: its name has another year, and it is not read")
    BudgetForms.read(Vector(own, Plan), Year) shouldBe
      Left(FormProblem.Several(Vector("Budget 2026", "Example budget")))
  }

  "An old year in the title" should "be one note, and remarks in the first cell none" in {
    def notes(first: String): Vector[String] =
      read(Plan.having("A1", SheetCell(first, None, None))).notes
    notes("Example budget 2025") shouldBe
      Vector("Example budget: its title names 2025; read as 2026")
    notes("Example budget 2025–2027") shouldBe empty
    notes("Checked again in 2025. The prices are those of 2024, see the notes") shouldBe empty
    notes("Example budget\nwith the prices of 2024") shouldBe empty
    withClue("in the sheet's name and in the title, once:") {
      read(
        Plan.copy(name = "Plan 2025").having("A1", SheetCell("Budget 2025", None, None))
      ).notes shouldBe Vector("Plan 2025: its title names 2025; read as 2026")
    }
  }

  "Revenues in a table of their own" should "be those of the fund below them" in {
    val sheet = grid(
      "Example",
      row("Example budget"),
      row("Revenues", "Total (USD)"),
      row("Example grant", "70"),
      row("Total", "70"),
      Empty,
      row("Expenses", "Unit", "Total (USD)"),
      row("Example prizes", "prize", "60"),
      row("Total", "", "60")
    )
    read(sheet).funds shouldBe Vector(
      ReadFund(
        "Example budget",
        Some("USD"),
        None,
        None,
        Vector(ReadLine(3, None, None, "Example grant", sum("70"), None, None)),
        Vector(ReadLine(7, None, None, "Example prizes", sum("60"), None, None)),
        sum("60"),
        None
      )
    )
  }

  "Headings repeated in the middle of a table" should "begin no other fund" in {
    val head = row("Item", "Unit", "Total (USD)")
    val sheet = grid(
      "Example",
      head,
      row("Example prizes", "prize", "60"),
      head,
      row("Example postage", "parcel", "10"),
      row("Total", "", "70")
    )
    fund(sheet).lines.map(_.at) shouldBe Vector(2, 4)
    fund(sheet).budgeted shouldBe sum("70")
  }

  "A total above its lines, or in the heading of the expenses" should "be the fund's" in {
    val head = row("Item", "Unit", "Total")
    val prizes = row("Example prizes", "prize", "60")
    val postage = row("Example postage", "parcel", "10")
    Vector("Total", "Expenses").foreach { name =>
      val of = fund(grid("Example", head, row(name, "", "=SUM(C3:C4) -> 70"), prizes, postage))
      withClue(name)(
        (of.budgeted, tree(of.lines)) shouldBe
          (sum("70"), Vector(3 -> None, 4 -> None))
      )
    }
  }

  "Sums that the bot leaves out" should "be told" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Responsible", "Total", "Paid in"),
      row("Example prizes", "prize", "", "60", "3"),
      row("Total", "", "", "60"),
      row("Example postage", "parcel", "", "10")
    )
    fund(sheet).lines.map(_.at) shouldBe Vector(2)
    told(read(sheet)) shouldBe Vector("Example!E1" -> "column-unknown")
    read(sheet).notes shouldBe
      Vector("Example: row 4: below the total, and not read")
  }

  "A plan's first row with words for its figures" should "be told as no line" in {
    val sheet = grid(
      "Example",
      row("Item", "Number of units", "Price", "Total"),
      row("Example guests", "some", "to be agreed", ""),
      row("Example prizes", "2", "10", "20")
    )
    fundAsIs(sheet).lines.map(_.at) shouldBe Vector(3)
    readAsIs(sheet).notes shouldBe Vector(
      "Example: row 2: without a figure, and taken for one that explains the headings"
    )
  }

  "A date in the place of a number" should "be told" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("", "Example prizes", "prize", "60")
    ).having("A2", SheetCell("46112", None, None, Some(LocalDate.of(2026, 3, 31)), false))
    fundAsIs(sheet).lines.map(line => (line.number, line.name)) shouldBe
      Vector(None -> "Example prizes")
    readAsIs(sheet).notes shouldBe
      Vector("Example!A2: a date stands where a name or a number should")
  }

  "A sheet of many lines and sums" should "be read in little time" in {
    val size = 4_000
    val lines = Vector.tabulate(size)(at =>
      row(
        s"${(at / 100 + 1).toString}.${(at % 100).toString}",
        if at % 50 == 49 then "Total of some" else "Example",
        if at % 40 == 0 then s"=SUM(C${(at + 3).toString}:C${(at + 40).toString}) -> 1" else "1"
      )
    )
    val sheet = grid("Example", row("", "Item", "Total") +: lines*)
    Vector(sheet, sheet.withoutFormulas).foreach(of =>
      LargeTable.worked(fundAsIs(of).lines.size should be > 3_700) should be < 5.seconds.toNanos
    )
  }

  "A sheet of many tables" should "be read in little time" in {
    val tables = Vector
      .tabulate(1_000)(at =>
        Vector(
          row(s"Example programme $at"),
          row("Item", "Unit", "Total"),
          row("Example", "", "1"),
          row("Total", "", "1")
        )
      )
      .flatten
    val sheet = grid("Example", tables :+ row("Expenses in USD", "", "1000")*)
    LargeTable.worked(fund(sheet).lines.size shouldBe 2_000) should be < 5.seconds.toNanos
  }

  // Sums.

  "A sum that is no number" should "be told, and its line kept without it" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example prizes", "prize", "about 20"),
      row("Example postage", "", "#REF!"),
      row("Example room", "", "=B9*2 -> "),
      row("Example ticket", "", "1,234"),
      row("Example guests", "", "-"),
      row("Example hall", "", "7")
    ).having("C8", SheetCell("46112", None, None, Some(LocalDate.of(2026, 3, 31)), false))
      .having("A8", SheetCell("Example day", None, None))
    told(readAsIs(sheet)) shouldBe Vector(
      "Example!C2" -> "not-amount",
      "Example!C3" -> "not-amount",
      "Example!C4" -> "no-value",
      "Example!C5" -> "not-amount",
      "Example!C8" -> "not-amount"
    )
    fundAsIs(sheet).lines.map(line => line.at -> line.budgeted) shouldBe
      Vector(2, 3, 4, 5, 6).map(_ -> None) ++ Vector(7 -> sum("7"), 8 -> None)
  }

  "Sums" should "be read as people write them, exactly" in {
    val written = Vector(
      "1234567890123.45" -> "1234567890123.45",
      "0.1" -> "0.1",
      "12,5" -> "12.5",
      "1 234,56" -> "1234.56",
      "1\u00a0234" -> "1234",
      "1,234.56" -> "1234.56",
      "1.234,56" -> "1234.56",
      "1,234,567" -> "1234567",
      "$ 1,200.00" -> "1200.00",
      "100 USD" -> "100",
      "-7.5" -> "-7.5"
    )
    val sheet = grid(
      "Example",
      row("Item", "Total (USD)") +: written.map((text, _) => row("Example", text))*
    )
    fundAsIs(sheet).lines.map(_.budgeted) shouldBe written.map((_, is) => sum(is))
    readAsIs(sheet).notRead shouldBe empty
  }

  "Rows without a name or a sum" should "be no lines, one with a sum told" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Number of units", "Price", "Total"),
      row("Example prizes", "prize", "2", "10", "20"),
      row("", "", "", "", "=C3*D3 -> 0"),
      row("", "", "", "", "15"),
      row("", "", "", "", "0")
    )
    fundAsIs(sheet).lines.map(_.at) shouldBe Vector(2)
    told(readAsIs(sheet)) shouldBe Vector("Example!A4" -> "nameless")
  }

  it should "be told of a table that has no others" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example prizes", "", "10"),
      row("Total", "", "10"),
      Empty,
      row("Example lessons"),
      row("Item", "Unit", "Total"),
      row("", "", "15")
    )
    told(read(sheet)) shouldBe Vector("Example!A7" -> "nameless")
  }

  "Two columns of one meaning" should "both be told and not read" in {
    val sheet = grid(
      "Example",
      row("Item", "Total (USD)", "Total (USD)"),
      row("Example prizes", "1", "2"),
      row("Example postage", "3", "4")
    )
    told(readAsIs(sheet)) shouldBe
      Vector("Example!B1" -> "same-meaning", "Example!C1" -> "same-meaning")
    fundAsIs(sheet).lines.flatMap(_.budgeted) shouldBe empty
  }

  // An expense report.

  private val Rated = "Spent (USD, 12,5 XYZ per 1 USD)"

  private def report(heading: String, rows: Vector[String]*): Sheet =
    grid(
      "Example report",
      row("", "Example grant", "Budgeted (USD)", "Spent (XYZ)", heading, "Balance (USD)") +: rows*
    )

  "An expense report" should "tell its currencies and its rate by the headings" in {
    val rows = Vector(
      row("1", "Example contests", "=SUM(C3:C4) -> 100", "1000", "=D2/12.5 -> 80", "20"),
      row("1.1", "Example prizes", "60", "500", "40", "20"),
      row("1.2", "Example postage", "40", "500", "40", "0"),
      row("", "Total", "=C2 -> 100", "1000", "80", "20")
    )
    val all = read(report(Rated, rows*))
    all.form shouldBe BudgetForm.ExpenseReport
    all.notRead shouldBe empty
    all.notes shouldBe empty
    all.funds shouldBe Vector(
      ReadFund(
        "Example grant",
        Some("USD"),
        Some("XYZ"),
        sum("12.5"),
        Vector.empty,
        Vector(
          ReadLine(2, None, Some("1"), "Example contests", sum("100"), sum("80"), None),
          ReadLine(3, Some(0), Some("1.1"), "Example prizes", sum("60"), sum("40"), None),
          ReadLine(4, Some(0), Some("1.2"), "Example postage", sum("40"), sum("40"), None)
        ),
        sum("100"),
        sum("80")
      )
    )
    Vector("Spent (USD, 12.5 XYZ per 1 USD)", "Spent (USD), 1 USD = 12,5 XYZ").foreach(heading =>
      withClue(heading)(read(report(heading, rows*)) shouldBe all)
    )
  }

  it should "tell a rate that could be read in two ways" in {
    val all = readAsIs(
      report("Spent (USD, 1,234 XYZ per 1 USD)", row("1", "Example prizes", "60", "500", "40"))
    )
    all.notes shouldBe Vector("Example report!E1: it cannot be told what rate this is")
    all.funds.map(of => (of.currency, of.local, of.rate)) shouldBe
      Vector((Some("USD"), Some("XYZ"), None))
  }

  it should "find its columns by one of two languages in a heading" in {
    val sheet = grid(
      "Example",
      row("Стаття/Item", "Заплановано/Budgeted (USD)", "Витрачено/Spent (USD)"),
      row("Example prizes", "60", "40"),
      row("Разом/Total", "60", "40")
    )
    val of = fund(sheet)
    of.currency shouldBe Some("USD")
    of.lines.map(line => (line.name, line.budgeted, line.spent)) shouldBe
      Vector(("Example prizes", sum("60"), sum("40")))
    (of.budgeted, of.spent) shouldBe (sum("60"), sum("40"))
  }

  it should "have several funds, one below another, each with its currency and total" in {
    val sheet = grid(
      "Report 2026",
      row("Example report 2026"),
      row("Item", "Budgeted (USD)", "Spent (XYZ)", Rated),
      row("Example prizes", "60", "500", "40"),
      row("Total", "60", "500", "40"),
      Empty,
      row("Example conference"),
      row("Item", "Budgeted (EUR)", "Spent (XYZ)", "Spent (EUR, 20 XYZ per 1 EUR)"),
      row("Example hall", "70", "1000", "50"),
      row("Total", "70", "1000", "50"),
      Empty,
      row("Example own money", "Budgeted (XYZ)", "Spent (XYZ)"),
      row("Example postage", "80", "90"),
      row("Total", "80", "90")
    )
    val all = read(sheet)
    (all.notes, all.notRead) shouldBe (Vector.empty, Vector.empty)
    all.funds.map(of => (of.name, of.currency, of.local, of.rate)) shouldBe Vector(
      ("Example report 2026", Some("USD"), Some("XYZ"), sum("12.5")),
      ("Example conference", Some("EUR"), Some("XYZ"), sum("20")),
      ("Example own money", Some("XYZ"), None, None)
    )
    all.funds.map(of => (of.lines.map(_.at), of.budgeted, of.spent)) shouldBe Vector(
      (Vector(3), sum("60"), sum("40")),
      (Vector(8), sum("70"), sum("50")),
      (Vector(12), sum("80"), sum("90"))
    )
  }

  it should "tell a line whose two currencies differ by the rate, with both sums" in {
    val sheet = grid(
      "Example",
      row("Item", "Budgeted (USD)", "Budgeted (XYZ)", Rated),
      row("Example prizes", "60", "750", "40"),
      row("Example postage", "40", "600", "40"),
      row("Example room", "10.1", "126", "10")
    )
    readAsIs(sheet).notes shouldBe
      Vector("Example!C3: 40 USD and 600 XYZ differ by the rate of 12.5 XYZ per 1 USD")
    fundAsIs(sheet).lines.map(_.budgeted) shouldBe Vector(sum("60"), sum("40"), sum("10.1"))
  }

  it should "tell sums that it has in local money alone" in {
    val sheet = grid(
      "Example",
      row("Item", "Budgeted (USD)", "Spent (XYZ)", Rated),
      row("Example prizes", "60", "500", ""),
      row("Example postage", "60", "0", "")
    )
    fundAsIs(sheet).lines.flatMap(_.spent) shouldBe empty
    readAsIs(sheet).notes shouldBe Vector("Example!C2: a sum in XYZ alone, which is not read")
  }

  it should "not guess which of two currencies is the fund's" in {
    val sheet = grid(
      "Example",
      row("Item", "Budgeted (USD)", "Budgeted (XYZ)", "Spent (USD)", "Spent (XYZ)"),
      row("Example prizes", "60", "750", "40", "500")
    )
    val of = fundAsIs(sheet)
    (of.currency, of.local, of.rate) shouldBe (None, None, None)
    of.lines.flatMap(line => line.budgeted ++ line.spent) shouldBe empty
    readAsIs(sheet).notes shouldBe Vector(
      "Example!A1: it cannot be told which currency is the fund's (USD, XYZ), so no sum is read"
    )
  }

  // The tree.

  private val Numbered = grid(
    "Example",
    row("", "Item", "Unit", "Total"),
    row("1", "Example programmes", "", "=D3+D11 -> 32"),
    row("1.3", "Example contests", "", "=D4+D10 -> 30"),
    row("1.3.1", "Example photo contest", "", "=SUM(D5:D9) -> 25"),
    row("1.3.1", "Example prizes", "prize", "5"),
    row("1.3.2", "Example postage", "parcel", "5"),
    row("1.3.3", "Example jury", "day", "5"),
    row("1.3.4", "Example banners", "banner", "5"),
    row("7.9", "Example stickers", "sticker", "5"),
    row("1.3.2", "Example article contest", "", "5"),
    row("1.4", "Example lessons", "", "2"),
    row("", "Total", "", "=D2 -> 32")
  )

  "The tree" should "be that of the sums, whatever the numbers say" in {
    val all = read(Numbered)
    tree(all.funds.flatMap(_.lines)) shouldBe Vector(
      2 -> None,
      3 -> Some(2),
      4 -> Some(3),
      5 -> Some(4),
      6 -> Some(4),
      7 -> Some(4),
      8 -> Some(4),
      9 -> Some(4),
      10 -> Some(3),
      11 -> Some(2)
    )
    all.notes shouldBe empty
  }

  it should "be told by numbers without formulas, and a number of two lines told" in {
    val all = readAsIs(Numbered.withoutFormulas)
    tree(all.funds.flatMap(_.lines)) shouldBe Vector(
      2 -> None,
      3 -> Some(2),
      4 -> Some(3),
      5 -> Some(3),
      6 -> Some(3),
      7 -> Some(3),
      8 -> Some(3),
      9 -> None,
      10 -> Some(3),
      11 -> Some(2)
    )
    all.notes shouldBe Vector(
      "Example: rows 4, 5: one number of several lines, so what stands under what is not certain",
      "Example: rows 6, 10: one number of several lines, so what stands under what is not certain",
      "Example: row 3: 30 budgeted, while its lines add up to 50",
      "Example: row 12: 32 budgeted, while its lines add up to 37"
    )
  }

  it should "compare numbers part by part" in {
    val lines = fundAsIs(
      grid(
        "Example",
        row("", "Item", "Unit", "Total"),
        row("2", "Example contests", "", "30"),
        row("2.1", "Example prizes", "", "10"),
        row("2.1.3", "Example medals", "", "10"),
        row("2.10", "Example postage", "", "20"),
        row("2.10.1", "Example parcels", "", "20")
      )
    ).lines
    tree(lines) shouldBe Vector(2 -> None, 3 -> Some(2), 4 -> Some(3), 5 -> Some(2), 6 -> Some(5))
  }

  it should "leave a line that its heading's sum does not take out of it, and tell of it" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("1", "Example contests", "", "=SUM(D3:D3) -> 10"),
      row("1.1", "Example prizes", "", "10"),
      row("1.2", "Example postage", "", "20"),
      row("1.3", "Example jury", "", "30"),
      row("", "Total", "", "=D2+D5 -> 40")
    )
    tree(fundAsIs(sheet).lines) shouldBe Vector(2 -> None, 3 -> Some(2), 4 -> None, 5 -> None)
    readAsIs(sheet).notes shouldBe Vector(
      "Example: row 4: not taken by any sum of the sheet",
      "Example: row 6: 40 budgeted, while its lines add up to 60"
    )
  }

  it should "go through sums that take each other in a circle" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("", "Example contests", "", "=SUM(D3:D3) -> 10"),
      row("", "Example prizes", "", "=SUM(D2:D2) -> 10")
    )
    tree(fundAsIs(sheet).lines) shouldBe Vector(2 -> None, 3 -> Some(2))
    readAsIs(sheet).notes shouldBe Vector("Example: row 2: a sum that takes itself in a circle")
  }

  it should "take the nearest of several sums, and headings that have none along" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("1", "Example programmes", "", "=SUM(D3:D7) -> 40"),
      row("1.1", "Example contests"),
      row("1.1.1", "Example prizes", "", "10"),
      row("1.1.2", "Example postage", "", "10"),
      row("1.2", "Example lessons"),
      row("1.2.1", "Example room", "", "20"),
      row("", "Total", "", "=SUM(D4:D7) -> 40")
    )
    tree(fund(sheet).lines) shouldBe Vector(
      2 -> None,
      3 -> Some(2),
      4 -> Some(3),
      5 -> Some(3),
      6 -> Some(2),
      7 -> Some(6)
    )
    read(sheet).notes shouldBe empty
  }

  // The template.

  private val TemplateHead = row(
    "Expense type",
    "Details",
    "Unit",
    "Number of units",
    "Price per unit (USD)",
    "Total (USD)",
    "Total budget (USD)",
    "",
    "Types to choose from"
  )

  private val Application = grid(
    "Application",
    row("Example conference: budget"),
    TemplateHead,
    row(
      "Choose a type from the list",
      "What exactly is to be paid",
      "Such as night or ticket",
      "How many units",
      "The price of one",
      "Counted by itself",
      "",
      "",
      "Travel"
    ),
    row("Travel", "Example train", "ticket", "2", "50", "=D4*E4 -> 100", "=SUM(F4:F12) -> 480"),
    row("", "Example bus", "ticket", "3", "10", "=D5*E5 -> 30", "", "", "Venue"),
    row("Venue", "Example hall", "day", "1", "200", "=D6*E6 -> 200", "", "", "Staff"),
    row("", "Example organiser", "hour", "10", "10", "=D7*E7 -> 100"),
    row("", "Example helper", "hour", "5", "10", "=D8*E8 -> 50"),
    row("", "Total staff costs", "", "", "", "=F7+F8 -> 150"),
    row("", "", "", "", "", "=D10*E10 -> 0", "", "", "Other"),
    row("", "", "", "", "", "=D11*E11 -> 0"),
    Empty
  )

  private val ApplicationLines = Vector(
    ReadLine(4, None, None, "Travel", None, None, None),
    ReadLine(4, Some(0), None, "Example train", sum("100"), None, None),
    ReadLine(5, Some(0), None, "Example bus", sum("30"), None, None),
    ReadLine(6, None, None, "Venue", None, None, None),
    ReadLine(6, Some(3), None, "Example hall", sum("200"), None, None),
    ReadLine(7, Some(7), None, "Example organiser", sum("100"), None, None),
    ReadLine(8, Some(7), None, "Example helper", sum("50"), None, None),
    ReadLine(9, None, None, "Staff costs", sum("150"), None, None)
  )

  "A fund's template" should "have its lines under their types, with the total beside them" in {
    val all = read(Application)
    all.form shouldBe BudgetForm.FundTemplate
    (all.notRead, all.notes) shouldBe (Vector.empty, Vector.empty)
    val of = fund(Application)
    of.currency shouldBe Some("USD")
    of.lines shouldBe ApplicationLines
    of.budgeted shouldBe sum("480")
    withClue("without formulas:")(read(Application.withoutFormulas) shouldBe all)
  }

  it should "have its lines under their types where each names its own" in {
    val each = Application
      .having("A5", SheetCell("Travel", None, None))
      .having("A12", SheetCell("Venue", None, None))
      .having("B12", SheetCell("Example garden", None, None))
      .having("F12", SheetCell("0", None, None))
    fund(each).lines shouldBe
      ApplicationLines :+ ReadLine(12, Some(3), None, "Example garden", sum("0"), None, None)
  }

  it should "take a type merged over its rows, and a total above the lines that it adds" in {
    val sheet = grid(
      "Application",
      TemplateHead,
      row("Travel", "Example train", "ticket", "1", "50", "50"),
      row("", "Example bus", "ticket", "1", "10", "10"),
      row("", "Total staff costs", "", "", "", "=SUM(F5:F6) -> 70"),
      row("", "Example organiser", "hour", "1", "40", "40"),
      row("", "Example helper", "hour", "1", "30", "30")
    ).merging("A2:A3")
    val rows = Vector(
      2 -> None,
      2 -> Some(2),
      3 -> Some(2),
      4 -> None,
      5 -> Some(4),
      6 -> Some(4)
    )
    tree(fundAsIs(sheet).lines) shouldBe rows
    tree(fundAsIs(sheet.withoutFormulas).lines) shouldBe rows
  }

  it should "tell a total of which it is not known what it adds" in {
    val sheet = Application.withoutFormulas.having("F9", SheetCell("151", None, None))
    fundAsIs(sheet).lines.filter(_.at == 9).map(_.budgeted) shouldBe Vector(sum("151"))
    readAsIs(sheet).notes shouldBe
      Vector(
        "Application: row 9: a total of which it is not known what it adds up",
        "Application: beside the lines: 480 budgeted, while its lines add up to 631"
      )
  }

  it should "have the total of a type as the sum of this type" in {
    val sheet = grid(
      "Application",
      row("Expense type", "Details", "Unit", "Units", "Price", "Total"),
      row("Travel", "Example train", "ticket", "1", "50", "50"),
      row("", "Example bus", "ticket", "1", "10", "10"),
      row("Total travel", "", "", "", "", "=SUM(F2:F3) -> 60"),
      row("Venue", "Example hall", "day", "1", "30", "30"),
      row("Total", "", "", "", "", "=F4+F5 -> 90")
    )
    fund(sheet).lines.map(line => (line.at, line.under, line.name, line.budgeted)) shouldBe Vector(
      (2, None, "Travel", sum("60")),
      (2, Some(0), "Example train", sum("50")),
      (3, Some(0), "Example bus", sum("10")),
      (5, None, "Venue", None),
      (5, Some(3), "Example hall", sum("30"))
    )
    read(sheet).notes shouldBe empty
  }

  it should "tell a first row without figures, and totals that differ" in {
    val sheet = Application
      .having("D3", SheetCell("", None, None))
      .having("E3", SheetCell("", None, None))
      .having("G4", SheetCell("500", None, None))
      .having("B12", SheetCell("Total", None, None))
      .having("F12", SheetCell("480", Some("SUM(F4:F6)+F9"), None))
    fundAsIs(sheet).lines shouldBe ApplicationLines
    fundAsIs(sheet).budgeted shouldBe None
    readAsIs(sheet).notes shouldBe Vector(
      "Application: row 3: without a figure, and taken for one that explains the headings",
      "Application: it has several totals, and which is right is not known"
    )
  }

  it should "give a total beside the first line under a word of its own" in {
    val sheet = grid(
      "Application",
      row("Expense type", "Details", "Unit", "Units", "Price", "Total"),
      row("Travel", "Example train", "ticket", "1", "50", "50", "", "Total", "60"),
      row("", "Example bus", "ticket", "1", "10", "10")
    )
    fund(sheet).budgeted shouldBe sum("60")
  }

  it should "have each of its tabs read by itself" in {
    val report = grid(
      "Final report",
      TemplateHead,
      row("Travel", "Example train", "ticket", "2", "45", "90", "290"),
      row("Venue", "Example hall", "day", "1", "180", "180"),
      row("", "Example cleaning", "hour", "2", "10", "20")
    )
    BudgetForms.read(Vector(Application, report), Year) shouldBe
      Left(FormProblem.Several(Vector("Application", "Final report")))
    fund(Application).lines shouldBe ApplicationLines
    val of = fund(report)
    of.lines.filter(_.under.nonEmpty).map(line => line.name -> line.budgeted) shouldBe Vector(
      "Example train" -> sum("90"),
      "Example hall" -> sum("180"),
      "Example cleaning" -> sum("20")
    )
    of.budgeted shouldBe sum("290")
  }

  // As real workbooks have them.

  "A share of another line" should "not hold this line" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("1", "Example contests", "", "=SUM(D3:D4) -> 110"),
      row("1.1", "Example salary", "", "100"),
      row("1.2", "Example tax", "", "=D3*0.1 -> 10"),
      row("2", "Example administration", "", "=D2*0.1 -> 11"),
      row("", "Total", "", "=D2+D5 -> 121")
    )
    val all = read(sheet)
    tree(all.funds.flatMap(_.lines)) shouldBe
      Vector(2 -> None, 3 -> Some(2), 4 -> Some(2), 5 -> None)
    all.notes shouldBe empty
  }

  "A line with the sum of another" should "not hold this line" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("1", "Example contests", "", "=SUM(D3:D3) -> 10"),
      row("1.1", "Example prizes", "", "10"),
      row("2", "Example lessons", "", "=SUM(D5:D5) -> 10"),
      row("2.1", "Example books", "", "=D3 -> 10"),
      row("", "Total", "", "=D2+D4 -> 20")
    )
    tree(read(sheet).funds.flatMap(_.lines)) shouldBe
      Vector(2 -> None, 3 -> Some(2), 4 -> None, 5 -> Some(4))
  }

  private def twoFunds(titles: Vector[String]): Sheet = grid(
    "Example",
    row(titles(0)),
    row("Expenses", "Unit", "Total (USD)"),
    row("Example prizes", "prize", "60"),
    row("Total", "", "60"),
    Empty,
    row(titles(1)),
    row("Revenues", "", "Total (USD)"),
    row("Example grant", "", "80"),
    row("Total", "", "80"),
    Empty,
    row("Expenses", "Unit", "Total (USD)"),
    row("Example hall", "day", "70"),
    row("Total", "", "70")
  )

  "Two funds with revenues in tables of their own" should "each have its own" in {
    val all = read(twoFunds(Vector("Example fund A", "Example fund B")))
    all.funds.map(of => (of.name, of.revenues.map(_.at), of.lines.map(_.at))) shouldBe Vector(
      ("Example fund A", Vector.empty, Vector(3)),
      ("Example fund B", Vector(8), Vector(12))
    )
    all.notes shouldBe empty
    withClue("without a name for the second:") {
      val unnamed = read(twoFunds(Vector("Example fund A", "")))
      unnamed.funds.map(of => of.revenues.map(_.at) -> of.lines.map(_.at)) shouldBe
        Vector(Vector.empty -> Vector(3), Vector(8) -> Vector(12))
      unnamed.notes shouldBe Vector(
        "Example: row 7: revenues between two tables of expenses, read as those of the lower one"
      )
    }
  }

  "Revenues below the expenses" should "be the fund's where nothing follows them" in {
    val sheet = grid(
      "Example",
      row("Expenses", "Unit", "Total (USD)"),
      row("Example prizes", "prize", "60"),
      row("Total", "", "60"),
      Empty,
      row("Revenues", "", "Total (USD)"),
      row("Example grant", "", "80"),
      row("Total", "", "80")
    )
    read(sheet).funds.map(of => of.revenues.map(_.at) -> of.lines.map(_.at)) shouldBe
      Vector(Vector(6) -> Vector(2))
  }

  "The currency and the rate of a fund" should "be those of any of its tables" in {
    val sheet = grid(
      "Example",
      row("Example budget"),
      row("Revenues", "", "Total (USD, 12.5 XYZ per 1 USD)"),
      row("Example grant", "", "70"),
      row("Total", "", "70"),
      row("Expenses", "Unit", "Total"),
      row("Example prizes", "prize", "60"),
      row("Total", "", "60")
    )
    val of = fund(sheet)
    (of.currency, of.local, of.rate) shouldBe (Some("USD"), Some("XYZ"), sum("12.5"))
    withClue("in headings that are repeated without it:") {
      fund(
        grid(
          "Example",
          row("Item", "Unit", "Total (USD)"),
          row("Example prizes", "prize", "60"),
          row("Item", "Unit", "Total"),
          row("Example postage", "parcel", "10"),
          row("Total", "", "70")
        )
      ).currency shouldBe Some("USD")
    }
  }

  "Groups that each end with their total" should "give the fund none, and that is told" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example prizes", "", "10"),
      row("Example postage", "", "20"),
      row("Total", "", "=SUM(C2:C3) -> 30"),
      row("Example room", "", "15"),
      row("Example books", "", "25"),
      row("Total", "", "=SUM(C5:C6) -> 40")
    )
    Vector(sheet, sheet.withoutFormulas).foreach { of =>
      fundAsIs(of).budgeted shouldBe None
      readAsIs(of).notes shouldBe
        Vector("Example: rows 4, 7: totals of which none adds up the others, so the fund has none")
    }
  }

  it should "give it that of the last which adds up the others" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example contests"),
      row("Example prizes", "", "10"),
      row("Example postage", "", "20"),
      row("Total", "", "=SUM(C3:C4) -> 30"),
      row("Example lessons"),
      row("Example room", "", "15"),
      row("Example books", "", "25"),
      row("Total", "", "=SUM(C7:C8) -> 40"),
      row("Total", "", "=C5+C9 -> 70")
    )
    Vector(sheet, sheet.withoutFormulas).foreach { of =>
      val all = read(of)
      all.funds.map(_.budgeted) shouldBe Vector(sum("70"))
      all.funds.flatMap(_.lines).map(line => (line.at, line.under, line.budgeted)) shouldBe Vector(
        (2, None, sum("30")),
        (3, Some(0), sum("10")),
        (4, Some(0), sum("20")),
        (6, None, sum("40")),
        (7, Some(3), sum("15")),
        (8, Some(3), sum("25"))
      )
      all.notes shouldBe empty
    }
  }

  "A total of nothing" should "be the fund's, and no line" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example prizes", "", "0"),
      row("Total", "", "=SUM(C2:C2) -> 0")
    )
    read(sheet).funds.map(_.budgeted) shouldBe Vector(sum("0"))
  }

  "A text that may be thousands" should "be told, and a number with three decimals read" in {
    val sheet = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example prizes", "", "1.234"),
      row("Example postage", "", "1.234"),
      row("Example room", "", "0.125")
    ).having("C2", SheetCell("1.234", None, None).copy(isNumberAsText = true))
      .having("C4", SheetCell("0.125", None, None).copy(isNumberAsText = true))
    fundAsIs(sheet).lines.map(_.budgeted) shouldBe Vector(None, sum("1.234"), sum("0.125"))
    told(readAsIs(sheet)) shouldBe Vector("Example!C2" -> "not-amount")
  }

  "A row without a name that has a sum in local money alone" should "be told" in {
    val sheet = grid(
      "Example",
      row("Item", "Budgeted (USD)", "Spent (XYZ)", Rated),
      row("Example prizes", "60", "500", "40"),
      row("", "", "700", "")
    )
    readAsIs(sheet).notes shouldBe Vector("Example!C3: a sum in XYZ alone, which is not read")
  }

  "A template's first line without figures" should "be told where it may be a line" in {
    val sheet = grid(
      "Application",
      TemplateHead,
      row("Travel", "Example train", "ticket", "some", "to be agreed", ""),
      row("Travel", "Example bus", "ticket", "1", "10", "10")
    )
    readAsIs(sheet).notes shouldBe Vector(
      "Application: row 2: without a figure, and taken for one that explains the headings"
    )
  }

  // One heading, numbered lines with sums of their own, then a total.

  "A heading without a sum" should "have the total below its lines, and them under it" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total (USD)"),
      row("", "Example programme one"),
      row("1.1", "Example contests", "", "=SUM(D4:D5) -> 30"),
      row("1.1.1", "Example prizes", "", "10"),
      row("1.1.2", "Example postage", "", "20"),
      row("1.2", "Example lessons", "", "=SUM(D7:D7) -> 5"),
      row("1.2.1", "Example room", "", "5"),
      row("1.X", "Example reserve", "", "7"),
      row("", "Total", "", "=D3+D6+D8 -> 42")
    )
    val rows =
      Vector(2 -> None, 3 -> Some(2), 4 -> Some(3), 5 -> Some(3), 6 -> Some(2), 7 -> Some(6)) :+
        (8 -> Some(2))
    Vector(sheet, sheet.withoutFormulas).foreach { of =>
      val all = read(of)
      tree(all.funds.flatMap(_.lines)) shouldBe rows
      all.funds.flatMap(_.lines.map(_.budgeted)).headOption shouldBe Some(sum("42"))
      all.funds.map(_.budgeted) shouldBe Vector(sum("42"))
      all.notes shouldBe empty
    }
  }

  it should "leave out, and tell, a line that its total does not take" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("", "Example programme one"),
      row("1.1", "Example contests", "", "10"),
      row("1.2", "Example lessons", "", "5"),
      row("1.3", "Example camps", "", "7"),
      row("", "Total", "", "=D3+D5 -> 17"),
      row("", "Example programme two"),
      row("2.1", "Example books", "", "3"),
      row("", "Total", "", "=D8 -> 3"),
      row("", "Expenses in USD", "", "=D6+D9 -> 20")
    )
    val of = fundAsIs(sheet)
    tree(of.lines) shouldBe
      Vector(2 -> None, 3 -> Some(2), 4 -> None, 5 -> Some(2), 7 -> None, 8 -> Some(7))
    of.budgeted shouldBe sum("20")
    readAsIs(sheet).notes shouldBe Vector(
      "Example: row 4: not taken by any sum of the sheet",
      "Example: row 10: 20 budgeted, while its lines add up to 25"
    )
  }

  /** Revenues without the heading of the sums, and programmes each with its table and total. */
  private val Programmes = grid(
    "Plan",
    row("Draft for the members"),
    row("2026 Budget plan - Example (in USD)"),
    Empty,
    row("REVENUES"),
    row("Item", "", "", "", "", "Notes"),
    row("Example grant", "", "", "", "90", "Asked for"),
    row("Example donations", "", "", "", "10"),
    row("Total revenues", "", "", "", "=SUM(E6:E7) -> 100"),
    Empty,
    row("Example programme one"),
    row("Item", "Unit", "No of units", "Price", "", "Notes"),
    row("Example gaps"),
    row("1.1 Example contests", "", "", "", "=SUM(E14:E15) -> 30"),
    row("1.1.1 Example prizes", "prize", "2", "5", "=C14*D14 -> 10"),
    row("1.1.2 Example postage", "parcel", "4", "5", "=C15*D15 -> 20", "By weight"),
    row("1.2 Example lessons", "lesson", "1", "5", "=C16*D16 -> 5"),
    row("Total", "", "", "", "=E13+E16 -> 35"),
    Empty,
    row("Example programme two"),
    row("Item", "Unit", "No of units", "Price", "Total", "Notes"),
    row("Example camps"),
    row("2.1 Example tents", "tent", "2", "10", "=C22*D22 -> 20"),
    row("Example walks"),
    row("2.2 Example maps", "map", "5", "1", "=C24*D24 -> 5"),
    row("Total", "", "", "", "=E22+E24 -> 25"),
    Empty,
    row("Expenses in USD", "", "", "", "=E17+E25 -> 60"),
    row("", "", "", "", "=E8-E27 -> 40"),
    row("", "", "", "", "=E27 -> 60")
  )

  "A plan of programmes with a table each" should "be one fund, by the line that adds them" in {
    Vector(Programmes, Programmes.withoutFormulas).foreach { sheet =>
      val all = read(sheet)
      (all.notes, all.notRead) shouldBe (Vector.empty, Vector.empty)
      all.funds.map(of => (of.name, of.currency, of.budgeted)) shouldBe
        Vector(("2026 Budget plan - Example (in USD)", Some("USD"), sum("60")))
      all.funds.flatMap(_.revenues) shouldBe Vector(
        ReadLine(6, None, None, "Example grant", sum("90"), None, Some("Asked for")),
        ReadLine(7, None, None, "Example donations", sum("10"), None, None)
      )
      all.funds.flatMap(_.lines) shouldBe Vector(
        ReadLine(10, None, None, "Example programme one", sum("35"), None, None),
        ReadLine(12, Some(0), None, "Example gaps", None, None, None),
        ReadLine(13, Some(1), Some("1.1"), "Example contests", sum("30"), None, None),
        ReadLine(14, Some(2), Some("1.1.1"), "Example prizes", sum("10"), None, None),
        ReadLine(15, Some(2), Some("1.1.2"), "Example postage", sum("20"), None, Some("By weight")),
        ReadLine(16, Some(1), Some("1.2"), "Example lessons", sum("5"), None, None),
        ReadLine(19, None, None, "Example programme two", sum("25"), None, None),
        ReadLine(21, Some(6), None, "Example camps", None, None, None),
        ReadLine(22, Some(7), Some("2.1"), "Example tents", sum("20"), None, None),
        ReadLine(23, Some(6), None, "Example walks", None, None, None),
        ReadLine(24, Some(9), Some("2.2"), "Example maps", sum("5"), None, None)
      )
    }
  }

  "Programmes in one table" should "each have its total, and the fund the line that adds them" in {
    val sheet = grid(
      "Report",
      row("", "Example grant", "Budgeted (USD)", "Spent (USD)"),
      row("", "Example programme one"),
      row("1.1", "Example contests", "=SUM(C4:C5) -> 30", "=SUM(D4:D5) -> 25"),
      row("1.1.1", "Example prizes", "10", "10"),
      row("1.1.2", "Example postage", "20", "15"),
      row("1.X", "Example reserve", "5", "0"),
      row("", "Total", "=C3+C6 -> 35", "=D3+D6 -> 25"),
      row("", "Example programme two"),
      row("2.1", "Example camps", "7", "8"),
      row("", "Total", "=C9 -> 7", "=D9 -> 8"),
      row("", "Example programme three"),
      row("3.1", "Example books", "3", "2"),
      row("", "Total", "=C12 -> 3", "=D12 -> 2"),
      row("", "Expenses in USD", "=C7+C13+C10 -> 45", "=D7+D13+D10 -> 35"),
      row("", "", "=C14 -> 45"),
      row("", "Example grant's amount", "50")
    )
    Vector(sheet, sheet.withoutFormulas).foreach { of =>
      val all = read(of)
      all.funds.map(fund => fund.budgeted -> fund.spent) shouldBe Vector(sum("45") -> sum("35"))
      all.funds
        .flatMap(_.lines)
        .filter(_.under.isEmpty)
        .map(line => (line.name, line.budgeted, line.spent)) shouldBe Vector(
        ("Example programme one", sum("35"), sum("25")),
        ("Example programme two", sum("7"), sum("8")),
        ("Example programme three", sum("3"), sum("2"))
      )
      tree(all.funds.flatMap(_.lines)).take(5) shouldBe
        Vector(2 -> None, 3 -> Some(2), 4 -> Some(3), 5 -> Some(3), 6 -> Some(2))
      all.notRead shouldBe empty
      all.notes shouldBe Vector("Report: row 16: below the total, and not read")
    }
  }

  "The title of the workbook" should "name the fund, and a text left out be told" in {
    val sheet = grid(
      "Example",
      row("2026 Budget plan - Example (in USD)"),
      row("Example programme one"),
      row("Item", "Unit", "Total"),
      row("Example prizes", "", "100 USD"),
      row("Total", "", "100")
    )
    val all = read(sheet)
    all.funds.map(of => of.name -> of.currency) shouldBe
      Vector("2026 Budget plan - Example (in USD)" -> Some("USD"))
    all.notes shouldBe Vector("Example: row 2: a text above the headings, which is no line")
  }

  // Headings in one table, and copies of a sum.

  private val Inner = grid(
    "Report",
    row("", "Example grant", "Budgeted (USD)", "Spent (USD)"),
    row("", "Example programme one"),
    row("", "Example gaps"),
    row("1.1", "Example contests", "=SUM(C5:C6) -> 30", "=SUM(D5:D6) -> 25"),
    row("1.1.1", "Example prizes", "10", "10"),
    row("1.1.2", "Example postage", "20", "15"),
    row("", "Example others"),
    row("1.2", "Example lessons", "5", "4"),
    row("", "Total", "=C4+C8 -> 35", "=D4+D8 -> 29"),
    row("", "Example programme two"),
    row("", "Example camps"),
    row("2.1", "Example tents", "7", "8"),
    row("", "Total", "=C12 -> 7", "=D12 -> 8"),
    row("", "Expenses in USD", "=C9+C13 -> 42", "=D9+D13 -> 37")
  )

  "Programmes with headings inside them, in one table" should "hold these headings" in {
    val named = Inner
      .having("B9", SheetCell("Total example programme one", None, None))
      .having("B13", SheetCell("Total example programme two", None, None))
    Vector(Inner, Inner.withoutFormulas, named, named.withoutFormulas).foreach { sheet =>
      val all = read(sheet)
      tree(all.funds.flatMap(_.lines)) shouldBe Vector(
        2 -> None,
        3 -> Some(2),
        4 -> Some(3),
        5 -> Some(4),
        6 -> Some(4),
        7 -> Some(2),
        8 -> Some(7),
        10 -> None,
        11 -> Some(10),
        12 -> Some(11)
      )
      all.funds.flatMap(_.lines).filter(_.under.isEmpty).map(of => of.budgeted -> of.spent) shouldBe
        Vector(sum("35") -> sum("29"), sum("7") -> sum("8"))
      all.notes shouldBe empty
    }
  }

  /** Two programmes under one heading, with their numbers and those of their lines, if any. */
  private def under(heading: String, one: String, two: String, parts: Vector[String]): Sheet =
    grid(
      "Report",
      row("", "Example grant", "Budgeted (USD)", "Spent (USD)"),
      row("", heading),
      row(one, "Example programme one"),
      row(parts(0), "Example contests", "10", "9"),
      row(parts(1), "Example lessons", "20", "18"),
      row("", "Total", "=C4+C5 -> 30", "=D4+D5 -> 27"),
      row(two, "Example programme two"),
      row(parts(2), "Example camps", "7", "8"),
      row("", "Total", "=C8 -> 7", "=D8 -> 8"),
      row("", "Expenses in USD", "=C6+C9 -> 37", "=D6+D9 -> 35")
    )

  "A heading over all programmes" should "be none of them, and be told where it is no section" in {
    val numbers = Vector(
      ("", "", Vector("", "", "")),
      ("", "", Vector("1.1", "1.2", "2.1")),
      ("1", "2", Vector("1.1", "1.2", "2.1")),
      ("1", "2", Vector("", "", ""))
    )
    val told = Vector("Report: row 2: a heading over those below it, which is no line")
    val headings = Vector("EXPENSES", "EXPENSES 2026", "Expenses 2026 (in USD)", "Expenses, USD")
      .map(_ -> Vector.empty) ++ Vector("Programmes", "Programme expenses").map(_ -> told)
    for
      (heading, notes) <- headings
      (one, two, parts) <- numbers
      sheet = under(heading, one, two, parts)
      each <- Vector(sheet, sheet.withoutFormulas)
    do
      withClue(s"$heading, $one, $parts: ") {
        val all = read(each)
        val lines = all.funds.flatMap(_.lines)
        tree(lines) shouldBe
          Vector(3 -> None, 4 -> Some(3), 5 -> Some(3), 7 -> None, 8 -> Some(7))
        lines.filter(_.under.isEmpty).map(of => of.budgeted -> of.spent) shouldBe
          Vector(sum("30") -> sum("27"), sum("7") -> sum("8"))
        all.funds.map(_.budgeted) shouldBe Vector(sum("37"))
        all.notes shouldBe notes
      }
  }

  it should "leave the programmes their own headings" in {
    val sheet = Inner
      .copy(cells =
        Inner.cells
          .filterNot((at, _) => at.row == 0)
          .map((at, cell) => CellRef(at.column, at.row + 1) -> cell) ++ Inner.cells.filter(
          (at, _) => at.row == 0
        )
      )
      .withoutFormulas
      .having("B2", SheetCell("Programmes", None, None))
    val all = read(sheet)
    val lines = all.funds.flatMap(_.lines)
    lines.filter(_.under.isEmpty).map(of => of.at -> of.budgeted) shouldBe
      Vector(3 -> sum("35"), 11 -> sum("7"))
    all.notes shouldBe Vector("Report: row 2: a heading over those below it, which is no line")
  }

  it should "be the programme where there is one group alone" in {
    val sheet = grid(
      "Example",
      row("", "Item", "Unit", "Total"),
      row("", "Example programme"),
      row("", "Example gaps"),
      row("1.1", "Example contests", "", "10"),
      row("", "Total", "", "=D4 -> 10")
    )
    Vector(sheet, sheet.withoutFormulas).foreach { of =>
      tree(read(of).funds.flatMap(_.lines)) shouldBe Vector(2 -> None, 3 -> Some(2), 4 -> Some(3))
      read(of).notes shouldBe empty
    }
  }

  "A copy of another line's sum" should "not hold this line, without numbers either" in {
    val sheet = grid(
      "Report",
      TemplateHead,
      row("Travel", "Example train out", "", "", "", "10", "=SUM(F2:F4) -> 28"),
      row("Travel", "Example train back", "", "", "", "=F2 -> 10"),
      row("Venue", "Example hall", "", "", "", "8")
    )
    tree(read(sheet).funds.flatMap(_.lines)) shouldBe
      Vector(2 -> None, 2 -> Some(2), 3 -> Some(2), 4 -> None, 4 -> Some(4))
    val plan = grid(
      "Example",
      row("Item", "Unit", "Total"),
      row("Example train out", "", "10"),
      row("Example train back", "", "=$C$2 -> 10"),
      row("Example hall", "", "5"),
      row("Total", "", "=SUM(C2:C4) -> 25")
    )
    tree(read(plan).funds.flatMap(_.lines)) shouldBe Vector(2 -> None, 3 -> None, 4 -> None)
  }

  // Sums that do not add up.

  private def parted(own: String, part: String, total: String): Sheet = grid(
    "Example",
    row("", "Item", "Budgeted (USD)", "Spent (USD)"),
    row("1", "Example contests", own, "9"),
    row("1.1", "Example prizes", "10", "9"),
    row("1.2", "Example postage", part, "0"),
    row("", "Total", total, "9")
  )

  "Sums that do not add up" should "be told with both, for a line and for the fund" in {
    readAsIs(parted("40", "20", "50")).notes shouldBe Vector(
      "Example: row 2: 40 budgeted, while its lines add up to 30",
      "Example: row 5: 50 budgeted, while its lines add up to 40"
    )
    withClue("spent apart:") {
      readAsIs(parted("30", "20", "30").having("D4", SheetCell("2", None, None))).notes shouldBe
        Vector("Example: row 2: 9 spent, while its lines add up to 11")
    }
    withClue("by the rounding:")(readAsIs(parted("30.9", "20", "30")).notes shouldBe empty)
    withClue("by a whole one:")(readAsIs(parted("31", "20", "31")).notes should have size 1)
  }

  it should "not be told where the sum of a line is not known" in {
    readAsIs(parted("40", "", "40")).notes shouldBe empty
    readAsIs(parted("40", "about 20", "40")).notes shouldBe empty
  }

  it should "be told of a total beside the lines, of revenues, and of parts without numbers" in {
    readAsIs(Application.having("G4", SheetCell("500", None, None))).notes shouldBe Vector(
      "Application: beside the lines: 500 budgeted, while its lines add up to 480"
    )
    readAsIs(Plan.having("F7", SheetCell("900", None, None))).notes shouldBe
      Vector("Example budget: row 7: 900 budgeted, while its lines add up to 1000")
    readAsIs(
      grid(
        "Example",
        row("", "Item", "Unit", "Total"),
        row("1", "Example contests", "", "30"),
        row("", "Example prizes", "", "10"),
        row("", "Example postage", "", "20"),
        row("2", "Example lessons", "", "10"),
        row("", "Total", "", "40")
      )
    ).notes shouldBe Vector("Example: row 6: 40 budgeted, while its lines add up to 70")
  }

  "Programmes with a table each that nothing adds up" should "be told as funds" in {
    val head = row("Item", "Unit", "Total")
    val all = read(
      grid(
        "Example",
        row("2026 Budget (in USD)"),
        Empty,
        row("Example programme one"),
        head,
        row("Example prizes", "", "10"),
        row("Total", "", "10"),
        row("Example programme two"),
        head,
        row("Example room", "", "20"),
        row("Total", "", "20")
      )
    )
    all.funds.map(_.name) shouldBe Vector("Example programme one", "Example programme two")
    all.notes shouldBe Vector(
      "Example: read as 2 funds, since no line adds up the totals of its tables",
      "Example: row 1: the title of the workbook, which is that of none of the funds"
    )
  }

  // The template in two currencies.

  private val TwoMoneyHead = row(
    "Expense type",
    "Details",
    "Unit",
    "Number of units",
    "Unit Price (Local)",
    "Unit Price (USD)",
    "Expense Total (Local)",
    "Expense Total (USD)"
  )

  private val Lists = row("", "", "Expense type", "Currency codes")

  private def asked(label: String, code: String, times: Int): Sheet =
    def of(sum: Int): String = (sum * times).toString
    grid(
      "Application",
      row("Example conference: budget"),
      row(label, code) ++ row("", "", "", "", "", "", "", "", "EUR"),
      TwoMoneyHead ++ Lists,
      row("Travel", "Example train", "ticket", "2", of(5), "5", s"=D4*E4 -> ${of(10)}", "10") ++
        row("", "", "Travel", "USD"),
      row("Travel", "Example bus", "ticket", "1", of(4), "4", s"=D5*E5 -> ${of(4)}", "4") ++
        row("", "", "Venue", "XYZ"),
      row("Total travel", "", "", "", "", "", s"=G4+G5 -> ${of(14)}", "=H4+H5 -> 14"),
      row("", "Example helper", "hour", "3", of(2), "2", s"=D7*E7 -> ${of(6)}", "6") ++
        row("", "", "Staff"),
      row("Total Staff costs", "", "", "", "", "", s"=G7 -> ${of(6)}", "=H7 -> 6"),
      row("Total requested", "", "", "", "", "", s"=G6+G8 -> ${of(20)}", "=H6+H8 -> 20") ++
        row("", "", "Other", "ABC")
    )

  "A template in two currencies" should "be read in that of its headings" in {
    val all = read(asked("Local currency", "XYZ", 2))
    (all.notes, all.notRead) shouldBe (Vector.empty, Vector.empty)
    val lines = Vector(
      ReadLine(4, None, None, "Travel", sum("14"), None, None),
      ReadLine(4, Some(0), None, "Example train", sum("10"), None, None),
      ReadLine(5, Some(0), None, "Example bus", sum("4"), None, None),
      ReadLine(7, Some(4), None, "Example helper", sum("6"), None, None),
      ReadLine(8, None, None, "Staff costs", sum("6"), None, None)
    )
    val name = "Example conference: budget"
    all.funds shouldBe Vector(
      ReadFund(name, Some("USD"), Some("XYZ"), None, Vector.empty, lines, sum("20"), None)
    )
    withClue("without formulas:") {
      read(asked("Local currency", "XYZ", 2).withoutFormulas) shouldBe all
    }
    val withoutLocal = all.copy(funds = all.funds.map(_.copy(local = None)))
    withClue("where the local money is the same:") {
      read(asked("Local currency", "USD", 1)) shouldBe withoutLocal
    }
    withClue("and has other sums:") {
      read(
        asked("Local currency", "USD", 1).having("G5", SheetCell("9", None, None))
      ).notes shouldBe
        Vector("Application!G5: 4 USD and 9 USD should be one sum")
    }
    withClue("where the currency's cell has the fund's alone:") {
      read(asked("Currency", "USD", 1)) shouldBe withoutLocal
      read(asked("Currency", "USD", 2)) shouldBe withoutLocal
        .copy(notes = Vector("Application!G3: which money the local one is, is not told"))
    }
  }

  "A template's report" should "have the whole total beside its first line alone" in {
    val sheet = grid(
      "Report",
      row("Example conference: report"),
      Empty,
      row("Expense type", "Details", "Date", "Receipt") ++
        row("Amount (Local)", "Amount (USD)", "Notes", "", "Total spent (Local)") ++
        row("Total spent (USD)"),
      row("Travel", "Example train", "", "", "20", "10", "", "", "=SUM(E4:E9) -> 44") ++
        row("=SUM(F4:F9) -> 22"),
      row("Travel", "Example bus", "", "", "8", "4"),
      row("Venue", "Example hall", "", "", "16", "8", "Paid late")
    )
    val all = read(sheet)
    read(sheet.withoutFormulas) shouldBe all
    all.notRead shouldBe empty
    all.notes shouldBe Vector("Report!E3: which money the local one is, is not told")
    all.form shouldBe BudgetForm.FundTemplate
    all.funds.map(of => (of.currency, of.budgeted, of.spent)) shouldBe
      Vector((Some("USD"), sum("22"), None))
    all.funds.flatMap(_.lines) shouldBe Vector(
      ReadLine(4, None, None, "Travel", None, None, None),
      ReadLine(4, Some(0), None, "Example train", sum("10"), None, None),
      ReadLine(5, Some(0), None, "Example bus", sum("4"), None, None),
      ReadLine(6, None, None, "Venue", None, None, None),
      ReadLine(6, Some(3), None, "Example hall", sum("8"), None, Some("Paid late"))
    )
  }

  // Lines that a sum leaves out.

  private def leftOut(last: String): Sheet = grid(
    "Example",
    row("", "Item", "Budgeted (USD)", "Spent (USD)"),
    row("1.3", "Example contests", "=C3+C6 -> 40", "=D3+D6 -> 30"),
    row("1.3.1", "Example photo contest", "30", "20"),
    row("1.3.1-6", "Example prizes", "10", "5"),
    row("1.3.7", "Example jury", "20", last),
    row("1.3.2", "Example article contest", "10", "10"),
    row("", "Total", "=C2 -> 40", "=D2 -> 30")
  )

  "Lines that a sum leaves out" should "stand under the line above whose sum they are" in {
    val all = read(leftOut("15"))
    tree(all.funds.flatMap(_.lines)) shouldBe
      Vector(2 -> None, 3 -> Some(2), 4 -> Some(3), 5 -> Some(3), 6 -> Some(2))
    all.funds.flatMap(_.lines.flatMap(_.number)) should contain("1.3.1-6")
    all.notes shouldBe empty
  }

  it should "stand at the top, and be told, where one of its sums differs" in {
    val all = readAsIs(leftOut("14"))
    tree(all.funds.flatMap(_.lines)) shouldBe
      Vector(2 -> None, 3 -> Some(2), 4 -> None, 5 -> None, 6 -> Some(2))
    all.notes shouldBe Vector(
      "Example: rows 4, 5: not taken by any sum of the sheet",
      "Example: row 7: 40 budgeted, while its lines add up to 70",
      "Example: row 7: 30 spent, while its lines add up to 49"
    )
  }

  // Neither.

  "A workbook without a budget" should "be told so" in {
    val unknown = Left(FormProblem.Unknown(BudgetForm.values.toVector.map(_.text)))
    BudgetForms.read(Vector.empty, Year) shouldBe unknown
    BudgetForms.read(
      Vector(grid("Example", row("Participants", "Total"), row("Example lesson", "5"))),
      Year
    ) shouldBe unknown
    withClue("a form that nobody has filled in:") {
      BudgetForms.read(
        Vector(grid("Example", PlanHead, row("", "", "", "", "", "0"))),
        Year
      ) shouldBe
        unknown
    }
  }

  "A sheet that is too large" should "be told beside the one that is read" in {
    val large = Sheet(
      "Large",
      Vector.tabulate(50_001)(at => CellRef(0, at) -> SheetCell("x", None, None)).toMap
    )
    told(read(large, Plan)) shouldBe Vector("Large" -> "large-sheet")
    withClue("alone:") {
      BudgetForms.read(Vector(large), Year) shouldBe Left(FormProblem.TooLarge(Vector("Large")))
    }
  }
