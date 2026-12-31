package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import scala.collection.mutable
import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.FundReport
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.ProgrammeSheet
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{
  CellRef,
  Sheet,
  SheetCell,
  Workbook
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.PageText
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The addresses that are read, and a year put together of a made-up page and its sheets. */
class PublishedSourceSpec extends AnyFlatSpec with Matchers:

  private val Year = 2025
  private val Document1 = "Example_Sheet-1"
  private val ResultsTab = SheetAddress(Document1, Some(11))
  private val PlanTab = SheetAddress(Document1, Some(12))
  private val Address =
    PageAddress("meta.wikimedia", PageTitle("Grants:Example fund/Yearly Report (2025)"))
  private val Saved = Instant.parse("2026-02-03T04:05:06Z")

  /** The report's page, its comments linking to these tabs. */
  private def pageOf(links: String*): PageText =
    val comment = links
      .map(link => s"https://docs.google.com/spreadsheets/d/$Document1/edit$link")
      .mkString(" ")
    PageText(
      PageId(101),
      RevisionId(7001),
      Saved,
      s"""{| class="wikitable"
         |!Wikimedia Metrics
         |!Target (Year 2)
         |!Results (Year 2)
         |!Comments and tools used
         ||-
         ||Number of all participants
         ||800
         ||1,250
         ||$comment
         ||}""".stripMargin
    )

  private val Page = pageOf("?gid=11#gid=11", "#gid=12")

  /** A tab of one programme with one figure, its total a formula. */
  private def tab(name: String, figure: Int, formula: String): Sheet =
    val rows = Vector(
      Vector("", "Editors (total)", "Participants (total)"),
      Vector("Grand total", "", figure.toString),
      Vector("Example contests"),
      Vector("Example articles", "", figure.toString),
      Vector("Preliminary total", "", figure.toString),
      Vector("Total", "", figure.toString)
    )
    val cells = for
      (row, at) <- rows.zipWithIndex
      (text, column) <- row.zipWithIndex
      if text.nonEmpty
    yield CellRef(column, at) -> SheetCell(
      text,
      Option.when(at == 1 && column == 2)(formula),
      None
    )
    Sheet(name, cells.toMap)

  private val Results = tab("2025 Results", 1300, "SUM(C6)")
  private val Plan = tab("2025 Plan", 900, "SUM(C6)")

  private final class Script(
      page: Either[FetchProblem, PageText],
      sheets: Map[SheetAddress, Either[FetchProblem, Vector[Sheet]]]
  ) extends PublishedSource:
    val asked: mutable.Buffer[SheetAddress] = mutable.Buffer.empty
    def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
      page.map(PublishedPage(address.title, _))
    def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
      asked += address
      sheets(address)

  private def read(source: PublishedSource): ReadReport = read(source, None)

  private def read(source: PublishedSource, workbook: Option[Vector[Sheet]]): ReadReport =
    ReadReport.of(source, Address, Year, workbook) match
      case Right(report) => report
      case Left(problem) => fail(problem.toString)

  private def participants(report: ReadReport): Vector[(Part, Level, Long)] =
    report.figures
      .filter(of => of.metric == "participants" && of.level != Level.Rows)
      .map(of => (of.part, of.level, of.figure))

  private val OfPage =
    Vector((Part.Result, Level.Year, 1250L), (Part.Target, Level.Year, 800L))

  private def ofTab(part: Part, figure: Long): Vector[(Part, Level, Long)] =
    Vector(Level.Year, Level.Direction, Level.Programme).map((part, _, figure))

  private val NoProgrammes = NotRead("Spreadsheet", Reason.NoProgrammes)
  private val NoResults = NotRead("Spreadsheet", Reason.NoResults)
  private val NoTargets = NotRead("Spreadsheet", Reason.NoTargets)

  "PageAddress.of" should "read the title of an address, its escapes and without its fragment" in {
    PageAddress.of(
      "https://meta.wikimedia.org/wiki/Grants:Example_fund/Yearly%20Report_%282025%29" +
        "#Part_2:_Metrics_for_Year_2"
    ) shouldBe Some(Address)
    PageAddress.of(
      "https://meta.wikimedia.org/w/index.php?action=view&title=Grants:Example+fund/" +
        "Yearly_Report_(2025)#Part"
    ) shouldBe Some(Address)
    PageAddress.of("https://XX.wikipedia.org/wiki/C%2B%2B_%D0%B0+b?action=raw") shouldBe
      Some(PageAddress("xx.wikipedia", PageTitle("C++ а+b")))
    PageAddress.of("  https://meta.wikimedia.org/wiki/Example \n") shouldBe
      Some(PageAddress("meta.wikimedia", PageTitle("Example")))
  }

  it should "refuse what is no page of a Wikimedia wiki" in {
    Vector(
      "",
      "Grants:Example",
      "https://example.org/wiki/Example",
      "https://example.org/https://meta.wikimedia.org/wiki/Example",
      "https://meta.wikimedia.org.example.org/wiki/Example",
      "https://examplewikimedia.org/wiki/Example",
      "https://meta.wikimedia.org@example.org/wiki/Example",
      "https://user:x@meta.wikimedia.org/wiki/Example",
      "https://meta.wikimedia.org:8443/wiki/Example",
      "http://meta.wikimedia.org/wiki/Example",
      "https://meta.wikimedia.org",
      "https://meta.wikimedia.org/wiki/",
      "https://meta.wikimedia.org/wiki/#Example",
      "https://meta.wikimedia.org/w/index.php?curid=5",
      "https://meta.wikimedia.org/w/index.php?title=Example&title=Other",
      "https://meta.wikimedia.org/wiki/Example?title=Other",
      "https://meta.wikimedia.org/w/api.php?title=Example",
      "https://meta.wikimedia.org/wiki/Example%zz",
      "https://meta.wikimedia.org/wiki/Example%ff",
      "https://meta.wikimedia.org/wiki/One%7CTwo",
      "https://meta.wikimedia.org/wiki/One%0ATwo"
    ).filter(PageAddress.of(_).isDefined) shouldBe empty
  }

  "ReadReport.of" should "put the page's and both sheets' figures side by side" in {
    val source = Script(
      Right(Page),
      Map(ResultsTab -> Right(Vector(Results)), PlanTab -> Right(Vector(Plan)))
    )
    val report = read(source)
    participants(report) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)
    report.sources shouldBe Vector(
      SourceRead.Page(Address, RevisionId(7001), Saved, FundReport.name),
      SourceRead.Tab("2025 Results", Some(ResultsTab), ProgrammeSheet.name),
      SourceRead.Tab("2025 Plan", Some(PlanTab), ProgrammeSheet.name)
    )
    source.asked shouldBe Vector(ResultsTab, PlanTab)
    report.notRead.map(_.place) should not contain "Spreadsheet"
    // What a form tells of its document is kept.
    report.notRead.map(_.place) should contain("Contributions to Wikimedia Projects")
  }

  it should "leave the others' figures when a sheet cannot be had, and tell of it" in {
    val report = read(
      Script(
        Right(Page),
        Map(ResultsTab -> Right(Vector(Results)), PlanTab -> Left(FetchProblem.NotPublic))
      )
    )
    participants(report) should contain theSameElementsAs OfPage ++ ofTab(Part.Result, 1300)
    report.notRead should contain(
      NotRead("Spreadsheet, tab 12", Reason.NotPublic)
    )
    report.notRead should not contain NoProgrammes
    report.notRead should contain(NoTargets)
  }

  it should "say which of the year's two tabs is missing when only one was had" in {
    def lacking(links: String*)(tabs: Sheet*) =
      val whole = SheetAddress(Document1, None) -> Right(tabs.toVector)
      val source = Script(
        Right(pageOf(links*)),
        Map(whole, ResultsTab -> Right(Vector(Results)), PlanTab -> Right(Vector(Plan)))
      )
      read(source).notRead.filter(of => Set(NoProgrammes, NoResults, NoTargets)(of))
    lacking("#gid=11", "#gid=12")() shouldBe empty
    lacking("#gid=11")() shouldBe Vector(NoTargets)
    lacking("#gid=12")() shouldBe Vector(NoResults)
    lacking("")(Results, Plan) shouldBe empty
    lacking("")(Plan) shouldBe Vector(NoResults)
    lacking()() shouldBe Vector(NoProgrammes)
    read(Script(Right(Page), Map.empty), Some(Vector(Results))).notRead should contain(NoTargets)
  }

  it should "say that figures by programme are missing when no sheet gave any" in {
    val refused = read(
      Script(
        Right(pageOf("")),
        Map(SheetAddress(Document1, None) -> Left(FetchProblem.NoAnswer))
      )
    )
    participants(refused) should contain theSameElementsAs OfPage
    refused.notRead should contain allOf (
      NotRead("Spreadsheet", Reason.NoAnswer),
      NoProgrammes
    )
    read(Script(Right(pageOf()), Map.empty)).notRead should contain(NoProgrammes)
  }

  it should "tell of a sheet that is not of the year or of no known form" in {
    val source = Script(
      Right(Page),
      Map(
        ResultsTab -> Right(Vector(tab("2024 Results", 5, "SUM(C6)"))),
        PlanTab -> Right(Vector(Sheet("Example", Map.empty)))
      )
    )
    val report = read(source)
    participants(report) should contain theSameElementsAs OfPage
    report.notRead should contain allOf (
      NotRead("Spreadsheet, tab 11", Reason.NoTab, Vector("2025")),
      NotRead("Spreadsheet, tab 12", Reason.NoTab, Vector("2025")),
      NoProgrammes
    )
  }

  it should "take a workbook in place of the sheets, and of it the tabs of the year" in {
    val source = Script(Right(Page), Map.empty)
    val old = tab("2024 Results", 5, "SUM(C6)")
    val report = read(source, Some(Vector(old, Plan, Results, Sheet("Notes", Map.empty))))
    source.asked shouldBe empty
    participants(report) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)
    report.sources.drop(1) shouldBe Vector(
      SourceRead.Tab("2025 Plan", None, ProgrammeSheet.name),
      SourceRead.Tab("2025 Results", None, ProgrammeSheet.name)
    )
    read(source, Some(Vector(old))).notRead should contain allOf (
      NotRead("The workbook", Reason.NoTab, Vector("2025")),
      NoProgrammes
    )
  }

  it should "read none of several tabs that all have the results" in {
    val copy = tab("Copy of 2025 Results", 1200, "SUM(C6)")
    val report = read(Script(Right(Page), Map.empty), Some(Vector(Results, Plan, copy)))
    participants(report) should contain theSameElementsAs OfPage ++ ofTab(Part.Target, 900)
    report.notRead should contain(
      NotRead("2025 Results, Copy of 2025 Results", Reason.SeveralResults)
    )
  }

  it should "read a tab once that two addresses give" in {
    val whole = SheetAddress(Document1, None)
    val report = read(
      Script(
        Right(pageOf("", "#gid=11")),
        Map(whole -> Right(Vector(Results, Plan)), ResultsTab -> Right(Vector(Results)))
      )
    )
    participants(report) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)
    report.sources should have size 3
  }

  it should "take the year and the title from the page that the address leads to" in {
    def moved(title: String): Either[ReadProblem, ReadReport] = from(Address.title.value, title)
    def from(asked: String, title: String): Either[ReadProblem, ReadReport] =
      val source = new PublishedSource:
        def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
          Right(PublishedPage(PageTitle(title), pageOf()))
        def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
          Left(FetchProblem.Gone)
      ReadReport.of(source, Address.copy(title = PageTitle(asked)), Year, None)
    // The address named another year, and the page that came names none.
    from("Example/Yearly Report (2024)", "Example/Yearly Report") shouldBe
      Left(ReadProblem.OtherYear(PageTitle("Example/Yearly Report (2024)")))
    from("Example/Yearly Report", "Example/Yearly Report (2025)").isRight shouldBe true
    moved("Grants:Example fund/Yearly Report (2024)") shouldBe
      Left(ReadProblem.OtherYear(PageTitle("Grants:Example fund/Yearly Report (2024)")))
    val title = "Grants:Example fund/Report of 2025"
    moved(title).map(_.sources) shouldBe Right(
      Vector(
        SourceRead
          .Page(
            PageAddress("meta.wikimedia", PageTitle(title)),
            RevisionId(7001),
            Saved,
            FundReport.name
          )
      )
    )
  }

  it should "read a tab without a year in its name only when the page links to it" in {
    val results = tab("Results", 1300, "SUM(C6)")
    val more = Script(
      Right(Page),
      Map(ResultsTab -> Right(Vector(results)), PlanTab -> Right(Vector(Plan)))
    )
    participants(read(more)) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)

    val tabs = Vector(results, Plan, tab("Old plan", 5, "SUM(C6)"), Sheet("Notes", Map.empty))
    val whole = Script(
      Right(pageOf("")),
      Map(SheetAddress(Document1, None) -> Right(tabs))
    )
    // A service that gives more than the tab asked for does not tell which that is.
    val many = Script(Right(pageOf("#gid=11")), Map(ResultsTab -> Right(tabs)))
    // One of them is linked to besides, and so it is read, and not told as left out.
    val both = read(
      Script(
        Right(pageOf("", "#gid=11")),
        Map(SheetAddress(Document1, None) -> Right(tabs), ResultsTab -> Right(Vector(results)))
      )
    )
    participants(both) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)
    both.notRead should contain(NotRead("Old plan", Reason.NoYearInName, Vector("2025")))

    Vector(read(whole), read(many), read(whole, Some(tabs))).foreach { report =>
      participants(report) should contain theSameElementsAs OfPage ++ ofTab(Part.Target, 900)
      report.notRead should contain(
        NotRead("Results, Old plan", Reason.NoYearInName, Vector("2025"))
      )
      report.notRead.map(_.place).mkString should not include "Notes"
    }
  }

  it should "read the tab that the page links to, and not another of the same document" in {
    val draft = tab("2025 Results (old)", 1200, "SUM(C6)")
    val whole = SheetAddress(Document1, None) -> Right(Vector(draft, Results, Plan))
    val source =
      Script(Right(pageOf("", "#gid=11")), Map(whole, ResultsTab -> Right(Vector(Results))))
    val report = read(source)
    participants(report) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)
    report.notRead should contain(
      NotRead("2025 Results (old)", Reason.OtherResults)
    )
  }

  it should "read no draft in place of a linked tab that gave no figure" in {
    val draft = tab("2025 Results (old)", 1200, "SUM(C6)")
    val blank = Results.copy(cells = Results.cells.filter((at, _) => at.row == 0 || at.column == 0))
    val whole = SheetAddress(Document1, None) -> Right(Vector(draft, Plan))
    val links = Right(pageOf("", "#gid=11"))
    val report = read(Script(links, Map(whole, ResultsTab -> Right(Vector(blank)))))
    participants(report) should contain theSameElementsAs OfPage ++ ofTab(Part.Target, 900)
    report.notRead should contain(NotRead("2025 Results (old)", Reason.EmptyResults))
    // A linked tab that has figures is read beside one that gave none.
    val both = Script(
      Right(pageOf("#gid=11", "#gid=12")),
      Map(ResultsTab -> Right(Vector(blank)), PlanTab -> Right(Vector(draft)))
    )
    participants(read(both)) should contain theSameElementsAs OfPage ++ ofTab(Part.Result, 1200)
  }

  it should "read no tab of another document in place of a linked one that was not had" in {
    val other = SheetAddress("Example_Sheet-2", None)
    val link = s"https://docs.google.com/spreadsheets/d/${other.document}/edit"
    def from(links: String*)(sheets: (SheetAddress, Either[FetchProblem, Vector[Sheet]])*) =
      val page = pageOf(links*)
      val both = page.copy(text = page.text.replaceFirst("https:", s"$link https:"))
      read(Script(Right(both), sheets.toMap))
    val draft = other -> Right(Vector(Results, Plan))
    val missed = from("#gid=11")(draft, ResultsTab -> Left(FetchProblem.NoAnswer))
    participants(missed) should contain theSameElementsAs OfPage
    missed.notRead should contain(NotRead("2025 Results", Reason.TabNotHad))
    missed.notRead should contain(NotRead("2025 Plan", Reason.TabNotHad))
    // One that was had has the results, so that the other can only be the plan.
    val half = from("#gid=11", "#gid=12")(
      other -> Right(Vector(Plan)),
      ResultsTab -> Right(Vector(Results)),
      PlanTab -> Left(FetchProblem.NoAnswer)
    )
    participants(half) should contain theSameElementsAs OfPage ++ ofTab(Part.Result, 1300)
    // All tabs of a document came with it, so none is missing.
    val whole = Script(
      Right(pageOf("", "#gid=11")),
      Map(
        SheetAddress(Document1, None) -> Right(Vector(Results, Plan)),
        ResultsTab -> Left(FetchProblem.NoAnswer)
      )
    )
    participants(read(whole)) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)
  }

  it should "know a tab by its document and name, though its cells came otherwise" in {
    val other = tab("2025 Results", 1300, "SUM(#REF!)")
    val whole = SheetAddress(Document1, None) -> Right(Vector(other, Plan))
    val source =
      Script(Right(pageOf("", "#gid=11")), Map(whole, ResultsTab -> Right(Vector(Results))))
    val report = read(source)
    participants(report) should contain theSameElementsAs
      OfPage ++ ofTab(Part.Result, 1300) ++ ofTab(Part.Target, 900)
    report.sources should contain(
      SourceRead.Tab("2025 Results", Some(ResultsTab), ProgrammeSheet.name)
    )
  }

  it should "ask for nothing more once the whole reading has taken too long" in {
    val now = AtomicReference(5.hours)
    val asked = mutable.Buffer.empty[SheetAddress]
    val links = (1 to 9).map(id => s"#gid=${id.toString}")
    // The page came by a chain of redirects, and each tab drips for as long as it may.
    val slow = new PublishedSource:
      def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
        now.updateAndGet(_ + 25.seconds)
        Right(PublishedPage(address.title, pageOf(links*)))
      def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
        now.updateAndGet(_ + 30.seconds)
        asked += address
        Left(FetchProblem.NoAnswer)
    val report = ReadReport.of(slow, Address, Year, None, () => now.get) match
      case Right(report) => report
      case Left(problem) => fail(problem.toString)
    // 25 s and six times 30 s are more than three minutes.
    asked.flatMap(_.tab) shouldBe (1L to 6L)
    participants(report) should contain theSameElementsAs OfPage
    report.notRead.filter(_.reason == Reason.TooLate) shouldBe (7 to 9).map(id =>
      NotRead(
        s"Spreadsheet, tab ${id.toString}",
        Reason.TooLate
      )
    )
  }

  it should "ask for no more sheets than a report has" in {
    val links = (1 to 25).map(id => s"#gid=${id.toString}")
    val all =
      (1 to 25).map(id => SheetAddress(Document1, Some(id.toLong)) -> Left(FetchProblem.Gone))
    val source = Script(Right(pageOf(links*)), all.toMap)
    val report = read(source)
    source.asked should have size 20
    report.notRead should contain(
      NotRead("Spreadsheet", Reason.TooManyTabs, Vector("25", "20"))
    )
  }

  it should "give no sum for a total of another tab's cells" in {
    def sum(formula: String): Option[PublishedSum] =
      val bytes = TestWorkbook(
        """<row r="1"><c r="B1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>""" +
          s"""<row r="2"><c r="A2" t="s"><v>2</v></c><c r="C2"><f>$formula</f><v>7</v></c></row>""" +
          """<row r="3"><c r="A3" t="s"><v>3</v></c></row>""" +
          """<row r="4"><c r="A4" t="s"><v>4</v></c><c r="C4"><v>7.0</v></c></row>""" +
          """<row r="5"><c r="A5" t="s"><v>5</v></c><c r="C5"><v>7.0</v></c></row>""" +
          """<row r="6"><c r="A6" t="s"><v>6</v></c><c r="C6"><v>7.0</v></c></row>""",
        Vector(
          "Editors (total)",
          "Participants (total)",
          "Grand total",
          "Example contests",
          "Example articles",
          "Preliminary total",
          "Total"
        ).map(text => s"<t>$text</t>")*
      ).bytes
      val sheets = Workbook
        .read(bytes)
        .fold(error => fail(error.text), _.map(_.copy(name = "2025 Results")))
      val report = read(Script(Right(Page), Map.empty), Some(sheets))
      report.figures.filter(of => of.level == Level.Year && of.figure == 7) match
        case Vector(one) => one.sum
        case other       => fail(other.toString)
    sum("SUM(C6)").map(_.rows) shouldBe defined
    sum("'2025 Plan'!C6") shouldBe None
    sum("SUM('2025 Plan'!C6)") shouldBe None
    sum("C6+Plan!C6") shouldBe None
    sum("SUM(#REF!)") shouldBe None
  }

  it should "give nothing when the page cannot be had, or has a form that the bot does not know" in {
    def problem(page: Either[FetchProblem, PageText]): Either[ReadProblem, ReadReport] =
      ReadReport.of(Script(page, Map.empty), Address, Year, None)
    problem(Left(FetchProblem.Gone)) shouldBe Left(ReadProblem.Fetch(FetchProblem.Gone))
    problem(Right(Page.copy(text = "Some text"))) shouldBe Left(
      ReadProblem.Form(FormProblem.Unknown(Vector(FundReport.name, ProgrammeSheet.name)))
    )
  }

  it should "carry what the page tells of the money" in {
    val money =
      """
        |{| class="wikitable"
        ||+ Budget overview
        |! Category !! Amount spent (USD)
        ||-
        || Example rooms || 1,234.50
        ||-
        || Total || 1,234.50
        ||}""".stripMargin
    val page = pageOf()
    read(Script(Right(page), Map.empty)).money shouldBe None
    read(Script(Right(page.copy(text = page.text + money)), Map.empty)).money
      .map(of => (of.year, of.currency, of.total)) shouldBe
      Some((Year, Some("USD"), Some(BigDecimal("1234.50"))))
  }

  "SheetAddress.of" should "read the address of a spreadsheet, and of nothing else" in {
    val at = s"https://docs.google.com/spreadsheets/d/$Document1"
    SheetAddress.of(s" $at/edit?usp=sharing \n") shouldBe Some(SheetAddress(Document1, None))
    SheetAddress.of(s"$at/edit?gid=12#gid=11") shouldBe Some(ResultsTab)
    Vector(
      "",
      "https://example.org/budget.xlsx",
      "https://docs.google.com/document/d/Example_Sheet-1/edit",
      "https://docs.google.com/spreadsheets/d/e/2PACX/pubhtml",
      s"see $at/edit",
      s"$at/edit $at/edit"
    ).flatMap(SheetAddress.of) shouldBe empty
  }

  private def link(document: String, rest: String): String =
    s"https://docs.google.com/spreadsheets/d/$document/edit$rest"

  /** Pages by their titles, each a text or why there is none, and spreadsheets by their ids. */
  private def linking(
      pages: Map[String, Either[FetchProblem, String]],
      sheets: Map[String, Either[FetchProblem, Vector[Sheet]]]
  ): PublishedSource = new PublishedSource:
    def page(address: PageAddress): Either[FetchProblem, PublishedPage] =
      pages(address.title.value).map(text =>
        PublishedPage(address.title, PageText(PageId(101), RevisionId(7001), Saved, text))
      )
    def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]] =
      address.tab shouldBe None
      sheets(address.document)
    override def workbook(address: SheetAddress): Either[FetchProblem, PublishedWorkbook] =
      sheet(address).map(PublishedWorkbook(Some(s"Title of ${address.document}"), _))

  private def place(title: String): PageAddress = PageAddress("meta.wikimedia", PageTitle(title))

  "OfferedSheets.of" should "give each spreadsheet of the pages once, with its names and tabs" in {
    val source = linking(
      Map(
        "Grant" -> Right(
          s"The [${link("Example_Budget", "?gid=5#gid=5")} budget  of '''2025'''] and " +
            s"${link("Example_Gone-1", "")} or {{x|${link("Example_Budget", "")}}}"
        ),
        "Report" -> Right(s"[${link("Example_Budget", "#gid=7")} what was spent]")
      ),
      Map(
        "Example_Budget" -> Right(Vector(Plan, Results)),
        "Example_Gone-1" -> Left(FetchProblem.NotPublic)
      )
    )
    val pages = Vector(LinkedFrom.Grant -> place("Grant"), LinkedFrom.Report -> place("Report"))
    OfferedSheets.of(source, pages) shouldBe OfferedSheets(
      Vector(
        OfferedSheet(
          SheetAddress("Example_Budget", None),
          Some("Title of Example_Budget"),
          Vector("budget of 2025", "what was spent"),
          Vector(LinkedFrom.Grant, LinkedFrom.Report),
          Right(Vector("2025 Plan", "2025 Results"))
        ),
        OfferedSheet(
          SheetAddress("Example_Gone-1", None),
          None,
          Vector.empty,
          Vector(LinkedFrom.Grant),
          Left(FetchProblem.NotPublic.reason)
        )
      ),
      Vector.empty
    )
  }

  it should "give those of one page when the other is not had, and tell why" in {
    val source = linking(
      Map("Grant" -> Left(FetchProblem.NotNow), "Report" -> Right(link("Example_Budget", ""))),
      Map("Example_Budget" -> Right(Vector(Plan)))
    )
    val offered = OfferedSheets.of(
      source,
      Vector(LinkedFrom.Grant -> place("Grant"), LinkedFrom.Report -> place("Report"))
    )
    offered.sheets.map(_.address.document) shouldBe Vector("Example_Budget")
    offered.notRead shouldBe Vector(NotRead("grant", FetchProblem.NotNow.reason))
  }

  it should "ask for so many and for so long only, and tell it" in {
    val links = (10 to 40).map(at => link(s"Example_Sheet-${at.toString}", "")).mkString(" ")
    val source = linking(
      Map("Grant" -> Right(links)),
      Map.empty.withDefaultValue(Right(Vector(Plan)))
    )
    val pages = Vector(LinkedFrom.Grant -> place("Grant"))
    val offered = OfferedSheets.of(source, pages)
    offered.sheets should have size 20
    offered.notRead shouldBe
      Vector(NotRead("Spreadsheet", Reason.TooManySpreadsheets, Vector("31", "20")))
    val times = Iterator(0.seconds) ++ Iterator.continually(1.hour)
    OfferedSheets.of(source, pages, () => times.next()).sheets.map(_.tabs.isLeft).distinct shouldBe
      Vector(true)
  }
