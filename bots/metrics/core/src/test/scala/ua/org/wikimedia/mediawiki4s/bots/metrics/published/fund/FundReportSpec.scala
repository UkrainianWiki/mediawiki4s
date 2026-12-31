package ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund

import java.time.Duration

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.Sheet
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The page of a fund's report in its real form, with made-up figures. */
class FundReportSpec extends AnyFlatSpec with Matchers:

  private val Results = "https://docs.google.com/spreadsheets/d/Example_Sheet-1"

  private val People =
    s"""{| class="wikitable sortable"
       ||+'''9. Wikimedia Metrics: Participants, editors, organizers.'''
       |!Wikimedia Metrics
       |!Target (Year 2)
       |!Results (Year 2)
       |!Comments and tools used
       ||-
       ||'''Number of all participants'''
       ||{{#switch:Year 2|Year 1 = 900|Year 2 =800 |Year 3 =N/A}}
       ||1,250
       ||Two notes:
       |* Details: $Results/edit?gid=11#gid=11
       ||-
       ||'''Number of all editors'''
       ||{{#switch:Year 2|Year 1 = 700|Year 2 =600 |Year 3 =N/A}}
       ||6 330
       || rowspan="3" | About editors
       ||-
       ||'''Number of new editors'''
       ||{{#switch:Year 2|Year 1 = 500|Year 2 =N/A |Year 3 =N/A}}
       ||410
       ||-
       ||'''Number of retained editors'''
       ||{{#switch:Year 2|Year 1 = N/A|Year 2 =N/A |Year 3 =N/A}}
       ||220
       ||-
       ||'''Number of all organizers'''
       ||{{#switch:Year 2|Year 1 = 70|Year 2 =60 |Year 3 =N/A}}
       ||50
       || rowspan="2" |
       ||-
       ||'''Number of new organizers'''
       ||{{#switch:Year 2|Year 1 = N/A|Year 2 =N/A |Year 3 =N/A}}
       ||
       ||}
       |""".stripMargin

  private val Projects =
    """{| class="wikitable sortable"
      ||+'''10. Wikimedia Metrics: Contributions to Wikimedia Projects'''
      |!Wikimedia project
      |!Target - Number of created pages (Year 2)
      |!Target - Number of improved pages (Year 2)
      |!Result - Number of created pages (Year 2)
      |!Result - Number of improved pages (Year 2)
      ||-
      ||Wikipedia
      ||{{#switch:Year 2|Year 1 = 31|Year 2 = 32|Year 3 = }}
      ||{{#switch:Year 2|Year 1 = 41|Year 2 = 42|Year 3 = }}
      ||33
      ||43
      ||-
      ||Wikimedia Commons
      ||{{#switch:Year 2|Year 1 = 51|Year 2 = |Year 3 = }}
      ||{{#switch:Year 2|Year 1 = 61|Year 2 = |Year 3 = }}
      ||5000
      ||0
      ||-
      ||Wikifunctions or Abstract Wikipedia
      ||{{#switch:Year 2|Year 1 = |Year 2 = |Year 3 = }}
      ||{{#switch:Year 2|Year 1 = |Year 2 = |Year 3 = }}
      ||
      ||7
      ||}
      |""".stripMargin

  private val Others =
    s"""{| class="wikitable sortable"
       |!Other Metrics
       |!Description
       |!Target
       |!Results
       |!Comments
       |!Methodology
       ||-
       ||{{#switch:Year 2|Year 1 = '''Partnerships''' |Year 2 = '''Partnerships'''|Year 3 = '''N/A'''}}
       ||{{#switch:Year 2|Year 1 = Of the plan.
       |
       |See $Results/edit#gid=9 |Year 2 = Of the plan.
       |
       |See $Results/edit?gid=12, and $Results/edit?gid=11#gid=11 |Year 3 = N/A }}
       ||{{#switch:Year 2|Year 1 = 44|Year 2 = 13 |Year 3 = N/A}}
       ||10
       ||N/A
       ||N/A
       ||-
       ||{{#switch:Year 2|Year 1 = '''N/A''' |Year 2 = '''N/A'''|Year 3 = '''N/A'''}}
       ||N/A
       ||N/A
       ||N/A
       ||N/A
       ||N/A
       ||-
       ||'''N/A'''
       ||N/A
       ||N/A
       ||-
       ||N/A
       ||N/A
       ||}
       |""".stripMargin

  private val Text = s"== Part 2: Metrics for Year 2 ==\n$People\n$Projects\n$Others\n"

  private val Title = "Grants:Example Fund/Example work, 2024 and beyond/Yearly Report (2025)"

  private val InPeople = "Participants, editors, organizers: "
  private val InProjects = "Contributions to Wikimedia Projects: "
  private val InOthers = "Other Metrics: "

  private def read(text: String): Option[Reading] =
    FundReport.read(Document.Page(PageTitle(Title), text), 2025)

  private def reading(text: String): Reading = read(text).getOrElse(fail("not of this form"))

  private def of(reading: Reading, part: Part): Map[String, Long] =
    reading.figures.filter(_.part == part).map(figure => figure.metric -> figure.figure).toMap

  private def results(text: String): Map[String, Long] = of(reading(text), Part.Result)

  private def told(text: String): Vector[(String, String)] =
    reading(text).notRead.map(of => of.place -> of.why)

  private val AllResults = Map(
    "participants" -> 1250L,
    "editors" -> 6330L,
    "new_editors" -> 410L,
    "returning_editors" -> 220L,
    "organisers" -> 50L,
    "pages_created:wikipedia" -> 33L,
    "pages_improved:wikipedia" -> 43L,
    "files" -> 5000L,
    "pages_improved:commons" -> 0L,
    "pages_improved:wikifunctions" -> 7L,
    "partnerships" -> 10L
  )

  "A fund's report" should "give every figure of its tables, and tell nothing" in {
    val whole = reading(Text)
    whole.form shouldBe FundReport.name
    of(whole, Part.Result) shouldBe AllResults
    of(whole, Part.Target) shouldBe Map(
      "participants" -> 800L,
      "editors" -> 600L,
      "organisers" -> 60L,
      "pages_created:wikipedia" -> 32L,
      "pages_improved:wikipedia" -> 42L,
      "partnerships" -> 13L
    )
    whole.notRead shouldBe empty
    whole.figures
      .map(of => (of.part, of.metric))
      .distinct should have size whole.figures.size.toLong
  }

  it should "give the place of a figure, and the comment beside it" in {
    val figures = reading(Text).figures
    figures.find(of => of.metric == "editors" && of.part == Part.Result) shouldBe Some(
      PublishedFigure(
        Part.Result,
        Level.Year,
        "",
        None,
        "editors",
        6330,
        s"${InPeople}Number of all editors",
        Some("About editors"),
        None
      )
    )
    def comment(metric: String) = figures.filter(_.metric == metric).map(_.comment).distinct
    comment("returning_editors") shouldBe Vector(Some("About editors"))
    comment("organisers") shouldBe Vector(None)
    comment("partnerships") shouldBe Vector(None)
    figures.map(_.place) should contain allOf (
      s"${InPeople}Number of all participants",
      s"${InPeople}Number of new editors",
      s"${InPeople}Number of retained editors",
      s"${InPeople}Number of all organizers",
      s"${InProjects}Wikipedia",
      s"${InProjects}Wikimedia Commons",
      s"${InProjects}Wikifunctions or Abstract Wikipedia",
      s"${InOthers}Partnerships"
    )
  }

  it should "name the sheets of its year's texts, each once" in {
    val sheet = "Example_Sheet-1"
    reading(Text).sheets shouldBe Vector(
      SheetAddress(sheet, Some(11)),
      SheetAddress(sheet, Some(12))
    )
    reading(Text.replace("?gid=12", "")).sheets.map(_.tab) shouldBe Vector(Some(11), None)
    // A sheet that is published in another way has no such address.
    reading(Text.replace("/d/Example_Sheet-1", "/d/e/2PACX-example/pubhtml")).sheets shouldBe empty
  }

  it should "be read by the names of the columns, one more or in another order" in {
    val moved =
      """{|
        |! Comments and tools used !! RESULTS (Year 2) !! Seen by !! wikimedia  metrics !! Target
        ||-
        || rowspan=2 | Both || 5 || 77 || Number of all editors || 6
        ||-
        || 3 || 78 || '''Number of New Editors''' || 4
        ||}
        |""".stripMargin
    val whole = reading(moved + Projects + Others)
    of(whole, Part.Result).filter((metric, _) => metric.contains("editors")) shouldBe
      Map("editors" -> 5L, "new_editors" -> 3L)
    of(whole, Part.Target).filter((metric, _) => metric.contains("editors")) shouldBe
      Map("editors" -> 6L, "new_editors" -> 4L)
    whole.notRead shouldBe empty
  }

  private def withEditors(cell: String): String = Text.replace("|6 330\n", s"| $cell\n")

  it should "read a number with spaces or commas between its thousands" in {
    for cell <- Vector("6330", "6,330", "6 330", "6&nbsp;330", "6\u00a0330", "'''6330'''") do
      withClue(cell)(results(withEditors(cell)) shouldBe AllResults)
    results(withEditors("1,006,330"))("editors") shouldBe 1006330
    results(withEditors("0"))("editors") shouldBe 0
  }

  it should "take an empty cell, N/A and a dash for no figure" in {
    for cell <- Vector("", "N/A", "n/a", "-", "–") do
      withClue(cell) {
        results(withEditors(cell)) shouldBe AllResults - "editors"
        told(withEditors(cell)) shouldBe empty
      }
  }

  it should "tell what is no whole number, and guess none" in {
    val cells = Vector(
      "~120",
      "6330+",
      "6,33",
      "6.330",
      "63,30",
      "0,330",
      "1 000,000",
      "120 (about)",
      "{{n|120}}",
      "5<ref>6</ref>",
      "<s>5</s> 6",
      "-5",
      "5 %",
      "5\n6",
      "5\n{|\n| 6\n|}",
      "9" * 30
    )
    for cell <- cells do
      withClue(cell) {
        results(withEditors(cell)) shouldBe AllResults - "editors"
        told(withEditors(cell)) shouldBe Vector(
          s"${InPeople}Number of all editors, Results (Year 2)" -> "not a whole number"
        )
      }
  }

  it should "tell a figure that the bot does not count, and one that it does not know" in {
    val organisers = Text.replace("|\n|}", "|40\n|}")
    results(organisers) shouldBe AllResults
    told(organisers) shouldBe
      Vector(s"${InPeople}Number of new organizers" -> "the bot does not count this")
    for name <- Vector("Example wiki", "[[Wikipedia]]") do
      told(Text.replace("|Wikipedia\n", s"|$name\n")) shouldBe
        Vector(s"$InProjects$name" -> "a row that the bot does not know")
  }

  it should "cut a long name" in {
    val long = "Wikipedia" + "\u00a0" * 300 + "of others"
    val whole = reading(Text.replace("|Wikipedia\n", s"|$long\n"))
    whole.figures.filter(_.metric.contains("wikipedia")) shouldBe empty
    whole.notRead.map(_.place) shouldBe Vector(s"${InProjects}Wikipedia…")
    val place =
      told(Text.replace("|Wikipedia\n", s"|${"x" * 5000}\n")).map((place, _) => place).mkString
    place shouldBe s"$InProjects${"x" * 200}…"
  }

  it should "tell two rows of one metric and read neither" in {
    val twice = Text.replace("Number of retained editors", "Number of new editors")
    results(twice) shouldBe AllResults - "new_editors" - "returning_editors"
    told(twice).distinct shouldBe
      Vector(s"${InPeople}Number of new editors" -> "several rows have this name")
    told(twice) should have size 2
  }

  it should "tell two columns of one name and read neither" in {
    val twice = Text.replace("!Comments and tools used", "!Results (Year 1)")
    val figures = reading(twice)
    of(figures, Part.Result).keySet should contain noneOf ("participants", "editors")
    of(figures, Part.Target)("editors") shouldBe 600
    figures.notRead.map(_.place) should contain("Participants, editors, organizers, Results")
    told(Text.replace("!Results (Year 2)", "!Results of three years")) shouldBe Vector(
      "Participants, editors, organizers, Results" -> "the table has no column of this name alone"
    )
  }

  it should "tell a row with a cell too few, whose figures may stand under another name" in {
    val short = Text.replace("|{{#switch:Year 2|Year 1 = 900|Year 2 =800 |Year 3 =N/A}}\n", "")
    results(short) shouldBe AllResults - "participants"
    told(short) shouldBe Vector(
      s"${InPeople}Number of all participants" -> "the row has not as many cells as the table has columns"
    )
  }

  it should "tell the rows that a dash without a space makes of one" in {
    val dash = Text.replace(
      "|{{#switch:Year 2|Year 1 = 500|Year 2 =N/A |Year 3 =N/A}}\n|410\n",
      "|-\n|410\n"
    )
    // The comment beside them covers one row too few then.
    val broken = Vector("Number of new editors", "410", "Number of retained editors")
    results(dash) shouldBe AllResults - "new_editors" - "returning_editors"
    told(dash) shouldBe broken.map(name =>
      s"$InPeople$name" -> "the row has not as many cells as the table has columns"
    )
  }

  it should "tell a row that a template makes" in {
    told(Text.replace("|-\n|Wikipedia\n", "|-\n{{Row|Wikidata|5}}\n|-\n|Wikipedia\n")) shouldBe
      Vector("Contributions to Wikimedia Projects" -> "it has text in no cell, which is not read")
  }

  it should "tell a table that is too big, and read nothing of it" in {
    val big = Projects.replace("|33\n", s"|33\n${"|-\n| rowspan=9999 colspan=999 | x\n" * 200}")
    results(People + big + Others).keys.filter(_.startsWith("pages")) shouldBe empty
    told(People + big + Others) shouldBe
      Vector("Contributions to Wikimedia Projects" -> "the table's merged cells make it too big")
  }

  it should "tell a table whose merged cells are not known, and read nothing of it" in {
    val byTemplate = Projects.replace("|33\n", "|rowspan={{Two}}|33\n")
    results(People + byTemplate + Others).keys.filter(_.startsWith("pages")) shouldBe empty
    told(People + byTemplate + Others) shouldBe Vector(
      "Contributions to Wikimedia Projects" ->
        "a template or HTML leaves unknown which column its cells are in"
    )
  }

  it should "have the comments of a column with a singular name too" in {
    val one = reading(Text.replace("!Comments and tools used", "!Comment"))
    one.figures.find(_.metric == "editors").flatMap(_.comment) shouldBe Some("About editors")
  }

  it should "be read soon, whatever its page repeats" in {
    val size = 100_000
    def table(rows: String) = s"{|\n! Wikimedia Metrics !! Results !! Comments\n$rows\n|}"
    def many(part: String) = part * (size / part.length)
    val texts = Vector("<!--", "{{", "[[", "<nowiki>", "{|\n", "=", "|", "(", "6 ", "&nbsp;", "a\n")
      .flatMap(part =>
        Vector(many(part), table(s"|-\n| ${many(part)} || ${many(part)}"))
      ) ++ Vector(
      table(s"|-\n| rowspan=${many(" ")}x | a"),
      table(s"|-\n| colspan${many(" ")}x | a"),
      table(s"|-\n| ${many("a ")}| b\n${many("c\n")}"),
      table(s"|-\n! ${many("Wikimedia Metrics !! ")}"),
      table(s"|-\n| a || 1 || rowspan=9999 | ${many("Year 2 ")}\n${many("|-\n| a || 1\n")}"),
      table(s"|-\n| rowspan=9999 | ${many("Year 2 ")} || 1 || c\n${many("|-\n| 1 || c\n")}"),
      table(s"|-\n| a || rowspan=9999 | ${many("&nbsp;")} || c\n${many("|-\n| b || c\n")}")
    )
    // Of the thread's own work: each takes less than one, however busy the machine is.
    val most = Duration.ofSeconds(5).toNanos
    for (text, at) <- texts.zipWithIndex do
      withClue(at)(LargeTable.worked(read(text)) should be < most)
  }

  it should "read a cell once that stands in many rows" in {
    def rows(name: String) =
      s"{|\n! Wikimedia Metrics !! Results !! Comments\n|-\n| rowspan=9999 | $name || 1 || c\n" +
        "|-\n| 1 || c\n" * 7_000 + "|}"
    val short = LargeTable.allocated(read(rows("a")))
    // The long name is read once more than the short one, not once more for each row.
    LargeTable.allocated(read(rows("Year 2 " * 28))) should be < short + short / 10
  }

  it should "tell a figure of a cell that several rows share" in {
    val shared = Text
      .replace("|410\n", "|rowspan=2|410\n")
      .replace("|220\n", "")
    results(shared) shouldBe AllResults - "new_editors" - "returning_editors"
    told(shared) shouldBe Vector("new", "retained").map(which =>
      s"${InPeople}Number of $which editors, Results (Year 2)" -> "the cell is merged with others"
    )
  }

  private def isRead(title: String, year: Int): Boolean =
    FundReport.read(Document.Page(PageTitle(title), Text), year).isDefined

  "The year" should "be that of the page's title" in {
    isRead(Title, 2025) shouldBe true
    isRead(Title, 2024) shouldBe false
    isRead(Title, 2026) shouldBe false
    isRead("Grants:Example/2025/Report", 2025) shouldBe true
    isRead("Grants:Example/2025/Report", 2026) shouldBe false
    isRead("Grants:Example, 2024 and beyond", 2025) shouldBe false
    isRead("Grants:Example, 2024 and beyond", 2024) shouldBe true
    isRead("Grants:Example, 2024-2026/Report 2025", 2025) shouldBe true
  }

  it should "not be chosen from several that the title names" in {
    val titles = Vector(
      "Report 2024-2025",
      "Report 2024–25",
      "Report 2024/25",
      "Report 2025 (submitted 2026)",
      "2024-25/Report",
      "2024-2025/Report",
      "2025/26/Report"
    )
    for title <- titles; year <- 2024 to 2026 do
      withClue(s"$title $year")(isRead(s"Grants:Example/$title", year) shouldBe false)
    isRead("Grants:Example/Report 2025 (of 2025)", 2025) shouldBe true
  }

  it should "be the one asked for where the title has none" in {
    isRead("Grants:Example/Report", 2025) shouldBe true
    isRead("Grants:Example, 2024 and beyond/Report", 2025) shouldBe true
  }

  it should "not be taken from a caption or a heading, which are told once" in {
    val heading = Text.replace("!Results (Year 2)", "!Results (Year 1)")
    results(heading) shouldBe AllResults
    told(heading) shouldBe Vector("Headings" -> "they name Year 1, Year 2; read as 2025")
    val old = Text
      .replace("organizers.'''", "organizers, 2024'''")
      .replace("!Results (Year 2)", "!Results (2024)")
      .replace("!Target (Year 2)", "!Target 2024")
    results(old) shouldBe AllResults
    told(old) shouldBe Vector("Headings" -> "they name 2024; read as 2025")
    told(Text.replace("#switch:Year 2|Year 1 = 700", "#switch:Year 1|Year 1 = 700")) shouldBe
      Vector("Headings" -> "they name Year 1, Year 2; read as 2025")
    told(Text.replace("Year 2)", "2025)")) shouldBe empty
  }

  "A page without the first table" should "not be of this form, nor one with two" in {
    read(Projects + Others) shouldBe None
    read(People + Text) shouldBe None
    read("") shouldBe None
    // The page of a grant has targets under a heading of its own.
    read(Text.replace("!Wikimedia Metrics", "!Metrics name")) shouldBe None
    FundReport.read(Document.Grid(Sheet("2025 Results", Map.empty)), 2025) shouldBe None
  }

  "Another table" should "be told when it is missing or there twice" in {
    results(People + Projects) shouldBe AllResults - "partnerships"
    told(People + Projects) shouldBe Vector("Other Metrics" -> "the page has no such table")
    told(People + Others) shouldBe
      Vector("Contributions to Wikimedia Projects" -> "the page has no such table")
    results(Text + Others) shouldBe AllResults - "partnerships"
    told(Text + Others) shouldBe Vector("Other Metrics" -> "the page has several such tables")
  }

  private val Money =
    """{| class="wikitable"
      ||+ '''Budget overview (Year 2)'''
      |! Category !! Amount (USD) !! Amount spent (USD)
      ||-
      || Example staff || 13,000 || 12,345
      ||-
      || Example programmes || 9,000 || $8,400.50
      ||-
      || Example travel || || N/A
      ||-
      || '''Total''' || 22,000 || '''20,746'''
      ||-
      || Other revenue || 500 ||
      ||-
      || Remaining funds || || 1,254
      ||}
      |""".stripMargin

  private def money(table: String): PublishedMoney =
    reading(Text + table).money.getOrElse(fail("no money"))

  private def toldOf(table: String): Vector[(String, String)] =
    money(table).notRead.map(of => of.place -> of.reason.id)

  private val InMoney = "Budget overview"

  "The table of money" should "give what was spent by its rows, and their total" in {
    money(Money) shouldBe PublishedMoney(
      2025,
      Some("USD"),
      Vector(
        PublishedSpent("Example staff", Some(BigDecimal(12345))),
        PublishedSpent("Example programmes", Some(BigDecimal("8400.50"))),
        PublishedSpent("Example travel", None)
      ),
      Some(BigDecimal(20746)),
      Vector.empty
    )
  }

  it should "leave all else that the page gives as it is" in {
    reading(Text).money shouldBe None
    val others = Vector(
      Money,
      Money + Money,
      Money.replace("20,746", "about 20"),
      Money.replace("(Year 2)", "(Year 1)")
    )
    for table <- others do reading(Text + table).copy(money = None) shouldBe reading(Text)
    read(Projects + Money) shouldBe None
  }

  it should "be found by its column where its caption is another" in {
    val other = Money.replace("Budget overview (Year 2)", "Example costs")
    money(other).total shouldBe Some(BigDecimal(20746))
    // Prose with these words is no table.
    reading(Text + "Budget overview: the amount spent (USD) was 5.").money shouldBe None
    // Of two, the one that has the caption.
    money(other.replace("20,746", "7") + Money).total shouldBe Some(BigDecimal(20746))
  }

  it should "be read with its columns in another order, by the names of its total" in {
    val moved =
      """{|
        |! Amount spent (EUR, Year 2) !! Item
        ||-
        || colspan=2 | Example programmes
        ||-
        || 12 345,67 EUR || Prizes
        ||-
        || 12 346 || Total expenses (Year 2)
        ||}
        |""".stripMargin
    money(moved) shouldBe PublishedMoney(
      2025,
      Some("EUR"),
      Vector(PublishedSpent("Prizes", Some(BigDecimal("12345.67")))),
      Some(BigDecimal(12346)),
      Vector.empty
    )
    for name <- Vector("Total", "TOTAL:", "Total spent", "Total amount spent", "Grand total") ++
        Vector("Total amount", "Total for Year 2", "Total amount (USD) in 2025")
    do
      withClue(name)(
        money(Money.replace("Total", name)).total shouldBe Some(BigDecimal(20746))
      )
    for name <- Vector("Total revenue", "Total remaining") do
      withClue(name)(money(Money.replace("Total", name)).total shouldBe None)
  }

  it should "not take a column of numbers for the names" in {
    def numbered(heading: String, total: String) =
      s"""{|
         |! $heading !! Category !! Amount spent (USD)
         ||-
         || 1 || Example staff || 5
         ||-
         || 2. || Example travel || 6
         ||-
         |$total || 11
         ||}
         |""".stripMargin
    val rows = Vector(
      PublishedSpent("Example staff", Some(BigDecimal(5))),
      PublishedSpent("Example travel", Some(BigDecimal(6)))
    )
    for
      heading <- Vector("#", "No.", "No", "Nr.", "№", "Number", "")
      total <- Vector("| || Total", "| Total || ", "| colspan=2 | Total")
    do
      withClue(s"$heading $total") {
        val read = money(numbered(heading, total))
        (read.rows, read.total, read.notRead) shouldBe
          (rows, Some(BigDecimal(11)), Vector.empty)
      }
    // Names under a blank heading are names.
    val blank = money(Money.replace("! Category", "! "))
    (blank.rows.map(_.name), blank.total) shouldBe
      (money(Money).rows.map(_.name), Some(BigDecimal(20746)))
  }

  it should "read US$ as USD, and tell a $ alone" in {
    for heading <- Vector("(US$)", "(US $, Year 2)", "in US$", "(US$, USD)") do
      withClue(heading) {
        val read = money(
          Money.replace("spent (USD)", s"spent $heading").replace("12,345", "US$12,345")
        )
        read.currency shouldBe Some("USD")
        read.rows.headOption.flatMap(_.spent) shouldBe Some(BigDecimal(12345))
        read.notRead shouldBe empty
      }
    for heading <- Vector("($)", "in $", "(AUS$)") do
      withClue(heading) {
        val table = Money.replace("spent (USD)", s"spent $heading")
        money(table).currency shouldBe None
        toldOf(table) shouldBe Vector(s"$InMoney, Amount spent" -> "not-amount")
      }
  }

  it should "tell what is not certain, and guess no sum" in {
    val total = s"$InMoney: Total"
    for sum <- Vector("about 20", "20.746", "20,7461", "-5", "") do
      withClue(sum) {
        val table = Money.replace("20,746", sum)
        money(table).total shouldBe None
        toldOf(table) shouldBe Vector(total -> "not-amount")
      }
    val none = Money.replace("Total", "Example rest")
    money(none).total shouldBe None
    toldOf(none) shouldBe Vector(total -> "no-total-row")
    toldOf(Money.replace("Other revenue", "Total")) shouldBe Vector(total -> "several-rows")
    toldOf(Money.replace("12,345", "12.345")) shouldBe
      Vector(s"$InMoney: Example staff" -> "not-amount")
    toldOf(Money.replace("13,000 || 12,345", "12,345")) shouldBe
      Vector(s"$InMoney: Example staff" -> "short-row")
    toldOf(Money.replace("22,000 || ", "colspan=2 | ")) shouldBe Vector(total -> "merged")
    toldOf(Money + Money) shouldBe Vector(InMoney -> "several-tables")
    toldOf(Money.replace("22,000 || ", "{{Span}} | 22,000 || ")) shouldBe
      Vector(InMoney -> "unknown-cells")
  }

  it should "tell a column that is not there alone, and one without its currency" in {
    val column = s"$InMoney, Amount spent"
    val none = Money.replace("Amount spent (USD)", "Spent by all")
    val inTwoCurrencies = Money.replace("Amount (USD)", "Amount spent (EUR)")
    for table <- Vector(none, inTwoCurrencies) do
      money(table).total shouldBe None
      toldOf(table) shouldBe Vector(column -> "no-column")
    val bare = Money.replace("spent (USD)", "spent")
    (money(bare).currency, money(bare).total) shouldBe (None, Some(BigDecimal(20746)))
    toldOf(bare) shouldBe Vector(column -> "not-amount")
  }

  it should "be read soon, whatever it repeats" in {
    val size = 100_000
    def many(part: String) = part * (size / part.length)
    def table(rows: String) =
      s"$Text{|\n|+ Budget overview\n! Item !! Amount spent (USD)\n$rows\n|}"
    val texts = Vector("Year 2 ", "6 ", "6.", "total ", "(", "&nbsp;").flatMap(part =>
      Vector(
        table(s"|-\n| ${many(part)} || ${many(part)}"),
        table(s"|-\n| rowspan=9999 | ${many(part)} || 1\n${many("|-\n| 1\n")}"),
        table(s"|-\n| Total || rowspan=9999 | ${many(part)}\n${many("|-\n| a\n")}"),
        s"$Text{|\n|+ ${many(part)}\n! Item !! Amount spent ${many(part)}\n|}"
      )
    )
    val most = Duration.ofSeconds(5).toNanos
    for (text, at) <- texts.zipWithIndex do
      withClue(at)(LargeTable.worked(read(text)) should be < most)
  }

  it should "tell another year that it names beside its sums" in {
    val old = Money.replace("(Year 2)", "(Year 1)")
    money(old).total shouldBe Some(BigDecimal(20746))
    money(old).notRead.map(_.why) shouldBe Vector("they name Year 1, Year 2; read as 2025")
    money(Money.replace("(Year 2)", "2024")).notRead.map(_.why) shouldBe
      Vector("they name 2024; read as 2025")
  }

  "A document" should "be read by the only form that knows it" in {
    val page = Document.Page(PageTitle(Title), Text)
    PublishedForm.read(page, 2025).map(_.form) shouldBe Right(FundReport.name)
    PublishedForm.read(page, 2024) shouldBe
      Left(FormProblem.Unknown(PublishedForm.All.map(_.name)))
    PublishedForm.read(page, 2025, Vector(FundReport, FundReport)) shouldBe
      Left(FormProblem.Several(Vector(FundReport.name, FundReport.name)))
  }
