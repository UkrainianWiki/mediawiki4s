package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets.{UTF_16LE, UTF_8}
import java.nio.file.{Files, Path}
import java.nio.file.attribute.FileTime
import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{
  ChangedNumber,
  Expenses,
  TableOfExpenses
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{
  Budget,
  Fund,
  Line,
  LineKey,
  LineOf,
  Origins,
  Rates,
  SourceId
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.TestWorkbook
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.WorkbookError

/** Made-up tables of expenses, as accounting programs may save them. */
class ExpenseTableSpec extends AnyFlatSpec with Matchers with InputFiles:

  import ExpenseColumn as Role
  import ExpenseProblem.*
  import Told.*

  private val Cyrillic = Charset.forName("windows-1251")

  private val Chosen =
    Columns(
      None,
      None,
      "Date",
      "Sum",
      Some("Line"),
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      PaymentColumns.Nothing
    )

  private val Signed = Chosen.copy(payments = Some(Payments.Positive))

  private def file(name: String, bytes: Array[Byte]): Path =
    Files.write(folder().resolve(name), bytes)

  private def tsv(lines: String*): Path =
    write(folder().resolve("expenses.tsv"), lines.map(_.replace("|", "\t")))

  private def csv(lines: String*): Path = write(folder().resolve("expenses.csv"), lines)

  private def read(file: Path, columns: Columns = Chosen): ExpensesRead =
    ExpenseTable.source(file, None, columns).read().fold(why => fail(why.text), identity)

  private def refused(file: Path, columns: Columns = Chosen): ExpenseProblem =
    ExpenseTable
      .source(file, None, columns)
      .rows()
      .fold(identity, rows => fail(s"${rows.size} rows"))

  private def headingsAt(file: Path, head: Option[HeadRow]): ExpenseHeadings =
    ExpenseTable.headings(file, None, head, None).fold(why => fail(why.text), identity)

  private def headings(file: Path): Vector[ExpenseHeading] = headingsAt(file, None).columns

  private def day(text: String): Option[LocalDate] = Some(LocalDate.parse(text))

  private def expense(at: Int, date: String, amount: String, line: String): ExpenseRow =
    ExpenseRow(
      at,
      day(date),
      Some(BigDecimal(amount)),
      NotChosen,
      NotChosen,
      NotChosen,
      line,
      LineCell.Text,
      NotChosen,
      "",
      PaymentAccounts.Nothing,
      PaymentWords.Nothing
    )

  /** The amounts of a table with these texts in its column of sums. */
  private def amounts(columns: Columns, texts: String*): Vector[Option[BigDecimal]] =
    read(tsv("Date|Sum|Line" +: texts.map(text => s"2026-03-31|$text|1.1")*), columns).rows
      .map(_.amount)

  private def dates(columns: Columns, texts: String*): Vector[Option[LocalDate]] =
    read(tsv("Date|Sum|Line" +: texts.map(text => s"$text|5|1.1")*), columns).rows.map(_.date)

  private def sums(texts: String*): Vector[Option[BigDecimal]] =
    texts.map(text => Some(BigDecimal(text))).toVector

  /** A cell of a workbook with this text. */
  private def text(value: String): String = s"""<c t="inlineStr"><is><t>$value</t></is></c>"""
  private def number(value: String): String = s"<c><v>$value</v></c>"
  private def dated(value: String): String = s"""<c s="1"><v>$value</v></c>"""
  private def row(cells: String*): String = cells.mkString("<row>", "", "</row>")

  private def workbook(rows: String*): TestWorkbook =
    TestWorkbook(rows.mkString)
      .having(
        "xl/styles.xml",
        """<styleSheet><cellXfs><xf numFmtId="0"/><xf numFmtId="14"/></cellXfs></styleSheet>"""
      )
      .having(
        TestWorkbook.WorkbookLinks,
        TestWorkbook.links(
          TestWorkbook.link("rId3", "worksheet", "worksheets/sheet1.xml"),
          TestWorkbook.link("rId4", "sharedStrings", "sharedStrings.xml"),
          TestWorkbook.link("rId5", "styles", "styles.xml")
        )
      )

  private def xlsx(rows: String*): Path = file("expenses.xlsx", workbook(rows*).bytes)

  "A table of expenses" should "be read from a .tsv file by the chosen columns" in {
    val table = tsv(
      "Date|Payee|Sum|Line|Currency|In fund|Fund|Budget year",
      "2026-03-31|ExampleUser|1250|1.1 Rent|XYZ|100|Main grant|2025",
      "2026-04-01|ExampleUser|40|2 Prizes|EUR|-||"
    )
    read(
      table,
      Chosen.copy(
        currency = Some("Currency"),
        inFund = Some("In fund"),
        fund = Some("Fund"),
        year = Some("Budget year")
      )
    ) shouldBe ExpensesRead(
      Vector(
        ExpenseRow(
          2,
          day("2026-03-31"),
          Some(1250),
          Is("XYZ"),
          Is(100),
          Is("Main grant"),
          "1.1 Rent",
          LineCell.Text,
          Is(2025),
          "",
          PaymentAccounts.Nothing,
          PaymentWords.Nothing
        ),
        ExpenseRow(
          3,
          day("2026-04-01"),
          Some(40),
          Is("EUR"),
          Empty,
          Empty,
          "2 Prizes",
          LineCell.Text,
          Empty,
          "",
          PaymentAccounts.Nothing,
          PaymentWords.Nothing
        )
      ),
      Vector.empty,
      Vector.empty
    )
  }

  it should "be read from a .csv file with any separator and from Windows-1251, which is told" in {
    val lines = "Дата;Сума;Стаття\r\n31.03.2026;\"1 234,56\";\"Оренда; зал\"\r\n"
    val columns = Chosen.copy(date = "Дата", amount = "Сума", line = Some("Стаття"))
    val rows = Vector(expense(2, "2026-03-31", "1234.56", "Оренда; зал"))
    read(file("a.csv", lines.getBytes(Cyrillic)), columns) shouldBe
      ExpensesRead(rows, Vector.empty, Vector(ExpenseNote.Windows1251))
    read(file("a.CSV", ("\uFEFF" + lines).getBytes(UTF_8)), columns) shouldBe
      ExpensesRead(rows, Vector.empty, Vector.empty)
    read(csv("Date,Sum,Line", "2026-03-31,\"1,234.56\",Rent")).rows shouldBe
      Vector(expense(2, "2026-03-31", "1234.56", "Rent"))
    read(csv("Date\tSum\tLine", "2026-03-31\t12,50\tRent")).rows shouldBe
      Vector(expense(2, "2026-03-31", "12.5", "Rent"))
  }

  it should "have the separator of its heading row, not of the title above" in {
    read(
      csv("Example, expenses, of 2026, all", "", "Date;Sum, all;Line", "2026-03-31;5;Rent"),
      Chosen.copy(amount = "Sum, all")
    ).rows shouldBe Vector(expense(4, "2026-03-31", "5", "Rent"))
  }

  it should "not be parted by the commas of its amounts and of the lines above" in {
    val table = csv(
      "Example account, UAH",
      "Example person, office",
      "Balance: 100,00",
      "Date;Sum;Line",
      "2026-03-30;5,00;Rent",
      "2026-03-31;6,00;Post"
    )
    headings(table).map(_.name) shouldBe Vector("Date", "Sum", "Line")
    read(table).rows.map(_.amount) shouldBe sums("5", "6")
  }

  /** Whose payments are told with as many commas as the table has columns. */
  private def statement(headings: String): Path =
    csv(
      headings +: Vector.tabulate(6)(at =>
        s"0${(at + 1).toString}.04.2026 10:00;ExampleUser, договір 1, акт 1, без ПДВ;-1 234,50;3 765,50;1.1"
      )*
    )

  it should "not be parted by the commas of what its payments were for" in {
    val table = statement("Дата;Опис;Сума;Залишок;Стаття")
    val offered = headingsAt(table, None)
    offered.head shouldBe Some(HeadRow.At(1))
    offered.separator shouldBe Some(Separator.Semicolon)
    offered.columns.map(_.name) shouldBe Vector("Дата", "Опис", "Сума", "Залишок", "Стаття")
    offered.toString should not include "ExampleUser"
    val columns = Signed.copy(date = "Дата", amount = "Сума", line = Some("Стаття"))
    read(table, columns).rows.map(_.amount) shouldBe Vector.fill(6)(Some(BigDecimal("-1234.5")))
  }

  it should "not be so where no word of its headings is known either" in {
    val table = statement("Коли;Для чого;Скільки;Лишилося;Куди")
    val offered = headingsAt(table, None)
    offered.head shouldBe None
    offered.columns.map(_.name) shouldBe Vector("A", "B", "C", "D", "E")
    offered.toString should not include "ExampleUser"
    headingsAt(table, Some(HeadRow.At(1))).columns.map(_.name) shouldBe
      Vector("Коли", "Для чого", "Скільки", "Лишилося", "Куди")
  }

  it should "be parted as the row said to have the headings is" in {
    val table = csv(
      "Example account, UAH, 2026, March",
      "",
      "Коли;Скільки;Куди;Ще",
      "31.03.2026;5,00;Rent, hall, a;",
      "31.03.2026;6,00;Post, stamps, a"
    )
    ExpenseTable.headings(table, None, None, None) shouldBe Left(WhichSeparator("expenses.csv"))
    val told = headingsAt(table, Some(HeadRow.At(3)))
    told.separator shouldBe Some(Separator.Semicolon)
    told.columns.map(_.name) shouldBe Vector("Коли", "Скільки", "Куди", "Ще")
  }

  it should "ask what parts it where two signs do so alike, and be read as a person says" in {
    val table = csv("30.03.2026;5,00;Rent", "31.03.2026;6,00;Post")
    val nowhere = Some(HeadRow.Nowhere)
    ExpenseTable.headings(table, None, nowhere, None) shouldBe Left(WhichSeparator("expenses.csv"))
    val letters = Chosen.copy(head = nowhere, date = "A", amount = "B", line = Some("C"))
    refused(table, letters) shouldBe WhichSeparator("expenses.csv")
    val semicolon = Some(Separator.Semicolon)
    ExpenseTable.headings(table, None, nowhere, semicolon).map(_.columns.map(_.name)) shouldBe
      Right(Vector("A", "B", "C"))
    ExpenseTable
      .headings(table, None, nowhere, Some(Separator.Comma))
      .map(of => (of.separator, of.columns.size)) shouldBe Right((Some(Separator.Comma), 2))
    read(table, letters.copy(separator = semicolon)).rows.map(_.amount) shouldBe sums("5", "6")
  }

  it should "be asked about where rows cut short make a comma look better" in {
    val table = csv(
      "Коли;Скільки;Куди;Ще",
      "30.03.2026;5,00;Rent;x",
      "30.03.2026;5,00;Rent",
      "31.03.2026;6,00;Post;x",
      "31.03.2026;6,00;Post"
    )
    ExpenseTable.headings(table, None, None, None) shouldBe Left(WhichSeparator("expenses.csv"))
    val columns = Chosen.copy(date = "Коли", amount = "Скільки", line = Some("Куди"))
    read(table, columns).rows should have size 4
  }

  it should "be read from a workbook with its dates and numbers" in {
    val table = xlsx(
      row(text("Example expenses")),
      row(text("Date"), text("Sum"), text("Line")),
      row(dated("46112"), number("1.234"), text("Rent")),
      row(dated("46113.5"), number("-1234.5"), text("Rent"))
    )
    read(table, Signed) shouldBe ExpensesRead(
      Vector(
        expense(3, "2026-03-31", "1.234", "Rent"),
        expense(4, "2026-04-01", "-1234.5", "Rent")
      ),
      Vector.empty,
      Vector(ExpenseNote.Aside(Vector(1)))
    )
  }

  /** The workbook with these ranges merged. */
  private def merging(table: TestWorkbook, ranges: String*): Path =
    val sheet = table.parts
      .collectFirst { case (TestWorkbook.SheetPart, xml) => xml }
      .getOrElse(fail("no sheet"))
    val cells = ranges.map(range => s"""<mergeCell ref="$range"/>""")
    val merged = table.having(
      TestWorkbook.SheetPart,
      sheet.replace(
        "</sheetData>",
        cells.mkString("</sheetData><mergeCells>", "", "</mergeCells>")
      )
    )
    file("merged.xlsx", merged.bytes)

  it should "count a merged amount once, on its first row" in {
    val table = workbook(
      row(text("Date"), text("Sum"), text("Line"), text("In fund")),
      row(dated("46112"), number("10"), text("Rent"), number("2")),
      row(dated("46112"), number("10"), text("Prizes"), number("2")),
      row(dated("46112"), "<c><f>A1*2</f></c>", text("Travel"), number("1"))
    )
    val found =
      read(merging(table, "B2:B3", "D2:D3"), Chosen.copy(inFund = Some("In fund")))
    found.rows.map(_.amount) shouldBe Vector(Some(BigDecimal(10)), None, None)
    found.rows.map(_.inFund) shouldBe Vector(Is(BigDecimal(2)), Unknown(""), Is(BigDecimal(1)))
    found.notes shouldBe Vector(
      ExpenseNote.NotRead("Sum", Vector(4)),
      ExpenseNote.AmountAbove("Sum", Vector(3)),
      ExpenseNote.AmountAbove("In fund", Vector(3))
    )
  }

  it should "have a merged day, line, currency, fund or year in every row that it covers" in {
    val table = workbook(
      row(
        Vector("Date", "Sum", "Line", "Currency", "Year", "Fund").map(text)*
      ),
      row(dated("46112"), number("10"), text("Rent"), text("USD"), number("2025"), text("Main")),
      "<row><c/><c><v>10</v></c></row>",
      "<row><c/><c><v>20</v></c></row>"
    )
    val columns = Chosen.copy(
      currency = Some("Currency"),
      year = Some("Year"),
      fund = Some("Fund")
    )
    val found =
      read(merging(table, "A2:A4", "C2:C4", "D2:D4", "E2:E4", "F2:F4"), columns)
    def one(at: Int, sum: Int): ExpenseRow =
      ExpenseRow(
        at,
        day("2026-03-31"),
        Some(sum),
        Is("USD"),
        NotChosen,
        Is("Main"),
        "Rent",
        LineCell.Text,
        Is(2025),
        "",
        PaymentAccounts.Nothing,
        PaymentWords.Nothing
      )
    found shouldBe ExpensesRead(
      Vector(one(2, 10), one(3, 10), one(4, 20)),
      Vector.empty,
      Vector.empty
    )
  }

  it should "tell a formula without a value in any column" in {
    val table = workbook(
      row(Vector("Date", "Sum", "Line", "Currency", "Fund").map(text)*),
      row(dated("46112"), number("10"), text("Rent"), text("USD"), text("Main")),
      row("<c/>", number("10"), "<c><f>B1</f></c>", "<c><f>B1</f></c>", "<c><f>B1</f></c>")
    )
    val columns = Chosen.copy(currency = Some("Currency"), fund = Some("Fund"))
    val found = read(file("formulas.xlsx", table.bytes), columns)
    found.totals shouldBe empty
    found.rows.map(_.currency) shouldBe Vector(Is("USD"), Unknown(""))
    found.rows.map(_.fund) shouldBe Vector(Is("Main"), Unknown(""))
    found.notes shouldBe Vector(
      ExpenseNote.NotRead("Line", Vector(3)),
      ExpenseNote.NotRead("Fund", Vector(3)),
      ExpenseNote.UnknownCurrency(Vector(3))
    )
  }

  it should "ask for the sheet where a workbook has several" in {
    val sheets = workbook(row(text("Date"), text("Sum"), text("Line")), row(dated("46112")))
      .having(
        TestWorkbook.WorkbookPart,
        TestWorkbook.workbook(
          """<sheet name="Expenses" sheetId="1" r:id="rId3"/>
            |<sheet name="Notes" sheetId="2" r:id="b"/>""".stripMargin
        )
      )
      .having(
        TestWorkbook.WorkbookLinks,
        TestWorkbook.links(
          TestWorkbook.link("rId3", "worksheet", "worksheets/sheet1.xml"),
          TestWorkbook.link("b", "worksheet", "worksheets/sheet2.xml")
        )
      )
      .having("xl/worksheets/sheet2.xml", TestWorkbook.sheet(row(text("Example"))))
    val table = file("two.xlsx", sheets.bytes)
    refused(table) shouldBe WhichSheet("two.xlsx", Vector("Expenses", "Notes"))
    ExpenseTable.headings(table, Some("Gone"), None, None) shouldBe Left(
      NoSheet("two.xlsx", "Gone")
    )
    ExpenseTable.headings(table, Some("Expenses"), None, None).map(_.columns.map(_.name)) shouldBe
      Right(Vector("Date", "Sum", "Line"))
  }

  it should "find its headings below a title" in {
    val table = tsv(
      "Expenses of the year",
      "Period|2026-01-01",
      "",
      "No|Date|Sum|Line",
      "1|2026-03-31|5|Rent"
    )
    headingsAt(table, None).head shouldBe Some(HeadRow.At(4))
    headings(table).map(_.name) shouldBe Vector("No", "Date", "Sum", "Line")
    read(table) shouldBe ExpensesRead(
      Vector(expense(5, "2026-03-31", "5", "Rent")),
      Vector.empty,
      Vector(ExpenseNote.Aside(Vector(1, 2)))
    )
  }

  "Dates" should "be read in the forms that tell the day" in {
    dates(
      Chosen,
      "2026-03-31",
      "31.03.2026",
      "1.4.26",
      "2026-03-31T10:15:00",
      "31.03.2026 10:15",
      "03/03/2026"
    ) shouldBe Vector(
      day("2026-03-31"),
      day("2026-03-31"),
      day("2026-04-01"),
      day("2026-03-31"),
      day("2026-03-31"),
      day("2026-03-03")
    )
  }

  it should "be day first or month first by another date of the column" in {
    dates(Chosen, "03/04/2026", "25/04/2026") shouldBe Vector(day("2026-04-03"), day("2026-04-25"))
    dates(Chosen, "03/04/2026", "04/25/2026") shouldBe Vector(day("2026-03-04"), day("2026-04-25"))
  }

  it should "be asked about where the column does not tell, and be as the person says" in {
    val table = tsv("Date|Sum|Line", "2026-03-31|5|Rent", "03/04/2026|5|Rent")
    refused(table) shouldBe Unanswered(
      "expenses.tsv",
      Vector(ExpenseQuestion.DayOrMonth("Date", "03/04/2026"))
    )
    dates(Chosen.copy(dates = Some(DateOrder.DayFirst)), "03/04/2026") shouldBe
      Vector(day("2026-04-03"))
    dates(Chosen.copy(dates = Some(DateOrder.MonthFirst)), "03/04/2026") shouldBe
      Vector(day("2026-03-04"))
    refused(tsv("Date|Sum|Line", "03/04/2026|5|a", "25/04/2026|5|a", "04/25/2026|5|a")) shouldBe
      Unanswered("expenses.tsv", Vector(ExpenseQuestion.DayOrMonth("Date", "03/04/2026")))
  }

  it should "tell those of another form than the person said" in {
    val table = tsv("Date|Sum|Line", "03/04/2026|5|Rent", "25/04/2026|5|Rent")
    val found = read(table, Chosen.copy(dates = Some(DateOrder.MonthFirst)))
    found.rows.map(_.date) shouldBe Vector(day("2026-03-04"), day("2026-04-25"))
    found.notes shouldBe Vector(ExpenseNote.OtherForms("Date"))
  }

  it should "be asked about where a workbook has made dates of some" in {
    val table = xlsx(
      row(text("Date"), text("Sum"), text("Line")),
      row(dated("46085"), number("5"), text("a")),
      row(text("25/04/2026"), number("5"), text("a")),
      row(dated("46112"), number("5"), text("a"))
    )
    refused(table) shouldBe Unanswered(
      "expenses.xlsx",
      Vector(ExpenseQuestion.TurnedDates("Date", "2026-03-04", "25/04/2026"))
    )
    headings(table).flatMap(_.asked) shouldBe
      Vector(ExpenseQuestion.TurnedDates("Date", "2026-03-04", "25/04/2026"))
    def dates(are: TrueDates) = read(table, Chosen.copy(trueDates = Some(are))).rows.map(_.date)
    dates(TrueDates.Right) shouldBe
      Vector(day("2026-03-04"), day("2026-04-25"), day("2026-03-31"))
    dates(TrueDates.Turned) shouldBe
      Vector(day("2026-04-03"), day("2026-04-25"), day("2026-03-31"))
    read(
      xlsx(
        row(text("Date"), text("Sum"), text("Line")),
        row(dated("46112"), number("5"), text("a")),
        row(text("25/04/2026"), number("5"), text("a"))
      )
    ).rows should have size 2
  }

  it should "have a time after them, and nothing else" in {
    dates(
      Chosen,
      "2026-03-31T10:00:00.123Z",
      "31.03.2026 10:00",
      "31.03.2026, 9:05:07 PM",
      "31.03.2026 10:00:00+03:00",
      "31.03.2026 10:00 UTC+3",
      "31.03.2026 10:00 EET"
    ) shouldBe Vector.fill(6)(day("2026-03-31"))
    val named = tsv(
      "Date|Sum|Line",
      "31.03.2026 14:05|5|a",
      "31.03.2026 14:05 ExampleUser|5|a",
      "31.03.2026 14:05;ExampleUser|5|a"
    )
    read(named).rows.map(_.date) shouldBe Vector(day("2026-03-31"), None, None)
    read(named).notes shouldBe Vector(ExpenseNote.NotRead("Date", Vector(3, 4)))
    headings(named).toString should not include "ExampleUser"
  }

  it should "be none where there is no such day, which is told" in {
    val found = read(tsv("Date|Sum|Line", "31.02.2026|5|Rent", "|6|Rent", "soon|7|Rent"))
    found.rows.map(_.date) shouldBe Vector(None, None, None)
    found.rows.map(_.at) shouldBe Vector(2, 3, 4)
    found.notes shouldBe Vector(ExpenseNote.NotRead("Date", Vector(2, 4)))
  }

  "Amounts" should "be read as people write them" in {
    amounts(Chosen, "1 234,56", "1\u00a0234,56", "0,5", "12", "7,00 €", "€ 8", "9 грн") shouldBe
      sums("1234.56", "1234.56", "0.5", "12", "7", "8", "9")
    amounts(Signed, "1,234.56", "1234.5", "$12.00", "-$3", "12.50 USD") shouldBe
      sums("1234.56", "1234.5", "12", "-3", "12.5")
  }

  it should "be refunds with a minus or in brackets" in {
    amounts(Signed, "5", "(12.00)", "-12", "−1 234,56") shouldBe sums("5", "-12", "-12", "-1234.56")
  }

  it should "be asked about where a point may stand for thousands" in {
    Vector("1.234", "1,234", "(1.234)").foreach { text =>
      refused(tsv("Date|Sum|Line", s"2026-03-31|$text|Rent"), Signed) shouldBe
        Unanswered("expenses.tsv", Vector(ExpenseQuestion.Thousands("Sum", text)))
    }
    amounts(Signed.copy(decimal = Some(',')), "1.234", "1,234", "(1.234)") shouldBe
      sums("1234", "1.234", "-1234")
    amounts(Chosen.copy(decimal = Some('.')), "1.234", "1,234") shouldBe sums("1.234", "1234")
  }

  it should "be read by the other amounts of the column" in {
    amounts(Chosen, "1.234", "12,50") shouldBe sums("1234", "12.5")
    amounts(Chosen, "1,234", "12.50") shouldBe sums("1234", "12.5")
    amounts(Chosen, "1.234", "1.234.567") shouldBe sums("1234", "1234567")
  }

  private def currencies(rows: String*): ExpensesRead =
    read(
      tsv(
        "Date|Sum|Line|Currency" +: rows.map(row => s"2026-03-31|${row.replace("/", "|Rent|")}")*
      ),
      Chosen.copy(currency = Some("Currency"))
    )

  "A currency" should "be told by its column, by a sign, or by both where they agree" in {
    val found = currencies("12.50 USD/usd", "$12/USD", "5/₴", "5 грн/UAH", "€5/", "5/")
    found.rows.map(_.currency) shouldBe
      Vector(Is("USD"), Is("USD"), Is("UAH"), Is("UAH"), Is("EUR"), Empty)
    found.rows.map(_.amount) shouldBe sums("12.5", "12", "5", "5", "5", "5")
    found.notes shouldBe empty
  }

  it should "be told by its number too" in {
    val found = currencies("5/980", "$5/840", "5/978", "5/36", "5/036", "5/000", "5/532", "5/123")
    found.rows.map(_.currency) shouldBe Vector(
      Is("UAH"),
      Is("USD"),
      Is("EUR"),
      Unknown("36"),
      Is("AUD"),
      // None has it, two have it, and none knows it.
      Unknown("000"),
      Unknown("532"),
      Unknown("123")
    )
  }

  it should "not be known where two are told, or none for certain" in {
    val found = currencies("$12.00/UAH", "5/$", "5/Euro", "$5€/USD")
    found.rows.map(_.currency) shouldBe
      Vector(Unknown("UAH $"), Unknown("$"), Unknown("Euro"), Unknown("USD $ €"))
    found.notes shouldBe Vector(ExpenseNote.UnknownCurrency(Vector(2, 3, 4, 5)))
  }

  it should "be the table's only where nothing tells another" in {
    val found = read(
      tsv("Date|Sum|Line", "2026-03-31|$12.00|a", "2026-03-31|12.00 €|a", "2026-03-31|100|a")
    )
    found.rows.map(_.currency) shouldBe Vector(Unknown("$"), Is("EUR"), NotChosen)
    found.notes shouldBe Vector(ExpenseNote.UnknownCurrency(Vector(2)))
  }

  /** A workbook whose sums have these formats. */
  private def formatted(currencies: Vector[String], codes: String*): Path =
    val formats = codes.zipWithIndex.map { (code, at) =>
      s"""<numFmt numFmtId="${(at + 164).toString}" formatCode="$code"/>"""
    }
    val styles = Vector(0, 14) ++ codes.indices.map(_ + 164) :+ 44
    val rows = (2 until styles.size).map { style =>
      row(
        dated("46112"),
        s"""<c s="${style.toString}"><v>12</v></c>""",
        text("Rent"),
        text(currencies.lift(style - 2).getOrElse(""))
      )
    }
    val table = workbook(row(Vector("Date", "Sum", "Line", "Currency").map(text)*) +: rows*).having(
      "xl/styles.xml",
      s"""<styleSheet><numFmts>${formats.mkString}</numFmts><cellXfs>${styles
          .map(id => s"""<xf numFmtId="${id.toString}"/>""")
          .mkString}</cellXfs></styleSheet>"""
    )
    file("formatted.xlsx", table.bytes)

  it should "be told by the format of a workbook's cell too" in {
    val codes = Vector(
      "[$$-409]#,##0.00",
      "#,##0.00 &quot;₴&quot;",
      "[$USD] #,##0.00",
      "#,##0.00 &quot;zł&quot;",
      "#,##0.00"
    )
    val alone = read(formatted(Vector.empty, codes*))
    alone.rows.map(_.amount) shouldBe Vector.fill(6)(Some(BigDecimal(12)))
    alone.rows.map(_.currency) shouldBe
      Vector(Unknown("$"), Is("UAH"), Is("USD"), Unknown("zł"), NotChosen, Unknown("¤"))
    alone.notes shouldBe Vector(ExpenseNote.UnknownCurrency(Vector(2, 5, 7)))
    val beside = read(
      formatted(Vector("USD", "USD", "USD", "PLN", "EUR", "EUR"), codes*),
      Chosen.copy(currency = Some("Currency"))
    )
    beside.rows.map(_.currency) shouldBe Vector(
      Is("USD"),
      Unknown("USD ₴"),
      Is("USD"),
      Unknown("PLN zł"),
      Is("EUR"),
      Is("EUR")
    )
  }

  it should "be told where a sign stands in the fund's column" in {
    val table = tsv("Date|Sum|Line|In fund", "2026-03-31|12|a|$5", "2026-03-31|12|a|6")
    val found = read(table, Chosen.copy(inFund = Some("In fund")))
    found.rows.map(_.inFund) shouldBe Vector(Is(BigDecimal(5)), Is(BigDecimal(6)))
    found.notes shouldBe Vector(ExpenseNote.MarksInFund("In fund", Vector("$")))
  }

  "Payments" should "be asked about wherever an amount is negative" in {
    val table =
      tsv(
        "Date|Sum|Line",
        "2026-03-31|-5|a",
        "2026-03-31|-6.50|a",
        "2026-03-31|3|a",
        "2026-03-31|0|a"
      )
    refused(table) shouldBe
      Unanswered("expenses.tsv", Vector(ExpenseQuestion.Negative("Sum", "-5")))
    read(table, Signed).rows.map(_.amount) shouldBe sums("-5", "-6.5", "3", "0")
    read(table, Chosen.copy(payments = Some(Payments.Negative))).rows.map(_.amount) shouldBe
      sums("5", "6.5", "-3", "0")
    val few = Vector("2026-03-31|6|a", "2026-03-31|7|a", "2026-03-31|8|", "2026-03-31|-5|")
    refused(tsv("Date|Sum|Line" +: few*)) shouldBe
      Unanswered("expenses.tsv", Vector(ExpenseQuestion.Negative("Sum", "-5")))
    read(tsv("Date|Sum|Line" +: few.dropRight(1)*)).rows should have size 3
  }

  it should "be told where none is one, as by a wrong answer on the minus" in {
    def notes(payments: Payments, amounts: String*) =
      val rows = amounts.map(sum => s"2026-03-31|$sum|a")
      read(tsv("Date|Sum|Line" +: rows*), Chosen.copy(payments = Some(payments))).notes
    notes(Payments.Positive, "-5", "-6", "0") shouldBe Vector(ExpenseNote.OnlyReceived)
    notes(Payments.Negative, "5", "6") shouldBe Vector(ExpenseNote.OnlyReceived)
    notes(Payments.Negative, "5", "-6") shouldBe empty
    // A year's statement, whose payments have the other sign.
    notes(Payments.Positive, "-100", "-50", "-70", "5000") shouldBe
      Vector(ExpenseNote.MostlyReceived)
    notes(Payments.Negative, "-100", "-50", "-70", "5000") shouldBe empty
    notes(Payments.Positive, "0") shouldBe empty
  }

  it should "be asked about once, and for the fund's currency where only that tells it" in {
    val inFund = Chosen.copy(inFund = Some("In fund"))
    refused(tsv("Date|Sum|Line|In fund", "2026-03-31|-5|a|-1", "2026-03-31||a|-2"), inFund) shouldBe
      Unanswered("expenses.tsv", Vector(ExpenseQuestion.Negative("Sum", "-5")))
    refused(tsv("Date|Sum|Line|In fund", "2026-03-31|5|a|1", "2026-03-31||a|-2"), inFund) shouldBe
      Unanswered("expenses.tsv", Vector(ExpenseQuestion.Negative("In fund", "-2")))
    headings(tsv("Date|Sum|Line|Balance|In fund currency", "2026-03-31|-5|a|-9|-1"))
      .flatMap(_.asked) shouldBe Vector(
      ExpenseQuestion.Negative("Sum", "-5"),
      ExpenseQuestion.Negative("Balance", "-9"),
      ExpenseQuestion.Negative("In fund currency", "-1")
    )
  }

  it should "be asked about at each column of sums, since a person may choose any of them" in {
    // The page's tests have this answer too, in "have the sums asked about anew".
    val table =
      tsv("Date|Sum|Total|Plain", "2026-03-31|1.234|6.543|7.00", "2026-04-01|-5|-6|8.50")
    headings(table).map(of => (of.name, of.proposal, of.examples, of.asked)) shouldBe Vector(
      ("Date", Some(Role.Date), Vector("2026-03-31", "2026-04-01"), Vector.empty),
      (
        "Sum",
        Some(Role.Amount),
        Vector("1.234", "-5"),
        Vector(ExpenseQuestion.Thousands("Sum", "1.234"), ExpenseQuestion.Negative("Sum", "-5"))
      ),
      (
        "Total",
        None,
        Vector("6.543", "-6"),
        Vector(ExpenseQuestion.Thousands("Total", "6.543"), ExpenseQuestion.Negative("Total", "-6"))
      ),
      ("Plain", None, Vector("7.00", "8.50"), Vector.empty)
    )
  }

  it should "be asked about without an example where the column's values are not shown" in {
    val table =
      tsv("Date|Sum|Paid", "2026-03-31|5|-6", "2026-04-01|5|-7", "2026-04-02|5|ExampleUser")
    headings(table).last.examples shouldBe empty
    headings(table).last.asked shouldBe Vector(ExpenseQuestion.Negative("Paid", ""))
  }

  it should "be read once it is answered what the chosen column can be asked about" in {
    // Of none of these the values are shown, and each may be chosen.
    val table = tsv(
      "Date|Sum|Paid|Опис|Remark|When",
      "2026-03-31|5|1.234|2.345|ExampleUser|03/04/2026",
      "2026-04-01|5|-7|8|3.456|ExampleUser",
      "2026-04-02|5|ExampleUser|9|ExampleUser|04/05/2026"
    )
    val of = headings(table).map(one => one.name -> one).toMap
    val made = ExpenseQuestion.Thousands(_, "")
    for name <- Vector("Paid", "Опис", "Remark", "When") do of(name).examples shouldBe empty
    of("Paid").asked shouldBe Vector(made("Paid"), ExpenseQuestion.Negative("Paid", ""))
    of("Опис").asked shouldBe Vector(made("Опис"))
    of("Remark").asked shouldBe Vector(made("Remark"))
    of("When").asked shouldBe Vector(ExpenseQuestion.DayOrMonth("When", ""))
    val bare = Chosen.copy(line = None)
    refused(table, bare.copy(amount = "Paid")) shouldBe a[Unanswered]
    read(
      table,
      bare.copy(amount = "Paid", decimal = Some(','), payments = Some(Payments.Positive))
    ).rows.map(_.amount) shouldBe Vector(Some(BigDecimal(1234)), Some(BigDecimal(-7)), None)
    // The document's number may be chosen as the sum too.
    val numbered = tsv("Date|Sum|Document number", "2026-03-31|5|1.234", "2026-04-01|5|-7")
    headings(numbered).last.asked shouldBe
      Vector(made("Document number"), ExpenseQuestion.Negative("Document number", ""))
    refused(numbered, bare.copy(amount = "Document number")) shouldBe a[Unanswered]
    // The column of a payee is never chosen as the sum, so nothing is asked of it.
    headings(tsv("Date|Sum|Payee", "2026-03-31|5|1.234")).last.asked shouldBe empty
  }

  it should "have a column of their own, whichever sign is written there" in {
    val own = Chosen.copy(payments = Some(Payments.OwnColumn(Some("Received"))))
    def paid(rows: String*): ExpensesRead =
      read(tsv("Date|Sum|Line|Received" +: rows.map("2026-03-31|" + _)*), own)
    paid("5|a|", "6|a|0.00", "|a|7", "0|a|8", "-1|a|").rows.map(_.amount) shouldBe
      sums("5", "6", "-7", "-8", "-1")
    paid("-5|a|", "-6|a|", "|a|7").rows.map(_.amount) shouldBe sums("5", "6", "-7")
    val both = paid("5|a|7", "1|a|")
    both.rows.map(_.amount) shouldBe Vector(None, Some(BigDecimal(1)))
    both.notes shouldBe Vector(ExpenseNote.NotRead("Sum", Vector(2)))
  }

  it should "have no sign from balances, turnovers and totals" in {
    def amounts(received: Option[String], rows: String*): Vector[Option[BigDecimal]] =
      read(
        tsv("Date|Sum|Line|Received" +: rows*),
        Chosen.copy(payments = Some(Payments.OwnColumn(received)))
      ).rows.map(_.amount)
    amounts(
      None,
      "Opening balance|5000||",
      "2026-03-01|-100|a|",
      "2026-03-02|-200|a|",
      "2026-03-03|-300|a|",
      "Turnover|600||",
      "Closing balance|4400||"
    ) shouldBe sums("100", "200", "300")
    amounts(None, "2026-03-01|-10|a|", "Total|10||", "Total|10||") shouldBe sums("10")
    // Known for a total by its sum alone.
    amounts(None, "2026-03-01|-10|a|", "2026-03-02|-20|a|", "2026-03-03|50|a|", "|20||") shouldBe
      sums("10", "20", "-50")
    amounts(
      Some("Received"),
      "2026-03-01|5|a|",
      "2026-03-02||a|7",
      "Turnover|||-7",
      "Closing balance|||-8"
    ) shouldBe sums("5", "-7")
  }

  it should "have the same sign in the fund's currency" in {
    val table =
      tsv("Date|Sum|Line|In fund", "2026-03-31|-50|a|5", "2026-03-31|-60|a|-6", "2026-03-31|10|a|1")
    val found = read(
      table,
      Chosen.copy(inFund = Some("In fund"), payments = Some(Payments.Negative))
    )
    found.rows.map(_.amount) shouldBe sums("50", "60", "-10")
    found.rows.map(_.inFund.known) shouldBe sums("5", "6", "-1")
  }

  it should "have a sum in the fund's currency only where they have one of their own" in {
    val own = Chosen.copy(
      payments = Some(Payments.OwnColumn(Some("Received"))),
      inFund = Some("In fund")
    )
    def inFund(rows: String*): Vector[Told[BigDecimal]] =
      read(tsv("Date|Sum|Line|Received|In fund" +: rows.map("2026-03-31|" + _)*), own).rows
        .map(_.inFund)
    inFund("5|a|2|0.1", "5|a||0.2") shouldBe Vector(Unknown("0.1"), Is(BigDecimal("0.2")))
    inFund("5|a|2|", "5|a||0.2") shouldBe Vector(Empty, Is(BigDecimal("0.2")))
    inFund("-5|a||-1", "|a||-2", "|a|7|3") shouldBe
      Vector(Is(BigDecimal(1)), Is(BigDecimal(2)), Is(BigDecimal(-3)))
  }

  it should "have the sign of the fund's currency alone by the rows that have both" in {
    val columns = Chosen.copy(inFund = Some("In fund"))
    def alone(payments: Payments, rows: String*): Told[BigDecimal] =
      read(
        tsv("Date|Sum|Line|In fund" +: rows.map("2026-03-31|" + _)*),
        columns.copy(payments = Some(payments))
      ).rows.last.inFund
    alone(Payments.Negative, "-50|a|5", "|a|6") shouldBe Is(BigDecimal(6))
    alone(Payments.Negative, "-50|a|5", "|a|-6") shouldBe Is(BigDecimal(-6))
    alone(Payments.Negative, "-50|a|-5", "|a|-6") shouldBe Is(BigDecimal(6))
    alone(Payments.Positive, "50|a|-5", "|a|-6") shouldBe Is(BigDecimal(6))
    alone(Payments.Negative, "|a|-5", "|a|-6") shouldBe Is(BigDecimal(6))
    alone(Payments.Positive, "|a|5", "|a|-6") shouldBe Is(BigDecimal(-6))
  }

  it should "not be known by the fund's currency alone where no row tells its sign" in {
    def told(payments: Option[Payments], rows: String*): ExpensesRead =
      read(
        tsv("Date|Sum|Line|In fund" +: rows.map("2026-03-31|" + _)*),
        Chosen.copy(inFund = Some("In fund"), payments = payments)
      )
    val asked = Vector(ExpenseNote.UnknownSign("In fund", Vector(3)))
    val apart = told(Some(Payments.Negative), "-50|a|", "|a|6")
    apart.rows.map(_.inFund) shouldBe Vector(Empty, Unknown("6"))
    apart.notes shouldBe asked
    told(Some(Payments.Positive), "50|a|", "|a|-6").notes shouldBe asked
    val both = told(Some(Payments.Negative), "-50|a|5", "|a|6", "-50|a|-5")
    both.rows.map(_.inFund.known) shouldBe Vector(Some(BigDecimal(5)), None, Some(BigDecimal(5)))
    both.notes shouldBe asked
    val received = read(
      tsv(
        "Date|Sum|Line|Received|In fund",
        "2026-03-31|5|a||",
        "2026-03-31||a|7|",
        "2026-03-31||a||2"
      ),
      Chosen.copy(inFund = Some("In fund"), payments = Some(Payments.OwnColumn(Some("Received"))))
    )
    received.rows.map(_.inFund) shouldBe Vector(Empty, Empty, Unknown("2"))
    // Without any minus there is but one way to write a payment.
    told(None, "50|a|", "|a|6").rows.map(_.inFund) shouldBe Vector(Empty, Is(BigDecimal(6)))
  }

  it should "have no sign in the fund's currency from a balance or a total" in {
    def read3(payments: Payments, rows: String*): ExpensesRead =
      read(
        tsv("Date|Sum|Line|In fund" +: rows*),
        Chosen.copy(inFund = Some("In fund"), payments = Some(payments))
      )
    val balance = read3(
      Payments.Negative,
      "2026-03-01|-1000|1.1|",
      "2026-03-02||1.1|40",
      "Closing balance|50000||1200"
    )
    balance.rows.map(_.inFund) shouldBe Vector(Empty, Unknown("40"))
    balance.notes shouldBe Vector(
      ExpenseNote.UnknownSign("In fund", Vector(3)),
      ExpenseNote.Aside(Vector(4))
    )
    val total = read3(
      Payments.Positive,
      "2026-03-01|1000|1.1|",
      "2026-03-02||1.1|-40",
      "Total|1000||-40"
    )
    total.rows.map(_.inFund) shouldBe Vector(Empty, Unknown("40"))
    total.totals.map(_.at) shouldBe Vector(4)
    val alone = read3(Payments.Negative, "2026-03-01||1.1|-10", "2026-03-02||1.1|-5", "|||-15")
    alone.rows.map(_.inFund) shouldBe Vector(Is(BigDecimal(10)), Is(BigDecimal(5)))
    alone.totals shouldBe Vector(ExpenseTotal(4, Some(15), Some(2)))
  }

  "A line's number" should "be told as a number or a date where a workbook has it so" in {
    val table = xlsx(
      row(text("Date"), text("Sum"), text("Line")),
      row(dated("46112"), number("5"), number("2.1000000000000001")),
      row(dated("46112"), number("5"), text("2.10")),
      row(dated("46112"), number("5"), dated("46082")),
      row(dated("46112"), number("5"), number("100"))
    )
    read(table).rows.map(row => (row.written, row.as)) shouldBe Vector(
      ("2.1", LineCell.Number),
      ("2.10", LineCell.Text),
      ("2026-03-01", LineCell.Day(LocalDate.of(2026, 3, 1))),
      ("100", LineCell.Number)
    )
  }

  it should "be asked about where a workbook has a number or a date for it" in {
    def cells(line: String): String = row(dated("46112"), number("5"), line)
    val table = xlsx(
      row(text("Date"), text("Sum"), text("Line")),
      cells(number("2.1")),
      cells(text("2.10")),
      cells(dated("46082")),
      cells(dated("37316")),
      cells(number("3.4"))
    )
    val fund =
      Fund(
        "main",
        "Example grant",
        "USD",
        LocalDate.of(2026, 1, 1),
        LocalDate.of(2026, 12, 31),
        false
      )
    def line(number: String): Line =
      val key = s"line-${number.replace('.', '-')}"
      Line(
        "main",
        None,
        LineKey.read(key).getOrElse(fail(key)),
        None,
        Some(number),
        s"Costs $number",
        None,
        None,
        None,
        LineOf.Nothing,
        None,
        None,
        Origins(SourceId("s1"), None, None, None)
      )
    val budget =
      Budget(Vector(fund), Vector("2.1", "2.10", "1.3", "1.3.2", "3.4").map(line), Vector.empty)
    val placed = Expenses.placed(
      Vector(
        TableOfExpenses(
          "a.xlsx",
          Some("main"),
          Some("USD"),
          Set.empty,
          ExpenseTable.isPlainText("a.xlsx"),
          namesLines = true,
          read(table).rows
        )
      ),
      budget,
      Vector.empty,
      Vector.empty,
      Rates(Vector.empty),
      LocalDate.of(2026, 10, 1)
    )
    placed.spent.map((line, rows) => line.key.value -> rows.map(_.at)) shouldBe
      Map("line-2-10" -> Vector(3), "line-3-4" -> Vector(6))
    placed.ways.map(way => (way.written, way.changed, way.likely.map(_.map(_.value)))) shouldBe
      Vector(
        (
          "2.1",
          Some(ChangedNumber.LostZero(Vector("2.1", "2.10"))),
          Some(Vector("line-2-1", "line-2-10"))
        ),
        ("2026-03-01", Some(ChangedNumber.Date(Vector("1.3"))), Some(Vector("line-1-3"))),
        (
          "2002-03-01",
          Some(ChangedNumber.Date(Vector("1.3.2", "1.3"))),
          Some(Vector("line-1-3-2", "line-1-3"))
        )
      )
  }

  "A bank's statement with a line added by hand" should "be read, and all else of it told" in {
    val statement = csv(
      "Виписка за рахунком;;;;;;;",
      "Рахунок;000000;;Валюта;UAH;;;",
      "Період;01.03.2026 - 31.03.2026;;;;;;",
      "Вхідний залишок;;;;5000,00;;;",
      "",
      "Дата операції;Контрагент;Призначення;Валюта операції;Сума операції;Сума у валюті рахунку;Залишок;Стаття бюджету",
      "02.03.2026 14:05;ExampleUser;Example, rent;UAH;-1 200,00;-1 200,00;3 800,00;1.1 Оренда",
      "03.03.2026 09:00;ExampleUser;Example;UAH;-50,00;-50,00;3 750,00;",
      "04.03.2026 10:30;ExampleUser;Example;EUR;-10,00;-500,00;3 250,00;2 Призи",
      "05.03.2026 11:00;ExampleUser;Example;UAH;9 000,00;9 000,00;12 250,00;",
      "06.03.2026 12:00;ExampleUser;Example;UAH;200,00;200,00;12 450,00;1.1 Оренда",
      "Оборот за період;;;;;7 450,00;;",
      "Вихідний залишок;;;;;12 450,00;;",
      "Example Bank;;;;;;;"
    )
    val offered = headingsAt(statement, None)
    offered.head shouldBe Some(HeadRow.At(6))
    offered.columns.map(_.proposal) shouldBe Vector(
      Some(Role.Date),
      Some(Role.Payee),
      Some(Role.Purpose),
      Some(Role.Currency),
      None,
      None,
      None,
      Some(Role.Line)
    )
    offered.columns.map(_.examples.size) shouldBe Vector(3, 0, 0, 2, 3, 3, 3, 2)
    val columns = Chosen.copy(
      date = "Дата операції",
      amount = "Сума операції",
      line = Some("Стаття бюджету"),
      currency = Some("Валюта операції")
    )
    refused(statement, columns) shouldBe Unanswered(
      "expenses.csv",
      Vector(ExpenseQuestion.Negative("Сума операції", "-1 200,00"))
    )
    val found = read(statement, columns.copy(payments = Some(Payments.Negative)))
    found.rows shouldBe Vector(
      expense(7, "2026-03-02", "1200", "1.1 Оренда").copy(currency = Is("UAH")),
      expense(8, "2026-03-03", "50", "").copy(currency = Is("UAH")),
      expense(9, "2026-03-04", "10", "2 Призи").copy(currency = Is("EUR")),
      expense(10, "2026-03-05", "-9000", "").copy(currency = Is("UAH")),
      expense(11, "2026-03-06", "-200", "1.1 Оренда").copy(currency = Is("UAH"))
    )
    found.totals shouldBe empty
    found.notes shouldBe Vector(ExpenseNote.Aside(Vector(1, 2, 3, 4, 12, 13, 14)))
    val ofAccount = columns.copy(
      amount = "Сума у валюті рахунку",
      currency = None,
      payments = Some(Payments.Negative)
    )
    read(statement, ofAccount).rows.map(_.amount) shouldBe
      sums("1200", "50", "500", "-9000", "-200")
    read(statement, ofAccount).notes shouldBe
      Vector(ExpenseNote.Aside(Vector(1, 2, 3, 4, 12, 13, 14)))
  }

  it should "be no reason to leave out an undated row with a line" in {
    val found =
      read(tsv("Date|Sum|Line|Purpose", "2026-03-31|5|a|x", "|6|Rent|balance of the rent"))
    found.rows.map(_.at) shouldBe Vector(2, 3)
    found.notes shouldBe empty
  }

  "What cannot be read" should "leave its row and be told" in {
    val table = tsv(
      "Date|Sum|Line|In fund|Year",
      "2026-03-31|five|Rent|about 3|next",
      "2026-03-31||Rent|3|2026"
    )
    val found = read(table, Chosen.copy(inFund = Some("In fund"), year = Some("Year")))
    found.rows.map(_.amount) shouldBe Vector(None, None)
    found.rows.map(_.inFund) shouldBe Vector(Unknown("about 3"), Is(BigDecimal(3)))
    found.rows.map(_.year) shouldBe Vector(Unknown("next"), Is(2026))
    found.notes shouldBe Vector(
      ExpenseNote.NotRead("Sum", Vector(2)),
      ExpenseNote.NotRead("In fund", Vector(2)),
      ExpenseNote.NotRead("Year", Vector(2))
    )
  }

  "A row that adds up those above" should "be a total and no expense" in {
    val found = read(
      tsv(
        "Date|Sum|Line",
        "2026-03-30|10.10|Rent",
        "2026-03-31|20.20|Prizes",
        "|30.30|",
        "2026-04-01|5|Rent",
        "2026-04-02|(1)|Rent",
        "|4|",
        "|34.30|"
      ),
      Signed
    )
    found.rows.map(_.at) shouldBe Vector(2, 3, 5, 6)
    found.totals shouldBe Vector(
      ExpenseTotal(4, Some(BigDecimal("30.30")), Some(2)),
      ExpenseTotal(7, Some(4), Some(5)),
      ExpenseTotal(8, Some(BigDecimal("34.30")), Some(2))
    )
  }

  it should "be known by its word too, in any case" in {
    val words = Vector("Total", "Разом:", "ВСЬОГО за березень", "усього", "Підсумок", "Subtotal")
    words.foreach { word =>
      withClue(word) {
        val found = read(tsv("Date|Sum|Line", "2026-03-31|5|Rent", s"|7|$word"))
        found.rows.map(_.at) shouldBe Vector(2)
        found.totals shouldBe Vector(ExpenseTotal(3, Some(7), None))
      }
    }
    read(tsv("Date|Sum|Line", "2026-03-31|5|Rent", "Разом|5|")).totals shouldBe
      Vector(ExpenseTotal(3, Some(5), Some(2)))
  }

  it should "be an expense with a day, with a line, or with another sum" in {
    val found = read(
      tsv(
        "Date|Sum|Line",
        "2026-03-30|10|Rent",
        "2026-03-31|10|Total design",
        "|20|Rent",
        "|7|",
        "|0|Totality"
      )
    )
    found.rows.map(_.at) shouldBe Vector(2, 3, 4, 5, 6)
    found.totals shouldBe empty
  }

  it should "be known by its sum in the fund's currency, but not by a zero there" in {
    val table = tsv("Date|Sum|Line|In fund", "2026-03-30|10|Rent|", "|50||0", "2026-03-31|8|Rent|2")
    read(table, Chosen.copy(inFund = Some("In fund"))).rows.map(_.at) shouldBe Vector(2, 3, 4)
    val total = tsv("Date|Sum|Line|In fund", "2026-03-30|10|Rent|1", "2026-03-31|8|Rent|2", "|||3")
    read(total, Chosen.copy(inFund = Some("In fund"))).totals shouldBe
      Vector(ExpenseTotal(4, Some(3), Some(2)))
  }

  it should "not be a day that cannot be read" in {
    val found = read(tsv("Date|Sum|Line", "2026-03-30|10|Rent", "31.02.2026|10|"))
    found.rows.map(_.at) shouldBe Vector(2, 3)
  }

  "A row with nothing in the chosen columns" should "be none" in {
    read(tsv("Date|Sum|Line|Payee", "2026-03-31|5|Rent|", "|||ExampleUser", "|||")).rows
      .map(_.at) shouldBe Vector(2)
  }

  "A chosen heading" should "be exact where two columns have it" in {
    val table = tsv("Date|Sum|Sum|Line", "2026-03-31|5|6|Rent")
    headings(table).map(_.name) shouldBe Vector("Date", "Sum (1)", "Sum (2)", "Line")
    read(table, Chosen.copy(amount = "Sum (2)")).rows.map(_.amount) shouldBe sums("6")
    refused(table) shouldBe HeadingTwice("expenses.tsv", "Sum")
    val more = tsv("Date|Sum|Sum|Sum (2)|Line||C", "2026-03-31|5|6|7|Rent|x|y")
    headings(more).map(_.name) shouldBe
      Vector("Date", "Sum (1)", "Sum (3)", "Sum (2)", "Line", "F", "C")
    read(more, Chosen.copy(amount = "Sum (2)")).rows.map(_.amount) shouldBe sums("7")
    headings(tsv("Date|C||Sum", "2026-03-31|5|x|7")).map(_.name) shouldBe
      Vector("Date", "C", "C (2)", "Sum")
  }

  it should "be a problem when it is gone, never another column" in {
    val table = tsv("Date|Amount|Line", "2026-03-31|5|Rent")
    refused(table) shouldBe NoHeading("expenses.tsv", "Sum")
    refused(table).text should (include("expenses.tsv") and include("\"Sum\""))
    refused(table, Chosen.copy(amount = "Amount", fund = Some("Fund"))) shouldBe
      NoHeading("expenses.tsv", "Fund")
  }

  it should "be told as gone by its own name where no word of the table is known" in {
    val table = tsv("Example title", "When|How much|What", "2026-03-31|5|Rent")
    val columns = Chosen.copy(date = "When", amount = "How much", line = Some("Where"))
    refused(table, columns) shouldBe NoHeading("expenses.tsv", "Where")
    read(table, columns.copy(line = Some("What"))).rows shouldBe
      Vector(expense(3, "2026-03-31", "5", "Rent"))
  }

  it should "be a letter where the column has none" in {
    val table = tsv("Date|Sum|||Line", "2026-03-31|5|Example|| Rent ")
    headings(table).map(_.name) shouldBe Vector("Date", "Sum", "C", "Line")
    read(table, Chosen.copy(line = Some("C"))).rows.map(_.written) shouldBe Vector("Example")
  }

  "A table whose headings are not known" should "be offered by letters, without a text of it" in {
    val table = csv(
      "Коли;Скільки;Призначення",
      "31.03.2026;5;Example User, salary, March, main, office",
      "01.04.2026;6;Example User, salary"
    )
    headingsAt(table, None) shouldBe ExpenseHeadings(
      None,
      Some(Separator.Semicolon),
      Vector(
        ExpenseHeading("A", Some(Role.Date), Vector("31.03.2026", "01.04.2026"), Vector.empty),
        ExpenseHeading("B", Some(Role.Amount), Vector("5", "6"), Vector.empty),
        ExpenseHeading("C", None, Vector.empty, Vector.empty)
      ),
      Vector.empty
    )
    val letters = Chosen.copy(date = "A", amount = "B", line = Some("C"))
    refused(table, letters) shouldBe WhichRow("expenses.csv")
    headingsAt(table, Some(HeadRow.At(1))).columns.map(_.name) shouldBe
      Vector("Коли", "Скільки", "Призначення")
    val told = Chosen.copy(
      head = Some(HeadRow.At(1)),
      date = "Коли",
      amount = "Скільки",
      line = Some("Призначення")
    )
    read(table, told).rows.map(_.at) shouldBe Vector(2, 3)
    read(table, told.copy(head = None)).rows.map(_.at) shouldBe Vector(2, 3)
    refused(table, told.copy(head = Some(HeadRow.At(9)))) shouldBe NoRow("expenses.csv", 9)
  }

  it should "not have a row below its data taken for them" in {
    val table =
      tsv("Коли|2026|За що|Кому", "31.03.2026|5|Rent|ExampleUser", "Checked by|ExampleUser")
    headingsAt(table, None).head shouldBe None
    headingsAt(table, None).toString should not include "ExampleUser"
  }

  it should "not have a payment taken for them, whoever says so" in {
    val table =
      tsv("2026-03-30|5|Rent|ExampleUser", "Moved||Post|", "2026-03-31|6|Post|ExampleUser")
    def told(row: Int) = ExpenseTable.headings(table, None, Some(HeadRow.At(row)), None)
    for row <- Vector(1, 3) do told(row) shouldBe Left(PaymentRow("expenses.tsv", row))
    told(2).map(_.columns.head.name) shouldBe Right("Moved")
    PaymentRow("expenses.tsv", 1).text should not include "ExampleUser"
    val columns = Chosen.copy(date = "2026-03-30", amount = "5", line = Some("Rent"))
    refused(table, columns.copy(head = Some(HeadRow.At(1)))) shouldBe PaymentRow("expenses.tsv", 1)
    refused(table, columns) shouldBe WhichRow("expenses.tsv")
  }

  it should "lose no expense where it has none" in {
    val table = tsv("2026-03-30|5|Rent|ExampleUser", "2026-03-31|6|Post|ExampleUser")
    headingsAt(table, None).toString should not include "ExampleUser"
    val columns = Chosen.copy(
      head = Some(HeadRow.Nowhere),
      date = "A",
      amount = "B",
      line = Some("C")
    )
    headingsAt(table, columns.head).columns.map(_.name) shouldBe Vector("A", "B", "C", "D")
    read(table, columns).rows shouldBe
      Vector(expense(1, "2026-03-30", "5", "Rent"), expense(2, "2026-03-31", "6", "Post"))
  }

  "The headings" should "be proposed by their words and values, in two languages" in {
    val english = tsv(
      "Payment date|Payee|Amount|Currency|Amount in fund currency|Fund|Budget line|Budget year",
      "2026-03-31|ExampleUser|5|USD|5|Main grant|1.1|2026"
    )
    headings(english).map(_.proposal) shouldBe Vector(
      Some(Role.Date),
      Some(Role.Payee),
      Some(Role.Amount),
      Some(Role.Currency),
      Some(Role.InFund),
      Some(Role.Fund),
      Some(Role.Line),
      Some(Role.Year)
    )
    val ukrainian = tsv(
      "Дата оплати|Отримувач|Сума|Валюта|Сума у валюті гранту|Фонд|Стаття бюджету|Бюджетний рік",
      "31.03.2026|ExampleUser|5|UAH|5|Main grant|1.1|2026"
    )
    headings(ukrainian).map(_.proposal) shouldBe headings(english).map(_.proposal)
  }

  it should "tell the line of a grant before a kind of cost, wherever it stands" in {
    def line(heading: String): Vector[String] =
      headings(tsv(s"Date|Category|$heading|Sum", "2026-03-31|Post|Rent|5"))
        .filter(_.proposal.contains(Role.Line))
        .map(_.name)
    for heading <- Vector(
        "GrantItem",
        "Grant item",
        "Grant line",
        "Стаття гранту",
        "Рядок гранту",
        "Budget line"
      )
    do line(heading) shouldBe Vector(heading)
    line("Payee") shouldBe Vector("Category")
    headings(tsv("Дата|Стаття витрат|Стаття бюджету", "31.03.2026|Post|Rent")).map(
      _.proposal
    ) shouldBe
      Vector(Some(Role.Date), None, Some(Role.Line))
  }

  it should "tell what was paid and received by the words of a bank" in {
    for (paid, received) <- Vector(
        "Дебет" -> "Кредит",
        "Сума дебету" -> "Сума кредиту",
        "Сума за дебетом" -> "Сума за кредитом",
        "Витрати" -> "Надходження"
      )
    do
      headings(tsv(s"Дата|$received|$paid", "31.03.2026||5,50", "31.03.2026|6,50|"))
        .map(_.proposal) shouldBe Vector(Some(Role.Date), Some(Role.Received), Some(Role.Amount))
  }

  it should "show nothing of an account, a project or a description, whatever stands there" in {
    val found = headings(
      tsv(
        "Date|Project|Account|Description|Рахунок|Призначення платежу|Sum",
        "2026-03-31|2026|1234567|2026-03-31|1.234|5|7",
        "2026-03-31|2026|1234567|2026-03-31|1.234|5|7"
      )
    )
    found.map(_.examples.size) shouldBe Vector(1, 0, 0, 0, 0, 0, 1)
    found.flatMap(_.asked) shouldBe empty
    found.map(_.proposal) shouldBe
      Vector(
        Some(Role.Date),
        None,
        Some(Role.OwnAccount),
        None,
        None,
        Some(Role.Purpose),
        Some(Role.Amount)
      )
  }

  it should "show nothing of an account wherever the word stands, and propose the sum beside it" in {
    for (paid, received, sum) <- Vector(
        ("Дебет рахунок", "Кредит рахунок", "Сума"),
        ("Дебет рах.", "Кредит рах.", "Сума"),
        ("Дебетовий рахунок", "Кредит (кор. рахунок)", "Сума"),
        ("Дебет_рахунку", "PAXУHOK кредиту", "Сума"),
        ("Debit account", "Credit account", "Amount"),
        ("DebitAccount", "Credit acct.", "Amount"),
        ("Credit card", "Received by payee", "Amount")
      )
    do
      val found = headings(tsv(s"$paid|$received|$sum", "1234567|7654321|5", "1234567|7654321|-6"))
      withClue(paid) {
        found.map(of => (of.proposal, of.examples, of.asked.size)) shouldBe Vector(
          (None, Vector.empty, 0),
          (None, Vector.empty, 0),
          (Some(Role.Amount), Vector("5", "-6"), 1)
        )
      }
  }

  it should "take the currency of a card for that of its sums, not for a card" in {
    val found = headings(
      tsv(
        "Дата|Сума в валюті картки (UAH)|Сума в валюті операції|Валюта картки|Номер картки",
        "31.03.2026|5,50|6,50|UAH|1234567"
      )
    )
    found.map(of => (of.proposal, of.examples.size)) shouldBe Vector(
      (Some(Role.Date), 1),
      (None, 1),
      (None, 1),
      (Some(Role.Currency), 1),
      (None, 0)
    )
    for heading <- Vector("Card currency amount", "Amount in the currency of the card") do
      headings(tsv(s"Date|$heading", "2026-03-31|5")).map(_.proposal) shouldBe
        Vector(Some(Role.Date), Some(Role.Amount))
  }

  it should "not propose an account's code as money received beside a sum" in {
    def proposed(heading: String, rows: String*): Vector[Option[ExpenseColumn]] =
      headings(tsv(heading +: rows*)).map(_.proposal)
    val day = Some(Role.Date)
    proposed("Дата|Дебет|Кредит|Сума", "31.03.2026|3711|311|5,50", "31.03.2026|92|311|6") shouldBe
      Vector(day, None, None, None)
    proposed(
      "Дата|Дебет|Кредит|Сума",
      "31.03.2026|371/1|311|5,50",
      "31.03.2026|92/1|311|6"
    ) shouldBe
      Vector(day, None, None, Some(Role.Amount))
    proposed("Date|Credit|How much", "2026-03-31|311|5,50", "2026-03-31|311|6") shouldBe
      Vector(day, None, Some(Role.Amount))
    // A statement whose sums stand in one of two columns, once more in a third, or added up.
    proposed(
      "Дата|Сума|Дебет|Кредит",
      "31.03.2026|5|5|0,00",
      "31.03.2026|6||6",
      "31.03.2026|7||7"
    ) shouldBe Vector(day, None, None, Some(Role.Received))
    proposed("Дата|Дебет|Кредит", "31.03.2026|5|0,00", "31.03.2026||6", "Разом|5|6") shouldBe
      Vector(day, Some(Role.Amount), Some(Role.Received))
  }

  it should "take no day or year of birth for one of a payment, however it is written" in {
    for heading <- Vector(
        "Дата народж.",
        "Народився",
        "Народилася",
        "Рік нар.",
        "Дата (р. н.)",
        "НАPOДЖЕHHЯ ДАТА",
        "Рік HAP.",
        "Дата  HAPOДЖ.",
        "ДАTА HАРОДЖЕННЯ",
        "Payee's date of birth",
        "Birthday",
        "Year born",
        "DOB"
      )
    do
      for value <- Vector("01.02.1980", "03/04/1980", "1980", "2001") do
        val found = headings(tsv(s"$heading|Сума|Стаття", s"$value|5|Rent"))
        // What is asked of one that a person would choose all the same has no value of it.
        val asked =
          Vector(ExpenseQuestion.DayOrMonth(found.head.name, "")).filter(_ => value.contains('/'))
        withClue(s"$heading, $value") {
          found.map(of => (of.proposal, of.examples, of.asked)) shouldBe Vector(
            (None, Vector.empty, asked),
            (Some(Role.Amount), Vector("5"), Vector.empty),
            (Some(Role.Line), Vector("Rent"), Vector.empty)
          )
        }
    headings(tsv("Дата народж.|Дата|Сума", "01.02.1980|31.03.2026|5")).map(_.proposal) shouldBe
      Vector(None, Some(Role.Date), Some(Role.Amount))
  }

  it should "take no other word for one of an account or a birth" in {
    val found = headings(
      tsv(
        "Accounting date|Сума розрахунку|Стаття|Міжнародний фонд|Фонд|Валюта рахунку",
        "2026-03-31|5|Rent|x|Main|UAH"
      )
    )
    found.map(_.proposal) shouldBe Vector(
      Some(Role.Date),
      Some(Role.Amount),
      Some(Role.Line),
      None,
      Some(Role.Fund),
      Some(Role.Currency)
    )
    headings(tsv("Date|Sum|Amount in account currency", "2026-03-31|5|6")).map(
      _.examples.size
    ) shouldBe Vector(1, 1, 1)
    headings(tsv("Date|Валюта рахунку кореспондента", "2026-03-31|UAH")).map(
      _.examples.size
    ) shouldBe Vector(1, 0)
  }

  it should "propose no empty column where another with the word has values, read or not" in {
    headings(tsv("Дата|Дата валютування|Стаття", "скоро||Rent")).map(_.proposal) shouldBe
      Vector(None, None, Some(Role.Line))
    headings(tsv("Дата|Сума|Сума платежу|Стаття", "31.03.2026|5 грн прибл||Rent"))
      .map(_.proposal) shouldBe Vector(Some(Role.Date), None, None, Some(Role.Line))
    headings(tsv("Date|Fund|Grant|Budget line|Grant item", "2026-03-31||Main||Rent"))
      .map(_.proposal) shouldBe
      Vector(Some(Role.Date), None, Some(Role.Fund), None, Some(Role.Line))
    // Of no expense yet; a kind of cost is another word than the line, which a person has to fill.
    headings(tsv("Date|Sum|Category|Budget line", "2026-03-31||Post|")).map(_.proposal) shouldBe
      Vector(Some(Role.Date), Some(Role.Amount), None, Some(Role.Line))
  }

  it should "be proposed by the values alone where no word is known, and by no word alone" in {
    headingsAt(tsv("When|How much|What", "2026-03-31|5,50|Rent"), Some(HeadRow.At(1))).columns
      .map(_.proposal) shouldBe Vector(Some(Role.Date), Some(Role.Amount), None)
    headingsAt(tsv("When|Net|Gross", "2026-03-31|5,50|6,50"), Some(HeadRow.At(1))).columns
      .map(_.proposal) shouldBe Vector(Some(Role.Date), None, None)
    headings(tsv("Date|Debit|Credit", "2026-03-31|5,50|", "2026-03-31||6,50")).map(
      _.proposal
    ) shouldBe
      Vector(Some(Role.Date), Some(Role.Amount), Some(Role.Received))
    headings(tsv("Date|Sum|Line", "tomorrow|some|Rent")).map(_.proposal) shouldBe
      Vector(None, None, Some(Role.Line))
  }

  it should "have three examples at most, and none of a column that may name people" in {
    val table = tsv(
      "Date|Payee|Tax number|Line manager|Sum|Line",
      "2026-03-28|ExampleUser|1234567890|ExampleUser|5|Rent",
      "2026-03-28|ExampleUser|1234567891|ExampleUser|6|Prizes",
      "2026-03-29|ExampleUser|1234567892|ExampleUser|7|Prizes",
      "2026-03-30|ExampleUser|1234567893|ExampleUser|8|Travel",
      "2026-03-31|ExampleUser|1234567894|ExampleUser|9|Post",
      "ExampleUser|||||"
    )
    val found = headings(table)
    found.map(_.examples) shouldBe Vector(
      Vector("2026-03-28", "2026-03-29", "2026-03-30"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector("5", "6", "7"),
      Vector("Rent", "Prizes", "Travel")
    )
  }

  it should "take no number of a person for an amount, nor show an empty example" in {
    val phones = tsv(
      "Date|Sum|Phone|Line",
      "2026-03-31|5|380 501 234 567|Rent",
      "2026-03-31|5|044 123 456|Rent"
    )
    headings(phones).map(_.examples) shouldBe
      Vector(Vector("2026-03-31"), Vector("5"), Vector.empty, Vector("Rent"))
    val table = xlsx(
      row(text("Date"), text("Line")),
      row(dated("46112"), text("Rent")),
      row(dated("46112"), "<c><f>B1</f></c>")
    )
    headings(table).map(_.examples) shouldBe Vector(Vector("2026-03-31"), Vector("Rent"))
  }

  it should "have examples under a heading that is not known where all are short plain numbers" in {
    def examplesOf(values: String*): Vector[String] =
      headings(tsv("Date|Sum|Дт" +: values.map(of => s"2026-03-31|5|$of")*)).last.examples
    // The code of an account, which nobody should take for a sum.
    examplesOf("311", "", "631", "-") shouldBe Vector("311", "631")
    examplesOf("1500.00", "-20,5", "1 234 567,89") shouldBe
      Vector("1500.00", "-20,5", "1 234 567,89")
    examplesOf("1234567") shouldBe Vector("1234567")
  }

  it should "show nothing under such a heading where anything else stands there" in {
    def examplesOf(values: String*): Vector[String] =
      headings(tsv("Date|Sum|Дт" +: values.map(of => s"2026-03-31|5|$of")*)).last.examples
    for value <- Vector(
        "12345678",
        "1234567890",
        "0441234",
        "044 123 456",
        "12 34 56 7",
        "12 345 678",
        "UA12",
        "ExampleUser",
        "2026-03-31",
        "1.2.3",
        "12,3456789"
      )
    do
      withClue(value) {
        examplesOf(value) shouldBe Vector.empty
        examplesOf("311", value, "631") shouldBe Vector.empty
      }
  }

  it should "show no short number under a heading that may name people" in {
    for heading <- Vector(
        "Tax number",
        "Payee",
        "Phone",
        "Mobile (2)",
        "Рахунок",
        "Телефон",
        "Податковий номер",
        "Табельний номер",
        "Код співробітника",
        "Staff",
        "Person",
        "Member no",
        "Users",
        "Volunteer",
        "Волонтер",
        "Учасник"
      )
    do
      withClue(heading) {
        headings(tsv(s"Date|Sum|$heading", "2026-03-31|5|123")).map(_.examples) shouldBe
          Vector(Vector("2026-03-31"), Vector("5"), Vector.empty)
      }
  }

  it should "be asked about under a heading that is not known, with its numbers where shown" in {
    headings(tsv("Date|Sum|Дт", "2026-03-31||1.234", "2026-03-31||x")).last.asked shouldBe
      Vector(ExpenseQuestion.Thousands("Дт", ""))
    headingsAt(tsv("When|Net|Gross", "2026-03-31|1.234|6,50"), Some(HeadRow.At(1))).columns
      .map(_.asked.size) shouldBe
      Vector(0, 1, 0)
  }

  it should "show a workbook's date as a day" in {
    val table = xlsx(row(text("Date"), text("Sum")), row(dated("46112"), number("5")))
    headings(table).flatMap(_.examples) shouldBe Vector("2026-03-31", "5")
  }

  it should "be known with Latin letters among the Cyrillic that look the same" in {
    headings(tsv("Датa|Валютa|Cумa|Джерело фiнансування", "31.03.2026|UAH|5|Main")).map(
      _.proposal
    ) shouldBe
      Vector(Some(Role.Date), Some(Role.Currency), Some(Role.Amount), Some(Role.Fund))
  }

  it should "say what will be asked" in {
    headings(tsv("Date|Sum|Line", "03/04/2026|-1.234|Rent")).flatMap(_.asked) shouldBe Vector(
      ExpenseQuestion.DayOrMonth("Date", "03/04/2026"),
      ExpenseQuestion.Thousands("Sum", "-1.234"),
      ExpenseQuestion.Negative("Sum", "-1.234")
    )
  }

  "Several funds" should "be told of a column that is not chosen, by their number" in {
    def table(funds: String*): Path = tsv(
      "Date|Sum|Line|Grant" +: funds.map(fund => s"2026-03-31|5|Rent|$fund")*
    )
    def of(funds: Int) = Vector(ExpenseNote.SeveralFunds("Grant", funds))
    val several = table("Example_2025", "Example_2026", "", "example_2026", "-")
    headingsAt(several, None).notes shouldBe of(3)
    read(several).notes shouldBe of(3)
    read(several, Chosen.copy(fund = Some("Grant"))).notes shouldBe empty
    val besideNone = table("Example_2026", "", " example_2026")
    headingsAt(besideNone, None).notes shouldBe of(2)
    read(besideNone).notes shouldBe of(2)
    for same <- Vector(table("Example_2026", " example_2026"), table("", "-")) do
      headingsAt(same, None).notes shouldBe empty
      read(same).notes shouldBe empty
  }

  it should "not be told of a table once read where another column is chosen as the fund" in {
    val table = tsv(
      "Date|Sum|Line|Fund|Grant",
      "2026-03-31|5|Rent|Main|Example_2025",
      "2026-03-31|6|Rent|Main|Example_2026"
    )
    read(table, Chosen.copy(fund = Some("Fund"))).notes shouldBe empty
    read(table).notes shouldBe Vector(ExpenseNote.SeveralFunds("Grant", 2))
  }

  it should "not be more for a row that adds up others, by a word or by its sum alone" in {
    val table = tsv(
      "Date|Sum|Line|Grant",
      "2026-03-31|5|Rent|Example_2026",
      "2026-03-31|6|Rent|Example_2026",
      "Total|11||",
      "|11||"
    )
    headingsAt(table, None).notes shouldBe empty
    read(table).notes shouldBe empty
  }

  it should "be those of the rows with money alone" in {
    val table = tsv(
      "Date|Sum|Line|Grant",
      "2026-03-31|5|Rent|Example_2026",
      "2026-03-31||Rent|Example_2025",
      "2026-03-31|0,00|Rent|Example_2024",
      "|5||Total"
    )
    headingsAt(table, None).notes shouldBe empty
    read(table).notes shouldBe empty
  }

  "What stands in the other columns" should "be in no result and no message" in {
    val secret = "ExampleSecret"
    val rows = Vector(
      "Date|Payee|Sum|Line",
      s"2026-03-31|$secret|5|Rent",
      s"x|$secret|1.234|",
      s"|$secret|5|"
    )
    val good = tsv(rows*)
    val results = Vector(
      ExpenseTable.source(good, None, Chosen).read().toString,
      ExpenseTable.source(good, None, Chosen.copy(decimal = Some('.'))).read().toString,
      ExpenseTable.source(good, None, Chosen).toString,
      ExpenseTable.headings(good, None, None, None).toString,
      ExpenseTable
        .source(csv("Date;Sum;Line;Payee", s"2026-03-31;5;Rent;\"$secret"), None, Chosen)
        .read()
        .fold(why => why.toString + why.text, _.toString),
      ExpenseTable
        .source(good, None, Chosen.copy(line = Some("Gone")))
        .read()
        .fold(_.text, _.toString)
    )
    results.foreach(_ should not include secret)
    results.lift(1).getOrElse("") should (include("ExpenseRow") and not include "1.234")
    read(good, Chosen.copy(decimal = Some('.'))).rows.flatMap(_.amount) should
      contain(BigDecimal("1.234"))
  }

  "Accounts" should "be proposed by their headings alone, and told apart" in {
    val file = csv(
      "Дата;Номер документа;Рахунок;Рахунок кореспондента;Сума",
      "31.03.2026;17;XX00EXAMPLE1;XX00EXAMPLE2;5"
    )
    headings(file).map(_.proposal) shouldBe Vector(
      Some(Role.Date),
      Some(Role.Document),
      Some(Role.OwnAccount),
      Some(Role.OtherAccount),
      Some(Role.Amount)
    )
    headings(file).flatMap(_.examples).mkString should not include "EXAMPLE"
    for (heading, role) <- Vector(
        "Account" -> Role.OwnAccount,
        "Own account" -> Role.OwnAccount,
        "Payer's account" -> Role.OwnAccount,
        "Рахунок платника" -> Role.OwnAccount,
        "Beneficiary account" -> Role.OtherAccount,
        "Payee's IBAN" -> Role.OtherAccount,
        "Рахунок отримувача" -> Role.OtherAccount,
        "№ рахунку контрагента" -> Role.OtherAccount
      )
    do withClue(heading)(ExpenseWords.describing(heading) shouldBe Some(role))
    for heading <- Vector("Account manager", "Дебет рахунок", "Валюта рахунку", "Account name") do
      withClue(heading)(ExpenseWords.describing(heading) shouldBe None)
  }

  it should "be read as they are compared, and none that is not certain" in {
    val columns = Chosen.copy(described =
      PaymentColumns.Nothing.copy(ownAccount = Some("Own"), otherAccount = Some("Other"))
    )
    def of(own: String, other: String) =
      read(tsv("Date|Sum|Line|Own|Other", s"2026-03-31|5|1.1|$own|$other"), columns).rows
        .map(_.accounts)
    of("xx00 exam-ple1", "XX00EXAMPLE2") shouldBe
      Vector(PaymentAccounts("XX00EXAMPLE1", "XX00EXAMPLE2"))
    for text <- Vector("", "-", "none", "0000000", "2.6E+13", "17", "Example Shop 12, room 3") do
      withClue(text)(of(text, text) shouldBe Vector(PaymentAccounts.Nothing))
    of("XX00EXAMPLE1", "XX00EXAMPLE2").toString should not include "EXAMPLE"
    // A workbook's number of so many digits has lost its last ones.
    val book = xlsx(
      row(text("Date"), text("Sum"), text("Line"), text("Own"), text("Other")),
      row(
        text("2026-03-31"),
        number("5"),
        text("1"),
        number("26001234567890123"),
        number("26001234")
      )
    )
    read(book, columns).rows.map(_.accounts) shouldBe Vector(PaymentAccounts("", "26001234"))
  }

  it should "be in a column that is no other, by the choice or by its heading" in {
    val own = Some("Own")
    val fit = Chosen.copy(described =
      PaymentColumns.Nothing.copy(ownAccount = own, otherAccount = Some("Other"))
    )
    fit.showsPeople shouldBe false
    fit.withoutPeople shouldBe fit
    for columns <- Vector(
        fit.copy(line = own),
        fit.copy(fund = own),
        fit.copy(described = fit.described.copy(payee = own)),
        fit.copy(described = fit.described.copy(purpose = own)),
        fit.copy(described = fit.described.copy(taxNumber = own)),
        fit.copy(described = fit.described.copy(document = own)),
        fit.copy(described = fit.described.copy(otherAccount = own)),
        Chosen.copy(described = PaymentColumns.Nothing.copy(payee = Some("Рахунок"))),
        Chosen.copy(described = PaymentColumns.Nothing.copy(document = Some("Рахунок")))
      )
    do withClue(columns)(columns.showsPeople shouldBe true)
  }

  "A file" should "be read again when it is asked again" in {
    val table = tsv("Date|Sum|Line", "2026-03-31|5|Rent")
    val source = ExpenseTable.source(table, None, Chosen)
    source.rows().map(_.size) shouldBe Right(1)
    write(table, Vector("Date\tSum\tLine", "2026-03-31\t5\tRent", "2026-03-31\t6\tRent"))
    source.rows().map(_.size) shouldBe Right(2)
  }

  it should "be told as changing when it does so while it is read" in {
    val table = tsv("Date|Sum|Line", "2026-03-31|5|Rent")
    def whileRead(change: Path => Unit): Either[ExpenseProblem, Vector[ExpenseRow]] =
      ExpenseTable
        .source(
          table,
          None,
          Chosen,
          file =>
            val bytes = Files.readAllBytes(file)
            change(file)
            bytes
        )
        .rows()
    whileRead(file => Files.writeString(file, "more"): Unit) shouldBe Left(Changing("expenses.tsv"))
    whileRead(file =>
      Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2026-01-01T00:00:00Z"))): Unit
    ) shouldBe Left(Changing("expenses.tsv"))
    whileRead(Files.delete) shouldBe Left(Changing("expenses.tsv"))
  }

  it should "be refused with the way out where a workbook holds too much" in {
    val cells = "<c><v>1</v></c>" * 1000
    val table = file("big.xlsx", workbook(s"<row>$cells</row>" * 501).bytes)
    refused(table) shouldBe BigWorkbook("big.xlsx")
    BigWorkbook("big.xlsx").text shouldBe
      "big.xlsx: the workbook is too big: at most 500000 cells and texts of all its sheets are " +
      "read: save the sheet with the table as .csv"
  }

  it should "be told as changing when a workbook that was just written does not open" in {
    val half = workbook(row(text("Date"))).bytes
    val table = file("half.xlsx", half.take(half.length / 2))
    refused(table) shouldBe Changing("half.xlsx")
    Files.setLastModifiedTime(table, FileTime.from(Instant.parse("2026-01-01T00:00:00Z")))
    refused(table) should matchPattern { case NotOpened("half.xlsx", _: WorkbookError) => }
  }

  it should "be refused when it is no table" in {
    refused(folder().resolve("gone.tsv")) shouldBe NoFile("gone.tsv")
    refused(folder()) shouldBe a[NotTable]
    refused(Files.createDirectory(folder().resolve("a.tsv"))) shouldBe NoFile("a.tsv")
    refused(file("a.xls", Array[Byte](1, 2))) shouldBe NotTable("a.xls")
    refused(tsv()) shouldBe NoTable("expenses.tsv")
    refused(file("a.csv", "Date;Sum;Line".getBytes(UTF_16LE))) shouldBe NotText("a.csv")
    refused(csv("Date;Sum;Line", "", "2026-03-31;5;\"Rent", "2026-03-31;6;a")) shouldBe
      Quotes("expenses.csv", 3)
  }

  it should "keep every row of a .tsv file whose quotation marks do not match" in {
    val table =
      tsv("Date|Sum|Line", "2026-03-30|5|\"Rent", "2026-03-31|6|\"Prizes\"", "2026-04-01|7|a")
    read(table).rows.map(_.written) shouldBe Vector("\"Rent", "Prizes", "a")
    read(tsv("Date|Sum|Line", "2026-03-30|5|\"Rent\nand post\"", "2026-03-31|6|a")).rows
      .map(_.written) shouldBe Vector("Rent and post", "a")
  }

  it should "lose no row of a .tsv file to marks that go together by chance" in {
    val lines = Vector(
      "Date|Sum|Line|Payee",
      "2026-03-30|5|\"Rent|ExampleUser",
      "2026-03-31|6|Prizes|ExampleUser",
      "2026-04-01|7|Post|ExampleUser",
      "2026-04-02|8|x\"|ExampleUser",
      "2026-04-03|9|y|ExampleUser"
    )
    val found = read(tsv(lines*))
    found.rows.map(_.amount) shouldBe sums("5", "6", "7", "8", "9")
    found.rows.map(_.written) shouldBe Vector("\"Rent", "Prizes", "Post", "x\"", "y")
    found.notes shouldBe Vector(ExpenseNote.MarksAsWritten)
    headings(tsv(lines*)).toString should not include "ExampleUser"
    refused(csv(lines.map(_.replace("|", ";"))*)) shouldBe Quotes("expenses.csv", 2)
    read(csv("Date;Sum;Line", "2026-03-31;5;\"Rent; hall\nand post\"")).rows.map(_.written) shouldBe
      Vector("Rent; hall and post")
  }

  it should "be within bounds" in {
    val big = folder().resolve("big.csv")
    Files.write(big, new Array[Byte](20 * 1024 * 1024 + 1))
    refused(big) shouldBe TooBig("big.csv")
    val most = Vector.fill(200_000)("2026-03-31|5|Rent")
    read(tsv("Date|Sum|Line" +: most*)).rows should have size 200_000
    refused(tsv("Date|Sum|Line" +: most :+ "2026-03-31|5|Rent"*)) shouldBe
      TooManyRows("expenses.tsv")
  }

  it should "not be offered when an office program keeps it beside an open one" in {
    def offered(name: String) = ExpenseTable.isOffered(Path.of("expenses", name))
    Vector("a.tsv", "a.csv", "A.XLSX").filterNot(offered) shouldBe empty
    Vector("~$a.xlsx", ".~lock.a.csv#", ".~lock.a.csv", "a.xls", "a.txt").filter(offered) shouldBe
      empty
    def again(name: String) = ExpenseTable.isToSaveAgain(Path.of("expenses", name))
    Vector("a.xls", "A.DBF").filterNot(again) shouldBe empty
    Vector("a.xlsx", "a.csv", "~$a.xls", "xls", "a.txt").filter(again) shouldBe empty
    refused(file("~$a.xlsx", Array[Byte](1))) shouldBe NotTable("~$a.xlsx")
  }
