package ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet

import scala.concurrent.duration.*

import org.scalatest.concurrent.TimeLimits.failAfter
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.FundReport
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{
  CellRange,
  CellRef,
  Sheet,
  SheetCell
}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A tab with a row for each programme in its real form, with made-up names and figures. */
class ProgrammeSheetSpec extends AnyFlatSpec with Matchers:

  /** A tab of these rows. A cell that begins with `=` is a formula, its value after ` -> `. */
  private def grid(name: String, rows: Vector[String]*): Sheet =
    val cells = for
      (row, at) <- rows.toVector.zipWithIndex
      (text, column) <- row.zipWithIndex
      if text.nonEmpty
    yield CellRef(column, at) -> (text match
      case Formula(formula, value) => SheetCell(value, Some(formula), None)
      case value                   => SheetCell(value, None, None))
    Sheet(name, cells.toMap)

  private val Formula = "=(.*) -> (.*)".r

  private def row(cells: String*): Vector[String] = cells.toVector
  private val Empty = Vector.empty[String]

  private val Head = row(
    "",
    "Editors (new)",
    "Editors (total)",
    "Participants (total, editors + non-editor participants)",
    "Wikipedia: created",
    "Commons: created",
    "Content pages (total)",
    "Organizers (volunteers + staff)",
    "Comment"
  )

  /** Rows as a spreadsheet numbers them: the first is 1. */
  private val Rows = Vector(
    Head,
    row(
      "Grand total",
      "=SUM(B9+B14) -> 80",
      "=C9+C14 -> 510",
      "710",
      "=SUM(E9+E14) -> 90",
      "7",
      "97",
      "20"
    ),
    row("Example contests"),
    row("Example articles", "10", "100", "150", "30", "", "30", "3", "a note"),
    row("Example photos", "20", "200", "220", "5", "7", "12", "4"),
    row("Example grants", "", "0", "0", "20", "", "20", "5"),
    row("Example libraries", "40", "50", "60", "9", "", "9", "6"),
    row(
      "Preliminary total",
      "=SUM(B4:B6)-B5 -> 10",
      "350",
      "430",
      "=SUM(E4:E7) -> 64",
      "7",
      "71",
      "=SUM(H4:H7) -> 18"
    ),
    row(
      "Total",
      "=ROUND(B8*0.9, -1) -> 10",
      "=B9+C8 -> 320",
      "390",
      "=E8 -> 64",
      "7",
      "71",
      "=ROUND(H8*0.65, -1) -> 10"
    ),
    Empty,
    row("Example lessons:"),
    row("Example courses", "70", "190", "320", "26", "", "26", "9"),
    row("Preliminary total", "=SUM(B12:B12) -> 70", "190", "320", "26", "", "26", "9"),
    row("Total", "=ROUND(B13*1, -1) -> 70", "190", "320", "26", "", "26", "10")
  )

  /** A cell as a formula names it. */
  private val CellName = "([A-H])([0-9]+)".r

  private val Results = grid("2025 Results", Rows*)

  private def read(sheet: Sheet): Option[Reading] =
    ProgrammeSheet.read(Document.Grid(sheet), 2025)

  private def reading(sheet: Sheet): Reading = read(sheet).getOrElse(fail("not of this form"))

  private def told(sheet: Sheet): Vector[(String, String)] =
    reading(sheet).notRead.map(of => of.place -> of.why)

  private def of(sheet: Sheet, level: Level, metric: String): Vector[(String, Long)] =
    reading(sheet).figures
      .filter(figure => figure.level == level && figure.metric == metric)
      .map(figure => figure.name -> figure.figure)

  private def at(sheet: Sheet, cell: String): PublishedFigure =
    val place = s"${sheet.name}!$cell"
    reading(sheet).figures.find(_.place == place).getOrElse(fail(s"nothing read at $place"))

  private def ref(cell: String): CellRef = CellRef.read(cell).getOrElse(fail(s"no cell $cell"))

  extension (sheet: Sheet)
    private def having(cell: String, value: String): Sheet =
      sheet.copy(cells = sheet.cells.updated(ref(cell), SheetCell(value, None, None)))
    private def formula(cell: String, formula: String): Sheet =
      sheet.copy(cells = sheet.cells.updatedWith(ref(cell))(_.map(_.copy(formula = Some(formula)))))
    private def comment(cell: String, text: String): Sheet =
      sheet.copy(cells =
        sheet.cells.updatedWith(ref(cell))(of =>
          Some(of.getOrElse(SheetCell("", None, None)).copy(comment = Some(text)))
        )
      )
    private def merging(range: String): Sheet =
      sheet.copy(merged = sheet.merged ++ CellRange.read(range))

    /** The formula of a program that does not calculate. */
    private def uncalculated(cell: String): Sheet =
      sheet.copy(cells = sheet.cells.updatedWith(ref(cell))(_.map(_.copy(value = ""))))
    private def withoutRows(rows: Int*): Sheet =
      sheet.copy(cells = sheet.cells.filterNot((at, _) => rows.contains(at.row + 1)))

  private def names(rows: String*)(without: String*): PublishedSum =
    PublishedSum(rows.toVector, without.toVector, None, None)

  "A sheet by programme" should "give the figures of the year, the directions and their rows" in {
    val whole = reading(Results)
    whole.form shouldBe ProgrammeSheet.name
    whole.notRead shouldBe empty
    whole.sheets shouldBe empty
    whole.figures.map(_.part).distinct shouldBe Vector(Part.Result)
    of(Results, Level.Year, "new_editors") shouldBe Vector("" -> 80L)
    of(Results, Level.Direction, "new_editors") shouldBe
      Vector("Example contests" -> 10L, "Example lessons" -> 70L)
    of(Results, Level.Rows, "organisers") shouldBe
      Vector("Example contests" -> 18L, "Example lessons" -> 9L)
    of(Results, Level.Programme, "pages_created:wikipedia") shouldBe Vector(
      "Example articles" -> 30L,
      "Example photos" -> 5L,
      "Example grants" -> 20L,
      "Example libraries" -> 9L,
      "Example courses" -> 26L
    )
    of(Results, Level.Programme, "files") shouldBe Vector("Example photos" -> 7L)
    whole.figures.map(_.metric).distinct should contain theSameElementsAs Vector(
      "new_editors",
      "editors",
      "participants",
      "pages_created:wikipedia",
      "files",
      "organisers"
    )
    at(Results, "B12").direction shouldBe Some("Example lessons")
    at(Results, "B14").direction shouldBe Some("Example lessons")
    at(Results, "B2").direction shouldBe None
  }

  it should "say what a total takes and leaves out, by names" in {
    at(Results, "B8").sum shouldBe
      Some(names("Example articles", "Example photos", "Example grants")("Example photos"))
    at(Results, "E8").sum.map(_.rows) shouldBe Some(
      Vector("Example articles", "Example photos", "Example grants", "Example libraries")
    )
    at(Results, "B9").sum shouldBe
      Some(
        PublishedSum(Vector("Preliminary total"), Vector.empty, Some(BigDecimal("0.9")), Some(10))
      )
    at(Results, "E9").sum shouldBe Some(names("Preliminary total")())
    at(Results, "B2").sum shouldBe Some(names("Example contests", "Example lessons")())
  }

  it should "not say what a total takes that is typed, or that takes what is no row of its own" in {
    at(Results, "C8").sum shouldBe None
    at(Results, "C9").sum shouldBe None
    at(Results.formula("B13", "SUM(B7:B12)"), "B13").sum shouldBe None
    at(Results.formula("B13", "C12"), "B13").sum shouldBe None
    at(Results.formula("B2", "B8+B14"), "B2").sum shouldBe None
    at(Results.formula("B8", "AVERAGE(B4:B6)"), "B8").sum shouldBe None
    at(Results.formula("B8", "SUM(B3:B7)"), "B8").sum.map(_.rows.size) shouldBe Some(4)
    at(Results.formula("B12", "B4+B5"), "B12").sum shouldBe None
  }

  private val PlanHead = row(
    "Changes compared to 2024 plans",
    "",
    "Editors (returning)",
    "Editors (total)",
    "Non-editor participants",
    "Participants (total)",
    "Content pages (Wikipedia)",
    "Content pages (Commons)",
    "Content pages (total)",
    "Partnerships"
  )

  private val Plan = grid(
    "2025 Plan",
    PlanHead,
    row("", "Grand total", "9", "9", "2", "11", "1,500", "70", "1570", "3"),
    row("", "Example contests"),
    row("More", "Example articles", "9", "9", "2", "11", "1500", "70", "1570", "3"),
    row("", "Preliminary total", "=SUM(C4:C4) -> 9", "9", "2", "11", "1500", "70", "1570", "3"),
    row("", "Total", "9", "9", "2", "11", "1500", "70", "1570", "3")
  )

  it should "read a plan, its names in the second column and one column for a project's pages" in {
    val plan = reading(Plan)
    plan.notRead shouldBe empty
    plan.figures.map(_.part).distinct shouldBe Vector(Part.Target)
    plan.figures.filter(_.level == Level.Programme).map(of => of.metric -> of.figure) shouldBe
      Vector(
        "returning_editors" -> 9L,
        "editors" -> 9L,
        "non_editors" -> 2L,
        "participants" -> 11L,
        "pages:wikipedia" -> 1500L,
        "files" -> 70L,
        "partnerships" -> 3L
      )
    at(Plan, "C5").sum shouldBe Some(names("Example articles")())
    at(Plan, "G2").figure shouldBe 1500L
  }

  it should "join the comments of the cell, the row's name and the heading in this order" in {
    val commented =
      Results
        .comment("B1", "of the column")
        .comment("A5", "of the row")
        .comment("B5", "of the cell")
    at(commented, "B5").comment shouldBe Some("of the cell of the row of the column")
    at(commented, "B4").comment shouldBe Some("a note of the column")
    at(commented, "C5").comment shouldBe Some("of the row")
    at(commented, "C4").comment shouldBe Some("a note")
  }

  "The year and the part" should "be those of the tab's name" in {
    read(Results.copy(name = "2024 Results")) shouldBe None
    read(Results.copy(name = "2024-2025 Results")) shouldBe None
    reading(Results.copy(name = "Results")).figures.size shouldBe reading(Results).figures.size
    reading(Plan.copy(name = "2025 plan")).figures.map(_.part).distinct shouldBe
      Vector(Part.Target)
    read(Results.copy(name = "2025 Plan and results")) shouldBe None
  }

  it should "come from the columns of pages where the name does not tell the part" in {
    reading(Results.copy(name = "2025")).figures.head.part shouldBe Part.Result
    reading(Plan.copy(name = "2025")).figures.head.part shouldBe Part.Target
    read(Results.copy(name = "2025").having("E1", "Pages")) shouldBe None
  }

  it should "be told once where a title still has another year" in {
    val old = Results.having("A1", "Example metrics 2024").having("B1", "Editors (new) 2024")
    told(old) shouldBe Vector("2025 Results: headings" -> "they name 2024; read as 2025")
    reading(old).figures.map(_.figure) shouldBe reading(Results).figures.map(_.figure)
    val moved =
      Rows.map(_.map(CellName.replaceAllIn(_, of => s"${of.group(1)}${of.group(2).toInt + 1}")))
    val above = grid("2025 Results", row("Results of 2024") +: moved*)
    of(above, Level.Direction, "files") shouldBe of(Results, Level.Direction, "files")
    told(above) shouldBe Vector("2025 Results: headings" -> "they name 2024; read as 2025")
  }

  "Another document" should "not be of this form" in {
    ProgrammeSheet.read(Document.Page(PageTitle("Example"), "text"), 2025) shouldBe None
    read(Results.having("C1", "Editors")) shouldBe None
    read(Results.having("D1", "Participants")) shouldBe None
    read(Results.having("A2", "All").having("A9", "All").having("A14", "All")) shouldBe None
    read(Sheet("2025 Results", Map.empty)) shouldBe None
  }

  "A column" should "be told when two have one meaning, and read by neither" in {
    val twice = Results.having("I1", "Editors (new)").having("I4", "11")
    val why = "several columns have this meaning"
    told(twice) shouldBe Vector("2025 Results!B1" -> why, "2025 Results!I1" -> why)
    reading(twice).figures.map(_.metric) should not contain "new_editors"
  }

  it should "be told when the bot does not count its figures, or does not know them" in {
    val hours = Results.having("J1", "Example hours").having("J4", "11").having("K1", "Links")
    told(hours) shouldBe Vector("2025 Results!J1" -> Reason.ColumnUnknown.text)
    // The metric may stand under another wording, or without any.
    for heading <- Vector("Organisers (all)", "Content pages (Example)", "") do
      told(Results.having("J1", heading).having("J4", "11")) shouldBe
        Vector("2025 Results!J1" -> Reason.ColumnUnknown.text)
    told(Results.having("J1", "Organizers (new)").having("J4", "11")) shouldBe
      Vector("2025 Results!J1" -> Reason.ColumnNotCounted.text)
  }

  "A cell" should "be told when it holds no whole number, and give nothing when it is empty" in {
    val unclear = Results.having("B4", "10.5").having("C4", "~100").having("D4", "N/A")
    told(unclear) shouldBe Vector(
      "2025 Results!B4" -> "not a whole number",
      "2025 Results!C4" -> "not a whole number"
    )
    at(unclear, "B8").sum.map(_.rows.head) shouldBe Some("Example articles")
  }

  "A direction without a Total" should "have its rows read, and be told" in {
    val without = Results.withoutRows(9)
    told(without) shouldBe Vector("2025 Results!A3" -> """the direction has no row "Total"""")
    of(without, Level.Programme, "new_editors").size shouldBe 4
    of(without, Level.Rows, "new_editors").size shouldBe 2
    of(without, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
  }

  private val NoBounds =
    "it cannot be told where a direction begins, so its totals are not read"

  private val NotItsTotals =
    "its totals are not one preliminary total and one total below it, so they are not read"

  "Directions without totals between them" should "have their rows read, and be told once" in {
    val without = Results.withoutRows(8, 9)
    of(without, Level.Programme, "new_editors") shouldBe
      of(Results, Level.Programme, "new_editors")
    reading(without).figures.flatMap(_.direction) shouldBe empty
    told(without) shouldBe Vector("2025 Results!A11" -> NoBounds)
  }

  "A direction without a preliminary total" should "be told, and its total not read" in {
    val without = Results.having("A8", "Example maps").withoutRows(3)
    told(without) shouldBe Vector("2025 Results!A9" -> NotItsTotals)
    of(without, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    at(without, "B8").direction shouldBe None
    at(without, "B2").sum shouldBe None
    told(Results.withoutRows(8)) shouldBe Vector("2025 Results!A9" -> NotItsTotals)
  }

  "Totals below an empty row" should "be told and not read" in {
    val apart = Results.withoutRows(7)
    told(apart) shouldBe Vector("2025 Results!A8" -> NotItsTotals)
    of(apart, Level.Rows, "new_editors") shouldBe Vector("Example lessons" -> 70L)
  }

  "Two rows of one name" should "both be told in one direction, and neither read" in {
    val twice = Results.having("A7", "example  Articles")
    val why = "several rows of the direction have this name"
    told(twice) shouldBe Vector("2025 Results!A4" -> why, "2025 Results!A7" -> why)
    of(twice, Level.Programme, "new_editors").map((name, _) => name) shouldBe
      Vector("Example photos", "Example courses")
    at(twice, "B8").sum shouldBe None
  }

  it should "be read in two directions" in {
    val twice = Results.having("A12", "Example articles")
    told(twice) shouldBe empty
    at(twice, "B12").direction shouldBe Some("Example lessons")
  }

  "A row that may be a total, or has no name," should "be told and not read" in {
    val other = Results.having("A6", "Total of grants")
    told(other) shouldBe Vector(
      "2025 Results!A6" -> "it may be a total, and is not one that the bot knows",
      "2025 Results!A6" -> NoBounds
    )
    val unnamed = Results.having("A6", "")
    told(unnamed) shouldBe
      Vector("2025 Results!A6" -> "a row without a name", "2025 Results!A6" -> NoBounds)
    Vector(other, unnamed).foreach(sheet =>
      of(sheet, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    )
  }

  "The grand total" should "be told when there is none, or more than one" in {
    told(Results.withoutRows(2)) shouldBe
      Vector("2025 Results" -> """the sheet has no row "Grand total"""")
    val twice = Results.having("A16", "Grand total").having("B16", "80")
    told(twice).map((place, _) => place) shouldBe Vector("2025 Results!A2", "2025 Results!A16")
    reading(twice).figures.map(_.level) should not contain Level.Year
  }

  private val Ordered = "directions without a heading of their own are called by their order: "

  "A direction without a heading" should "be called by its order, and told" in {
    val without = Results.withoutRows(3)
    told(without) shouldBe Vector("2025 Results" -> s"${Ordered}direction 1")
    of(without, Level.Direction, "new_editors") shouldBe
      Vector("direction 1" -> 10L, "Example lessons" -> 70L)
    at(without, "B4").direction shouldBe Some("direction 1")
    at(without, "B2").sum shouldBe Some(names("direction 1", "Example lessons")())
  }

  it should "be so where the heading is a programme's name, or that of two directions" in {
    told(Results.having("A3", "Example grants")) shouldBe
      Vector("2025 Results" -> s"${Ordered}direction 1")
    told(Results.having("A11", "Example contests")) shouldBe
      Vector("2025 Results" -> s"${Ordered}direction 1, direction 2")
  }

  it should "be so where every total takes the name too, which may then be a programme" in {
    val taken = Vector("B", "E", "H").foldLeft(Results)((sheet, column) =>
      sheet.formula(s"${column}8", s"SUM(${column}3:${column}7)")
    )
    told(taken) shouldBe Vector("2025 Results" -> s"${Ordered}direction 1")
    at(taken, "B8").sum.map(_.rows.head) shouldBe Some("Example contests")
  }

  /** The third programme has a name alone. */
  private val Bare = Results.withoutRows(6).having("A6", "Example grants")

  "A name without figures among the rows" should "leave the totals unread" in {
    told(Bare) shouldBe Vector("2025 Results!A6" -> NoBounds)
    at(Bare, "B4").direction shouldBe None
    of(Bare, Level.Rows, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    of(Bare, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    at(Bare, "B2").sum shouldBe None
  }

  "Rows after an empty one" should "leave the totals unread" in {
    val apart = Results.withoutRows(6)
    told(apart) shouldBe Vector("2025 Results!A7" -> NoBounds)
    of(apart, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
  }

  "Rows right below a preliminary total" should "leave the next totals unread" in {
    val open = Results.having("A9", "Example maps")
    // What was the total is now a programme's row, with a formula of its own.
    told(open).map((place, _) => place) shouldBe
      Vector("2025 Results!A3", "2025 Results!B9", "2025 Results!A9")
    of(open, Level.Rows, "new_editors") shouldBe Vector("Example contests" -> 10L)
    of(open, Level.Direction, "new_editors") shouldBe empty
    at(open, "B12").direction shouldBe None
  }

  "A total without rows or a heading" should "be told and not read" in {
    val more = Results.having("A16", "Example maps").having("A17", "Total").having("B17", "80")
    told(more) shouldBe Vector("2025 Results!A17" -> "a total without rows of its own")
    told(Results.having("A16", "Total").having("B16", "80")) shouldBe
      Vector("2025 Results!A13" -> NotItsTotals)
  }

  "Totals that follow each other" should "be told once, and none of them read" in {
    val more = Results.having("A10", "Total 2025").having("B10", "30")
    told(more) shouldBe Vector("2025 Results!A8" -> NotItsTotals)
    of(more, Level.Rows, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    of(more, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
  }

  "A total named by another year" should "be told and not read" in {
    val old = Results.having("A9", "Total 2024").having("A2", "Grand total 2024")
    told(old).toSet shouldBe Set(
      "2025 Results!A9" -> "a total of another year",
      "2025 Results!A2" -> "a total of another year"
    )
    of(old, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    reading(old).figures.map(_.level) should not contain Level.Year
    told(Results.having("A9", "Total 2025")) shouldBe empty
  }

  "Totals above their rows" should "be told and given to no direction" in {
    val above = grid(
      "2025 Results",
      Head,
      row("Grand total", "=B4+B8 -> 80"),
      row("Preliminary total", "=SUM(B5:B6) -> 30"),
      row("Total", "=B3 -> 30"),
      row("Example articles", "10"),
      row("Example photos", "20"),
      row("Preliminary total", "=SUM(B9:B9) -> 50"),
      row("Total", "=B7 -> 50"),
      row("Example courses", "50")
    )
    reading(above).figures.map(_.level).toSet shouldBe Set(Level.Year, Level.Programme)
    reading(above).figures.flatMap(_.direction) shouldBe empty
    told(above).map((place, _) => place) should contain allOf
      ("2025 Results!A3", "2025 Results!A7", "2025 Results!A9")
  }

  "Text between the two totals" should "take the total to no other direction" in {
    val unheaded = Results.withoutRows(3, 11)
    val moved = unheaded.copy(cells = unheaded.cells.map { (at, cell) =>
      if at.row < 8 then at -> cell
      else
        at.copy(row = at.row + 1) -> cell.copy(formula =
          cell.formula.map(
            CellName.replaceAllIn(
              _,
              of =>
                val row = of.group(2).toInt
                s"${of.group(1)}${if row < 9 then row else row + 1}"
            )
          )
        )
    })
    val text = moved.having("A9", "Counted by hand")
    of(text, Level.Rows, "new_editors") shouldBe Vector("direction 1" -> 10L)
    of(text, Level.Direction, "new_editors") shouldBe empty
    at(text, "B13").direction shouldBe None
    told(text).map((place, _) => place) shouldBe
      Vector("2025 Results", "2025 Results!A4", "2025 Results!A10", "2025 Results!A13")
  }

  "A direction after one that is not sure" should "have no number, but its own heading" in {
    at(Bare, "B14").name shouldBe "Example lessons"
    val unheaded = Bare.withoutRows(11)
    of(unheaded, Level.Direction, "new_editors") shouldBe empty
    at(unheaded, "B12").direction shouldBe None
    told(unheaded).lastOption shouldBe Some(
      "2025 Results!A12" ->
        "it cannot be told which direction this is, so its totals are not read"
    )
  }

  "A heading that is written as a number of the bot" should "be no name" in {
    of(Results.having("A3", "Direction 2"), Level.Direction, "new_editors") shouldBe
      Vector("direction 1" -> 10L, "Example lessons" -> 70L)
  }

  "A formula without its value" should "be told, and not be passed over in a sum" in {
    val lacking = "a formula without its value"
    val empty = Results.uncalculated("B8")
    told(empty) shouldBe Vector("2025 Results!B8" -> lacking)
    at(empty, "B9").sum.map(_.rows) shouldBe Some(Vector("Preliminary total"))
  }

  "A second row of headings" should "end what is read, and be told" in {
    val both = Results
      .having("B16", "Editors (total)")
      .having("C16", "Participants (total)")
      .having("D16", "Editors (new)")
      .having("A17", "Example maps")
      .having("B17", "500")
    told(both) shouldBe
      Vector("2025 Results!A16" -> "a second table, of which nothing is read")
    reading(both).figures.map(_.place) shouldBe reading(Results).figures.map(_.place)
    told(Results.having("D16", "Editors (new)")).size shouldBe 1
  }

  it should "end what is read though the bot knows none of them" in {
    val second = "a second table, of which nothing is read"
    val places = reading(Results).figures.map(_.place)
    val nameless = Results
      .having("B16", "Hours")
      .having("C16", "Budget 2025")
      .having("A17", "Example maps")
      .having("B17", "500")
    val named = nameless.having("A16", "Activity")
    Vector(nameless, named).foreach { both =>
      told(both) shouldBe Vector("2025 Results!A16" -> second)
      reading(both).figures.map(_.place) shouldBe places
    }
  }

  it should "not be words in place of a programme's figures, or below the headings" in {
    val second = "a second table, of which nothing is read"
    val words = Vector(
      Results.having("B5", "later").having("C5", "Later").having("E5", "").having("H5", ""),
      Results.having("B5", "later").having("C5", "unknown"),
      Results.having("B5", "#REF!").having("C5", "#NAME?").having("E5", "").having("H5", ""),
      Results.having("B5", "n/a").having("C5", "-").having("E5", "").having("H5", ""),
      Results.having("A2", "").having("B2", "all new ones").having("C2", "all of them")
    )
    words.foreach { sheet =>
      told(sheet).map((_, why) => why) should not contain second
      at(sheet, "B12").figure shouldBe 70L
    }
  }

  it should "not be a comment that says only a metric's name" in {
    val said =
      Results.having("I12", "Editors (new)").having("I4", "Organizers (volunteers + staff)")
    told(said) shouldBe empty
    reading(said).figures.map(_.place) shouldBe reading(Results).figures.map(_.place)
  }

  "The sheet's own comments" should "stand after those of the row's name, each once" in {
    val said = Results
      .comment("B1", "of the column")
      .comment("A4", "of the row")
      .comment("B4", "of the cell")
    at(said, "B4").comment shouldBe Some("of the cell of the row a note of the column")
    at(Results.comment("B4", "a note"), "B4").comment shouldBe Some("a note")
    at(Results.having("I1", "Comments"), "B4").comment shouldBe Some("a note")
    at(Results, "B5").comment shouldBe None
  }

  "The formula of a programme's people" should "be told when the bot does not follow it" in {
    val own = Results
      .formula("B4", "SUM(C4)-D4")
      .formula("C4", "7+3 - 1")
      .formula("D4", "ROUND(B4+C4,0)")
      .formula("H4", "ROUND(G4*0.3,0)")
    told(own) shouldBe empty
    for formula <- Vector(
        "C4*0.3",
        "ROUND(D4*0.3,-1)",
        "ROUND(D4,-1)",
        "100/3",
        "B4+5",
        "AVERAGE(B1:B2)"
      )
    do
      withClue(formula) {
        told(Results.formula("C4", formula)) shouldBe
          Vector("2025 Results!C4" -> Reason.OwnFormula.text)
      }
    at(Results.formula("C4", "D4*0.3"), "C4").figure shouldBe 100
  }

  "A total of the year with another" should "be told and not read" in {
    val both = Results.having("A2", "Grand total (2024, 2025)").having("A9", "Total (2024, 2025)")
    told(both).toSet shouldBe Set(
      "2025 Results!A9" -> "a total of another year",
      "2025 Results!A2" -> "a total of another year"
    )
    reading(both).figures.map(_.level) should not contain Level.Year
  }

  "A merged cell" should "be told where it has a figure, and be no name of several rows" in {
    val merged = "the cell is merged with others"
    told(Results.merging("B4:B5")).filter((_, why) => why == merged) should contain(
      "2025 Results!B4" -> merged
    )
    told(Results.merging("D4:E4")) shouldBe
      Vector("2025 Results!D4" -> merged, "2025 Results!E4" -> merged)
    told(Results.merging("A6:A7")).map((place, _) => place) shouldBe
      Vector("2025 Results!A6", "2025 Results!A7", "2025 Results!A6")
    told(Results.merging("A3:H3")) shouldBe empty
  }

  it should "be told of a cell that is empty in the file, as the first has its figure" in {
    val merged = "the cell is merged with others"
    def without(sheet: Sheet, cells: String*) = sheet.copy(cells = sheet.cells -- cells.map(ref))
    told(without(Results.merging("D4:E4"), "E4")) shouldBe
      Vector("2025 Results!D4" -> merged, "2025 Results!E4" -> merged)
    told(without(Results.merging("D4:D5"), "D5")) shouldBe
      Vector("2025 Results!D4" -> merged, "2025 Results!D5" -> merged)
    // Nothing is hidden where the first has no figure, or is the row's name.
    told(without(Results.merging("D4:E4"), "D4", "E4")) shouldBe empty
    told(without(Results.merging("A4:B4"), "B4")) shouldBe empty
  }

  it should "be no heading of its first column alone" in {
    val wide = Results.merging("B1:C1")
    told(wide).map((place, _) => place) should contain("2025 Results!B1")
    reading(wide).figures.map(_.metric) should not contain "new_editors"
  }

  "A row that says of its figures that there are none" should "be a programme, not a heading" in {
    val none = Results.withoutRows(3).having("B4", "-").having("C4", "N/A")
    val bare = none.copy(cells =
      none.cells.filterNot((at, _) => at.row == ref("A4").row && at.column > ref("C4").column)
    )
    told(bare) shouldBe Vector("2025 Results" -> s"${Ordered}direction 1")
    at(bare, "B8").sum.map(_.rows.size) shouldBe Some(3)
  }

  "The names' column" should "be the one with the grand total where two have totals" in {
    told(Plan.having("A4", "Total")) shouldBe empty
    val unclear = Plan.having("A4", "Grand total")
    reading(unclear).figures shouldBe empty
    told(unclear) shouldBe Vector("2025 Plan" -> "several columns name totals")
  }

  "A column that is not known" should "be told for figures that are no whole numbers too" in {
    told(Results.having("J1", "Example hours").having("J4", "~100").having("K4", "1.5")) shouldBe
      Vector(
        "2025 Results!J1" -> Reason.ColumnUnknown.text,
        "2025 Results!K1" -> Reason.ColumnUnknown.text
      )
  }

  "The part of the tab's name" should "be told where the columns are those of the other" in {
    told(Results.copy(name = "2025 Plan")) shouldBe
      Vector("2025 Plan: headings" -> "its columns are those of results; read as a plan")
  }

  "A sheet made to be slow" should "be read within bounds" in {
    val many = grid("2025 Results", Rows.take(2)*)
    val totals = for
      at <- (0 until 3000).toVector
      (name, below) <- Vector(s"n$at", "Preliminary total", "Total").zipWithIndex
      (letter, column) <- Vector("A", "B", "C", "D", "E").zipWithIndex
      sum = Option.when(below > 0 && column > 0)(s"SUM(${letter}3:${letter}10002)")
    yield CellRef(column, 2 + at * 3 + below) ->
      SheetCell(if column == 0 then name else "1", sum, None)
    val long = "x" * 1_000_000
    val texts = (0 until 5000).map(at => CellRef(9, at) -> SheetCell(long, None, Some(long)))
    failAfter(30.seconds) {
      val slow = many.copy(cells = many.cells ++ totals)
      told(slow).count((_, why) => why.startsWith("the formulas of its totals")) shouldBe 1
      val wide = Results.copy(cells = texts.toMap ++ Results.cells)
      reading(wide).figures.size shouldBe reading(Results).figures.size
      val loud = many
        .copy(cells = many.cells ++ totals.map((at, cell) => at -> cell.copy(formula = None)))
        .comment("B1", "x" * 32_767)
        .comment("B2", "of the cell")
      told(loud).count((_, why) => why.startsWith("it has more comments")) shouldBe 1
      // Far more letters than an Int counts.
      val louder = loud.comment("B1", long).comment("C1", long)
      reading(louder).figures.count(_.comment.contains(long)) should be < 11
      val headings = (0 until 9000).map(at =>
        CellRef(if at % 2 == 0 then 0 else 1, 2 + at) -> SheetCell(s"$at", None, None)
      )
      val below = totals.map((at, cell) => at.copy(row = at.row + 9000) -> cell)
      told(many.copy(cells = many.cells ++ headings ++ below)) should not be empty
    }
  }

  it should "be told when it has far more cells than any table of programmes" in {
    val cells = (0 until 50_001).map(at => CellRef(12, at) -> SheetCell("x", None, None))
    val large = Results.copy(cells = Results.cells ++ cells)
    told(large) shouldBe Vector(
      "2025 Results" -> "the sheet is too large, so nothing of it is read"
    )
    reading(large).figures shouldBe empty
    read(large.copy(name = "2024 Results")) shouldBe None
    read(large.copy(name = "Answers")) shouldBe None
    read(large.copy(name = "2025 answers")) shouldBe None
  }

  "Text below the table" should "be no direction" in {
    told(Results.having("A17", "Made for example.org")) shouldBe empty
  }

  "The forms" should "have this one among them" in {
    PublishedForm.read(Document.Grid(Results), 2025).map(_.form) shouldBe
      Right(ProgrammeSheet.name)
    PublishedForm.read(Document.Grid(Results), 2024) shouldBe
      Left(FormProblem.Unknown(Vector(FundReport.name, ProgrammeSheet.name)))
  }
