package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.Instant

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings.{
  Finding,
  FindingKind,
  Findings,
  Pairs
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{CellRef, Sheet, SheetCell}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A report from its documents through the table's file to the findings. */
class KeptReadingSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Address = PageAddress("meta.wikimedia", PageTitle("Example/Yearly Report (2025)"))

  private val Page =
    """{| class="wikitable"
      |!Wikimedia Metrics
      |!Target
      |!Results
      |!Comments
      ||-
      ||Number of all participants
      ||80
      ||130
      ||Counted
      |by hand,
      |
      |\"twice\"
      ||-
      ||Number of all editors
      ||50
      ||about 60
      ||
      ||}""".stripMargin

  private val Head =
    Vector("", "Editors (new)", "Editors (returning)", "Editors (total)", "Participants (total)")

  /** A tab; `=` before a cell's formula, and its value after `->`. */
  private def tab(name: String, rows: Vector[String]*): Sheet =
    val cells = for
      (row, at) <- rows.toVector.zipWithIndex
      (text, column) <- row.zipWithIndex
      if text.nonEmpty
    yield CellRef(column, at) -> (text match
      case s"=$formula -> $value" => SheetCell(value, Some(formula), None)
      case value                  => SheetCell(value, None, None))
    Sheet(name, cells.toMap)

  extension (sheet: Sheet)
    private def comment(cell: String, text: String): Sheet =
      val at = CellRef.read(cell).getOrElse(fail(cell))
      sheet.copy(cells = sheet.cells.updatedWith(at)(_.map(_.copy(comment = Some(text)))))

  /** One direction without a heading, one cell of which does not read. */
  private def results(name: String): Sheet = tab(
    name,
    Head :+ "Commons: created",
    Vector("Grand total", "=B6 -> 20", "=C6 -> 40", "=D6 -> 60", "=E6 -> 90", "=F6 -> 12"),
    Vector("#1 \"Example\" photos", "10", "20", "33", "50", "5"),
    Vector("\"Example\" articles; -more", "~5", "20", "25", "40", "7"),
    Vector(
      "Preliminary total",
      "=SUM(B3:B4) -> 15",
      "=SUM(C3:C4) -> 40",
      "=SUM(D3:D4) -> 58",
      "=E3+E4 -> 90",
      "=F4 -> 7"
    ),
    Vector(
      "Total",
      "=ROUND(B5*1,-1) -> 20",
      "=ROUND(C5*1,-1) -> 40",
      "=ROUND(D5*1,-1) -> 60",
      "=ROUND(E5*1,-1) -> 90",
      "=F5 -> 7"
    )
  ).comment("D3", "Three\n\tof them twice\n")
    .comment("A3", "\"Quoted\"")
    .comment("F1", " # files\r\nonly ")

  private def plan(name: String): Sheet = tab(
    name,
    Head :+ "Content pages (Wikipedia)",
    Vector("Grand total", "", "", "50", "80", "900"),
    Vector("#1 \"Example\" photos", "", "", "50", "80", "900"),
    Vector("Preliminary total", "", "", "50", "80", "900"),
    Vector("Total", "", "", "50", "80", "900")
  )

  private def read(tabs: Sheet*): ReadReport =
    val source = new PublishedSource:
      def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
        val text =
          PageText(PageId(101), RevisionId(7001), Instant.parse("2026-02-03T04:05:06Z"), Page)
        Right(PublishedPage(address.title, text))
      def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
        Left(FetchProblem.Gone)
    ReadReport.of(source, Address, 2025, Some(tabs.toVector)).value

  private def kept(figures: Vector[PublishedFigure]): Vector[PublishedFigure] =
    val file = folder().resolve("published-2025.tsv")
    PublishedTable.read(Files.writeString(file, PublishedTable.write(figures), UTF_8)).value

  private val Ours = Affiliate(
    Vector(Programme("photos", "Example photos", "contests", BigDecimal(1), None)),
    Vector(
      Direction("contests", "Example contests", BigDecimal(1), BigDecimal(1), BigDecimal(1), 1)
    ),
    Vector.empty
  )

  private def findings(figures: Vector[PublishedFigure], report: ReadReport): Vector[Finding] =
    val targets = Vector(Target(2025, TargetMetric.Counted(Metric.Files), None, 100, Basis.Method))
    Findings.of(
      2025,
      figures,
      Some(report.notRead),
      Pairs(Map.empty, Map.empty),
      Ours,
      None,
      targets
    )

  private val Names = Vector(
    "2025 Results",
    " 2025  Results ",
    "2025\tResults",
    "2025 Results\nof all",
    "2025\u2028Results\u0001",
    "\"2025\" Results",
    "\"2025 Results\"",
    "#2025 Results!; -x",
    s"2025 Results ${"x" * 300}"
  )

  "A reading that was kept in its table" should "have the same figures and findings" in {
    for name <- Names do
      withClue(s"$name: ") {
        val report = read(results(name), plan(name.replace("Results", "Plan")))
        val again = kept(report.figures)
        again shouldBe report.figures
        val found = findings(report.figures, report)
        findings(again, report) shouldBe found
        // The column with the cell that does not read is told of by no finding.
        report.notRead.map(_.reason) should contain allOf (Reason.NotWhole, Reason.ByOrder)
        found.map(_.kind) should contain allOf (FindingKind.PeopleParts, FindingKind.RowsLeftOut)
        found.filter(_.metric.contains("new_editors")) shouldBe empty
      }
  }

  it should "call a tab by one name in its places, its sources and what was not read" in {
    for name <- Names do
      withClue(s"$name: ") {
        val report = read(results(name))
        val tabs = report.sources.collect { case SourceRead.Tab(tab, _, _) => tab }
        tabs should have size 1
        report.figures.flatMap(_.cell).map(_.tab).distinct shouldBe tabs
        report.notRead.filter(_.reason == Reason.NotWhole).map(_.place) should
          contain(s"${tabs.mkString}!B4")
        report.notRead.filter(_.reason == Reason.ByOrder).map(_.place) shouldBe tabs
      }
  }
