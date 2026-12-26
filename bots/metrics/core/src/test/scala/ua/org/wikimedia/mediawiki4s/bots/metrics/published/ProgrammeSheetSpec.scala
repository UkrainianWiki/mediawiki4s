package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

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
    at(commented, "B5").comment shouldBe Some("of the cell\nof the row\nof the column")
    at(commented, "B4").comment shouldBe Some("of the column")
    at(commented, "C5").comment shouldBe Some("of the row")
    at(commented, "C4").comment shouldBe None
  }

  "The year and the part" should "be those of the tab's name" in {
    read(Results.copy(name = "2024 Results")) shouldBe None
    read(Results.copy(name = "2024-2025 Results")) shouldBe None
    reading(Results.copy(name = "Results")).figures.size shouldBe reading(Results).figures.size
    reading(Results.copy(name = "2025 plan")).figures.map(_.part).distinct shouldBe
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
    ProgrammeSheet.read(Document.Page("Example", "text"), 2025) shouldBe None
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

  it should "be told when the bot does not count its figures" in {
    told(Results.having("J1", "Example hours").having("J4", "11").having("K1", "Links")) shouldBe
      Vector("2025 Results!J1" -> "the bot does not count this column")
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
    of(Results.withoutRows(8, 9), Level.Programme, "new_editors") shouldBe
      of(Results, Level.Programme, "new_editors")
    at(Results.withoutRows(8, 9), "B4").direction shouldBe Some("Example contests")
    at(Results.withoutRows(8, 9), "B12").direction shouldBe Some("Example lessons")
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
    told(Results.having("A6", "Total of grants")) shouldBe
      Vector("2025 Results!A6" -> "it may be a total, and is not one that the bot knows")
    val unnamed = Results.having("A6", "")
    told(unnamed) shouldBe Vector("2025 Results!A6" -> "a row without a name")
    at(unnamed, "B8").sum.map(_.rows.size) shouldBe Some(2)
    at(unnamed, "E8").sum shouldBe None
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

  "A name without figures among the rows" should "be a programme where the total takes those above" in {
    told(Bare) shouldBe empty
    at(Bare, "B7").direction shouldBe Some("Example contests")
    at(Bare, "B8").sum.map(_.rows.size) shouldBe Some(3)
  }

  it should "leave the totals unread where nothing tells whether it is a heading" in {
    val typed =
      Vector("B", "E", "H").foldLeft(Bare)((sheet, column) => sheet.having(s"${column}8", "10"))
    told(typed) shouldBe Vector(
      "2025 Results!A6" -> "it cannot be told where a direction begins, so its totals are not read"
    )
    at(typed, "B4").direction shouldBe None
    of(typed, Level.Rows, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    of(typed, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
    at(typed, "B2").sum shouldBe None
  }

  "Rows after an empty one" should "leave the totals unread unless a total takes those above" in {
    val apart = Results.withoutRows(6)
    told(apart) shouldBe empty
    val short = Vector("B", "E", "H").foldLeft(apart)((sheet, column) =>
      sheet.formula(s"${column}8", s"SUM(${column}7:${column}7)")
    )
    told(short).map((place, _) => place) shouldBe Vector("2025 Results!A7")
    of(short, Level.Direction, "new_editors") shouldBe Vector("Example lessons" -> 70L)
  }

  "Rows right below a preliminary total" should "leave the next totals unread" in {
    val open = Results.having("A9", "Example maps")
    told(open).map((place, _) => place) shouldBe Vector("2025 Results!A3", "2025 Results!A9")
    of(open, Level.Rows, "new_editors") shouldBe Vector("Example contests" -> 10L)
    of(open, Level.Direction, "new_editors") shouldBe empty
    at(open, "B12").direction shouldBe None
  }

  "A total without rows or a heading" should "be told and not read" in {
    val more = Results.having("A16", "Total").having("B16", "80")
    told(more) shouldBe Vector("2025 Results!A16" -> "a total without rows of its own")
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
