package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets.{UTF_16LE, UTF_8}
import java.nio.file.{Files, Path}
import java.nio.file.attribute.FileTime
import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{TestWorkbook, WorkbookError}

/** Made-up tables of expenses, as accounting programs may save them. */
class ExpenseTableSpec extends AnyFlatSpec with Matchers with InputFiles:

  import ExpenseColumn as Role
  import ExpenseProblem.*

  private val Cyrillic = Charset.forName("windows-1251")

  private val Chosen =
    Columns("Date", "Sum", "Line", None, None, None, None, None, None)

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

  private def headings(file: Path): Vector[ExpenseHeading] =
    ExpenseTable.headings(file, None).fold(why => fail(why.text), identity)

  private def day(text: String): Option[LocalDate] = Some(LocalDate.parse(text))

  private def expense(at: Int, date: String, amount: String, line: String): ExpenseRow =
    ExpenseRow(at, day(date), Some(BigDecimal(amount)), None, None, None, line, None)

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
      "2026-03-31|ExampleUser|1250|1.1 Rent|xyz|100|Main grant|2025",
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
          Some("xyz"),
          Some(100),
          Some("Main grant"),
          "1.1 Rent",
          Some(2025)
        ),
        ExpenseRow(3, day("2026-04-01"), Some(40), Some("EUR"), None, None, "2 Prizes", None)
      ),
      Vector.empty,
      Vector.empty,
      Vector.empty
    )
  }

  it should "be read from a .csv file with any separator and from Windows-1251, which is told" in {
    val lines = "Дата;Сума;Стаття\r\n31.03.2026;\"1 234,56\";\"Оренда; зал\"\r\n"
    val columns = Chosen.copy(date = "Дата", amount = "Сума", line = "Стаття")
    val rows = Vector(expense(2, "2026-03-31", "1234.56", "Оренда; зал"))
    read(file("a.csv", lines.getBytes(Cyrillic)), columns) shouldBe
      ExpensesRead(rows, Vector.empty, Vector.empty, Vector(ExpenseNote.Windows1251))
    read(file("a.CSV", ("\uFEFF" + lines).getBytes(UTF_8)), columns) shouldBe
      ExpensesRead(rows, Vector.empty, Vector.empty, Vector.empty)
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

  it should "be read from a workbook with its dates and numbers" in {
    val table = xlsx(
      row(text("Example expenses")),
      row(text("Date"), text("Sum"), text("Line")),
      row(dated("46112"), number("1.234"), text("Rent")),
      row(dated("46113.5"), number("-1234.5"), text("Rent"))
    )
    read(table) shouldBe ExpensesRead(
      Vector(
        expense(3, "2026-03-31", "1.234", "Rent"),
        expense(4, "2026-04-01", "-1234.5", "Rent")
      ),
      Vector.empty,
      Vector.empty,
      Vector.empty
    )
  }

  it should "leave out what a workbook hides under merged cells, and not guess" in {
    val table = workbook(
      row(text("Date"), text("Sum"), text("Line")),
      row(dated("46112"), number("10"), text("Rent")),
      row(dated("46112"), number("10"), text("Prizes")),
      row(dated("46112"), "<c><f>A1*2</f></c>", text("Travel"))
    )
    val merged = table.having(
      TestWorkbook.SheetPart,
      table.parts
        .collectFirst { case (TestWorkbook.SheetPart, xml) => xml }
        .getOrElse(fail("no sheet"))
        .replace(
          "</sheetData>",
          """</sheetData><mergeCells><mergeCell ref="B2:B3"/></mergeCells>"""
        )
    )
    val found = read(file("merged.xlsx", merged.bytes))
    found.rows.map(_.amount) shouldBe Vector(None, None, None)
    found.notes shouldBe Vector(ExpenseNote.NotRead("Sum", Vector(2, 4)))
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
    ExpenseTable.headings(table, Some("Gone")) shouldBe Left(NoSheet("two.xlsx", "Gone"))
    ExpenseTable.headings(table, Some("Expenses")).map(_.map(_.name)) shouldBe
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
    headings(table).map(_.name) shouldBe Vector("No", "Date", "Sum", "Line")
    read(table).rows shouldBe Vector(expense(5, "2026-03-31", "5", "Rent"))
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

  it should "be none where there is no such day, which is told" in {
    val found = read(tsv("Date|Sum|Line", "31.02.2026|5|Rent", "|6|Rent", "soon|7|Rent"))
    found.rows.map(_.date) shouldBe Vector(None, None, None)
    found.rows.map(_.at) shouldBe Vector(2, 3, 4)
    found.notes shouldBe Vector(ExpenseNote.NotRead("Date", Vector(2, 4)))
  }

  "Amounts" should "be read as people write them" in {
    amounts(Chosen, "1 234,56", "1\u00a0234,56", "0,5", "12", "7,00 €") shouldBe
      sums("1234.56", "1234.56", "0.5", "12", "7")
    amounts(Chosen, "1,234.56", "1234.5", "$12.00") shouldBe sums("1234.56", "1234.5", "12")
  }

  it should "be refunds with a minus or in brackets" in {
    amounts(Chosen, "5", "(12.00)", "-12", "−1 234,56") shouldBe sums("5", "-12", "-12", "-1234.56")
  }

  it should "be asked about where a point may stand for thousands" in {
    Vector("1.234", "1,234", "(1.234)").foreach { text =>
      refused(tsv("Date|Sum|Line", s"2026-03-31|$text|Rent")) shouldBe
        Unanswered("expenses.tsv", Vector(ExpenseQuestion.Thousands("Sum", text)))
    }
    amounts(Chosen.copy(decimal = Some(',')), "1.234", "1,234", "(1.234)") shouldBe
      sums("1234", "1.234", "-1234")
    amounts(Chosen.copy(decimal = Some('.')), "1.234", "1,234") shouldBe sums("1.234", "1234")
  }

  it should "be read by the other amounts of the column" in {
    amounts(Chosen, "1.234", "12,50") shouldBe sums("1234", "12.5")
    amounts(Chosen, "1,234", "12.50") shouldBe sums("1234", "12.5")
    amounts(Chosen, "1.234", "1.234.567") shouldBe sums("1234", "1234567")
  }

  it should "be read beside the currency of their row" in {
    val table = tsv("Date|Sum|Line|Currency", "2026-03-31|12.50 USD|Rent|usd")
    val found = read(table, Chosen.copy(currency = Some("Currency"))).rows
    found.map(_.amount) shouldBe sums("12.5")
    found.map(_.currency) shouldBe Vector(Some("USD"))
  }

  it should "not be turned where all are negative, which is asked" in {
    val found = read(tsv("Date|Sum|Line", "2026-03-31|-5|Rent", "2026-03-31|-6.50|Rent"))
    found.rows.map(_.amount) shouldBe sums("-5", "-6.5")
    found.asked shouldBe Vector(ExpenseQuestion.AllNegative("Sum", "-5"))
    read(tsv("Date|Sum|Line", "2026-03-31|-5|Rent", "2026-03-31|6|Rent")).asked shouldBe empty
  }

  "What cannot be read" should "leave its row and be told" in {
    val table = tsv(
      "Date|Sum|Line|In fund|Year",
      "2026-03-31|five|Rent|about 3|next",
      "2026-03-31||Rent|3|2026"
    )
    val found = read(table, Chosen.copy(inFund = Some("In fund"), year = Some("Year")))
    found.rows.map(_.amount) shouldBe Vector(None, None)
    found.rows.map(_.inFund) shouldBe Vector(None, Some(BigDecimal(3)))
    found.rows.map(_.year) shouldBe Vector(None, Some(2026))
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
      )
    )
    found.rows.map(_.at) shouldBe Vector(2, 3, 5, 6)
    found.totals shouldBe Vector(
      ExpenseTotal(4, Some(BigDecimal("30.30")), isSumOfAbove = true),
      ExpenseTotal(7, Some(4), isSumOfAbove = true),
      ExpenseTotal(8, Some(BigDecimal("34.30")), isSumOfAbove = true)
    )
  }

  it should "be known by its word too, in any case" in {
    val words = Vector("Total", "Разом:", "ВСЬОГО за березень", "усього", "Підсумок", "Subtotal")
    words.foreach { word =>
      withClue(word) {
        val found = read(tsv("Date|Sum|Line", "2026-03-31|5|Rent", s"|7|$word"))
        found.rows.map(_.at) shouldBe Vector(2)
        found.totals shouldBe Vector(ExpenseTotal(3, Some(7), isSumOfAbove = false))
      }
    }
    read(tsv("Date|Sum|Line", "2026-03-31|5|Rent", "Разом|5|")).totals shouldBe
      Vector(ExpenseTotal(3, Some(5), isSumOfAbove = true))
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
      Vector(ExpenseTotal(4, Some(3), isSumOfAbove = true))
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
    val columns = Chosen.copy(date = "When", amount = "How much", line = "Where")
    refused(table, columns) shouldBe NoHeading("expenses.tsv", "Where")
    read(table, columns.copy(line = "What")).rows shouldBe
      Vector(expense(3, "2026-03-31", "5", "Rent"))
  }

  it should "be a letter where the column has none" in {
    val table = tsv("Date|Sum|||Line", "2026-03-31|5|Example|| Rent ")
    headings(table).map(_.name) shouldBe Vector("Date", "Sum", "C", "Line")
    read(table, Chosen.copy(line = "C")).rows.map(_.written) shouldBe Vector("Example")
  }

  "The headings" should "be proposed by their words and values, in two languages" in {
    val english = tsv(
      "Payment date|Payee|Amount|Currency|Amount in fund currency|Fund|Budget line|Budget year",
      "2026-03-31|ExampleUser|5|USD|5|Main grant|1.1|2026"
    )
    headings(english).map(_.proposal) shouldBe Vector(
      Some(Role.Date),
      None,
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

  it should "be proposed by the values alone where no word is known, and by no word alone" in {
    headings(tsv("When|How much|What", "2026-03-31|5,50|Rent")).map(_.proposal) shouldBe
      Vector(Some(Role.Date), Some(Role.Amount), None)
    headings(tsv("When|Net|Gross", "2026-03-31|5,50|6,50")).map(_.proposal) shouldBe
      Vector(Some(Role.Date), None, None)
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

  it should "show a workbook's date as a day" in {
    val table = xlsx(row(text("Date"), text("Sum")), row(dated("46112"), number("5")))
    headings(table).flatMap(_.examples) shouldBe Vector("2026-03-31", "5")
  }

  it should "say what will be asked" in {
    headings(tsv("Date|Sum|Line", "03/04/2026|-1.234|Rent")).flatMap(_.asked) shouldBe Vector(
      ExpenseQuestion.DayOrMonth("Date", "03/04/2026"),
      ExpenseQuestion.Thousands("Sum", "-1.234"),
      ExpenseQuestion.AllNegative("Sum", "-1.234")
    )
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
      ExpenseTable.headings(good, None).toString,
      ExpenseTable
        .source(csv("Date;Sum;Line;Payee", s"2026-03-31;5;Rent;\"$secret"), None, Chosen)
        .read()
        .fold(why => why.toString + why.text, _.toString),
      ExpenseTable.source(good, None, Chosen.copy(line = "Gone")).read().fold(_.text, _.toString)
    )
    results.foreach(_ should not include secret)
    results.lift(1).getOrElse("") should include("1.234")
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
    refused(file("~$a.xlsx", Array[Byte](1))) shouldBe NotTable("~$a.xlsx")
  }
