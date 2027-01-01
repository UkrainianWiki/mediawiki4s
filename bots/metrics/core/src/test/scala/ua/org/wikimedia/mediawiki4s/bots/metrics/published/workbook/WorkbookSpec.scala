package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import scala.concurrent.duration.*

import org.scalatest.concurrent.TimeLimits.failAfter
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.TestWorkbook

/** Made-up workbooks, written part by part as Google Sheets and Excel write theirs. */
class WorkbookSpec extends AnyFlatSpec with Matchers:

  import TestWorkbook.*
  import WorkbookError.*

  private def cellsOf(workbook: TestWorkbook): Map[String, SheetCell] =
    Workbook.read(workbook.bytes) match
      case Right(Vector(sheet)) => sheet.cells.map((at, cell) => at.text -> cell)
      case other                => fail(s"not one sheet: $other")

  private def refused(workbook: TestWorkbook): Option[WorkbookError] =
    Workbook.read(workbook.bytes).left.toOption

  private def typed(value: String) = SheetCell(value, None, None)

  private def formulaOf(cells: Map[String, SheetCell], at: String): Option[String] =
    cells.get(at).flatMap(_.formula)

  "A cell's place" should "be written as spreadsheets do" in {
    CellRef(1, 18).text shouldBe "B19"
    CellRef(25, 0).text shouldBe "Z1"
    CellRef(26, 0).text shouldBe "AA1"
    CellRef(16383, 1048575).text shouldBe "XFD1048576"
    Vector("B19", "Z1", "AA1", "ZZ3", "AAA7", "XFD1048576").foreach(text =>
      CellRef.read(text).map(_.text) shouldBe Some(text)
    )
    CellRef.read("$B$19") shouldBe Some(CellRef(1, 18))
    Vector("B0", "XFE1", "A1048577", "B", "19", "", "B19x").foreach(text =>
      CellRef.read(text) shouldBe None
    )
  }

  "A workbook" should "give shared and inline strings, numbers and errors as text" in {
    cellsOf(
      TestWorkbook(
        """<row r="2"><c r="A2" s="1" t="s"><v>1</v></c><c r="B2"><v>42</v></c>
          |<c r="C2" t="inlineStr"><is><t>Example &amp; more</t></is></c>
          |<c r="D2" t="e"><f>B9+#REF!</f><v>#REF!</v></c><c r="E2" t="b"><v>1</v></c>
          |<c r="F2" t="str"><f>A2&amp;"x"</f><v>Example photosx</v></c><c r="G2" s="4"/></row>""".stripMargin,
        "<t>unused</t>",
        "<r><t>Example </t></r><r><rPr><b/></rPr><t>photos</t></r><rPh><t>sound</t></rPh>"
      )
    ) shouldBe Map(
      "A2" -> typed("Example photos"),
      "B2" -> typed("42"),
      "C2" -> typed("Example & more"),
      "D2" -> SheetCell("#REF!", Some("B9+#REF!"), None),
      "E2" -> typed("TRUE"),
      "F2" -> SheetCell("Example photosx", Some("A2&\"x\""), None)
    )
  }

  it should "give a number as a person writes it" in {
    val cells = cellsOf(
      TestWorkbook(
        """<row r="1"><c><v>16.0</v></c><c><v>1.2E3</v></c><c><v>0.10000000000000001</v></c>
          |<c><v>-7.50</v></c><c><v>0</v></c><c><v>1E999999999</v></c></row>""".stripMargin
      )
    )
    Vector("A1", "B1", "C1", "D1", "E1", "F1").map(cells(_).value) shouldBe
      Vector("16", "1200", "0.1", "-7.5", "0", "1E999999999")
  }

  it should "give a formula with the value that the file keeps for it" in {
    cellsOf(
      TestWorkbook("""<row r="19"><c r="B19"><f>SUM(B4:B18)</f><v>310.0</v></c></row>""")
    ) shouldBe Map("B19" -> SheetCell("310", Some("SUM(B4:B18)"), None))
  }

  it should "place rows and cells without an address after the one before" in {
    cellsOf(
      TestWorkbook("""<row><c><v>1</v></c><c r="D1"><v>2</v></c><c><v>3</v></c></row>
          |<row r="5"><c><v>4</v></c></row><row><c><v>5</v></c></row>""".stripMargin)
    ).view.mapValues(_.value).toMap shouldBe
      Map("A1" -> "1", "D1" -> "2", "E1" -> "3", "A5" -> "4", "A6" -> "5")
  }

  it should "read the characters that a string has as their codes" in {
    cellsOf(
      TestWorkbook(
        """<row r="1"><c r="A1" t="s"><v>0</v></c></row>""",
        "<t>a_x0009_b_x005F_x0009_</t>"
      )
    ) shouldBe Map("A1" -> typed("a\tb_x0009_"))
  }

  it should "tell a text that looks like a number from one" in {
    cellsOf(
      TestWorkbook(
        """<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1"><v>1.234</v></c>
          |<c r="C1" t="inlineStr"><is><t>Example 1</t></is></c></row>""".stripMargin,
        "<t>1.234</t>"
      )
    ) shouldBe Map(
      "A1" -> typed("1.234").copy(isNumberAsText = true),
      "B1" -> typed("1.234"),
      "C1" -> typed("Example 1")
    )
  }

  it should "have its sheets in their order, each by the file that the workbook names for it" in {
    val two = TestWorkbook("""<row r="1"><c r="A1"><v>1</v></c></row>""")
      .having(
        WorkbookPart,
        workbook(
          """<sheet name="Plan" sheetId="1" r:id="b"/><sheet name="Chart" sheetId="2" r:id="c"/>
            |<sheet name="Results" sheetId="3" state="hidden" r:id="a"/>""".stripMargin
        )
      )
      .having(
        WorkbookLinks,
        links(
          link("a", "worksheet", "worksheets/sheet1.xml"),
          link("b", "worksheet", "/xl/other/Plan.xml"),
          link("c", "chartsheet", "chartsheets/sheet1.xml")
        )
      )
      .having("xl/other/plan.xml", sheet("""<row r="1"><c r="A1"><v>2</v></c></row>"""))
    Workbook.read(two.bytes) shouldBe Right(
      Vector(
        Sheet("Plan", Map(CellRef(0, 0) -> typed("2"))),
        Sheet("Results", Map(CellRef(0, 0) -> typed("1")))
      )
    )
  }

  it should "tell which cells are merged" in {
    val merged = TestWorkbook("""<row r="1"><c r="A1"><v>1</v></c></row>""").having(
      SheetPart,
      sheet("""<row r="1"><c r="A1"><v>1</v></c></row>""").replace(
        "<pageMargins",
        """<mergeCells count="2"><mergeCell ref="A1:A3"/><mergeCell ref="C2:D2"/></mergeCells><pageMargins"""
      )
    )
    Workbook.read(merged.bytes).map(_.flatMap(_.merged)) shouldBe
      Right(Vector("A1:A3", "C2:D2").flatMap(CellRange.read))
  }

  it should "have a text cut where no spreadsheet lets a cell go on" in {
    val long = "x" * 40_000
    val cells = cellsOf(
      TestWorkbook(
        s"""<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="str"><v>$long</v></c></row>""",
        s"<t>$long</t>"
      )
    )
    Vector("A1", "B1").foreach(at => cells(at).value shouldBe "x" * 32_767 + "…")
  }

  private def styled(styles: String, rows: String): TestWorkbook =
    TestWorkbook(rows)
      .having(
        WorkbookLinks,
        links(link("rId3", "worksheet", "worksheets/sheet1.xml"), link("s", "styles", "styles.xml"))
      )
      .having("xl/styles.xml", s"<styleSheet>$styles</styleSheet>")

  private def datesOf(workbook: TestWorkbook): Map[String, String] =
    cellsOf(workbook).flatMap((at, cell) => cell.date.map(at -> _.toString))

  "A date" should "be told by the format of its cell, beside its number" in {
    val styles =
      """<numFmts count="6"><numFmt numFmtId="164" formatCode="dd\.mm\.yyyy"/>
        |<numFmt numFmtId="165" formatCode="#,##0.00&quot; days&quot;"/>
        |<numFmt numFmtId="166" formatCode="[Red]0;[h]:mm"/>
        |<numFmt numFmtId="167" formatCode="hh:mm:ss.000"/>
        |<numFmt numFmtId="168" formatCode="yyyy-mm-dd hh:mm:ss.000"/>
        |<numFmt numFmtId="169" formatCode="[$-409]mmmm;@"/></numFmts>
        |<cellStyleXfs><xf numFmtId="14"/></cellStyleXfs>
        |<cellXfs><xf numFmtId="0"/><xf numFmtId="14"/><xf numFmtId="164"/><xf numFmtId="165"/>
        |<xf numFmtId="166"/><xf numFmtId="167"/><xf numFmtId="168"/><xf numFmtId="169"/>
        |<xf numFmtId="20"/><xf numFmtId="4"/></cellXfs>""".stripMargin
    val dated = (0 to 9).map(style => s"""<c s="${style.toString}"><v>46112.75</v></c>""").mkString
    val workbook =
      styled(styles, s"""<row>$dated<c><v>46112</v></c><c s="99"><v>1</v></c></row>""")
    datesOf(workbook) shouldBe Vector("B1", "C1", "G1", "H1").map(_ -> "2026-03-31").toMap
    cellsOf(workbook)("B1").value shouldBe "46112.75"
  }

  it should "be none where the styles do not read, and the workbook be read all the same" in {
    val rows = """<row><c s="1"><v>46112</v></c><c><v>7</v></c></row>"""
    val whole = styled("""<cellXfs><xf numFmtId="0"/><xf numFmtId="14"/></cellXfs>""", rows)
    datesOf(whole).keySet shouldBe Set("A1")
    val linked = links(
      link("rId3", "worksheet", "worksheets/sheet1.xml"),
      link("s", "styles", "nowhere.xml")
    )
    for (what, workbook) <- Vector(
        "a link to nothing" -> whole.having(WorkbookLinks, linked),
        "another element" -> whole.having("xl/styles.xml", "<other/>"),
        "no XML" -> whole.having("xl/styles.xml", "<styleSheet><cellXfs>")
      )
    do
      withClue(s"$what: ") {
        cellsOf(workbook).view.mapValues(_.value).toMap shouldBe Map("A1" -> "46112", "B1" -> "7")
        datesOf(workbook) shouldBe empty
      }
  }

  it should "be none for a text, an error or a number that is no day" in {
    datesOf(
      styled(
        """<cellXfs><xf numFmtId="14"/></cellXfs>""",
        """<row><c><v>1</v></c><c><v>59</v></c><c><v>60</v></c><c><v>61</v></c><c><v>0</v></c>
          |<c><v>-5</v></c><c><v>2958465</v></c><c><v>2958466</v></c><c t="str"><v>46112</v></c>
          |<c t="e"><v>#REF!</v></c><c t="d"><v>2026-03-31T00:00:00</v></c><c t="d"><v>x</v></c>
          |</row>""".stripMargin
      )
    ) shouldBe Map(
      "A1" -> "1900-01-01",
      "B1" -> "1900-02-28",
      "D1" -> "1900-03-01",
      "G1" -> "9999-12-31",
      "K1" -> "2026-03-31"
    )
  }

  it should "be counted from 1904 where the workbook says so" in {
    val old = styled(
      """<cellXfs><xf numFmtId="14"/></cellXfs>""",
      "<row><c><v>0</v></c><c><v>44650</v></c></row>"
    ).having(
      WorkbookPart,
      TestWorkbook
        .workbook("""<sheet name="Example" sheetId="7" r:id="rId3"/>""")
        .replace("<sheets>", """<workbookPr date1904="1"/><sheets>""")
    )
    datesOf(old) shouldBe Map("A1" -> "1904-01-01", "B1" -> "2026-03-31")
  }

  "What a format shows beside a number" should "be told with its cell" in {
    val formats = Vector(
      "[$$-409]#,##0.00" -> Vector("$"),
      "#,##0.00 &quot;₴&quot;" -> Vector("₴"),
      "[$USD] #,##0.00" -> Vector("USD"),
      "#,##0.00\\ [$грн.-422]" -> Vector("грн."),
      "_-* #,##0.00\\ \\г\\р\\н_-;-* #,##0.00\\ \\г\\р\\н_-;_-* &quot;-&quot;??_-;_-@_-" -> Vector(
        "грн"
      ),
      "[Red]-€#,##0;($#,##0)" -> Vector("€", "$"),
      "General &quot;zł&quot;;;&quot;none&quot;" -> Vector("zł"),
      "#,##0.00&quot; days; USD&quot;" -> Vector("days", "USD"),
      "[$-409]#,##0.00_);[Red]\\(0%\\)" -> Vector.empty,
      "0.00E+00" -> Vector.empty,
      "[$€-2]dd\\.mm\\.yyyy" -> Vector.empty
    )
    val own = formats.zipWithIndex.map { case ((code, _), at) =>
      s"""<numFmt numFmtId="${(at + 164).toString}" formatCode="$code"/>"""
    }
    val ids = formats.indices.map(_ + 164) ++ Vector(44, 4, 0)
    val styles = own.mkString("<numFmts>", "", "</numFmts>") +
      ids.map(id => s"""<xf numFmtId="${id.toString}"/>""").mkString("<cellXfs>", "", "</cellXfs>")
    val cells = ids.indices.map(at => s"""<c s="${at.toString}"><v>46112</v></c>""").mkString
    val read = cellsOf(styled(styles, s"<row>$cells</row>"))
    val units = ids.indices.map(at => read(CellRef(at, 0).text).units)
    units shouldBe formats
      .map((_, units) => units) ++ Vector(Vector("¤"), Vector.empty, Vector.empty)
  }

  it should "not be told of a text or of an empty cell" in {
    val dollars = """<numFmts><numFmt numFmtId="164" formatCode="$0"/></numFmts>
      |<cellXfs><xf numFmtId="164"/></cellXfs>""".stripMargin
    cellsOf(styled(dollars, """<row><c t="str"><v>5</v></c><c/><c><v>5</v></c></row>""")).view
      .mapValues(_.units)
      .toMap shouldBe Map("A1" -> Vector.empty, "C1" -> Vector("$"))
  }

  "A shared formula" should "be given to each cell that shares it, moved" in {
    val cells = cellsOf(
      TestWorkbook(
        """<row r="19"><c r="B19"><f t="shared" ref="B19:E19" si="0">SUM(B4:B17)-B14</f><v>1</v></c>
          |<c r="C19"><f t="shared" si="0"/><v>2</v></c><c r="D19"><v>3</v></c>
          |<c r="E19"><f t="shared" si="0"/><v>4</v></c><c r="F19"><f t="shared" si="0"/><v>5</v></c>
          |</row>""".stripMargin
      )
    )
    formulaOf(cells, "B19") shouldBe Some("SUM(B4:B17)-B14")
    formulaOf(cells, "C19") shouldBe Some("SUM(C4:C17)-C14")
    formulaOf(cells, "E19") shouldBe Some("SUM(E4:E17)-E14")
    withClue("a number typed among them has no formula:") { cells("D19") shouldBe typed("3") }
    withClue("outside its range:") { cells("F19") shouldBe typed("5") }
  }

  it should "keep what $ holds in place, strings, functions and names of sheets" in {
    val formula =
      "ROUND($B4*B$5,-1)+LOG10($A$1)&amp;\"B4 \"\"C5\"\"\"+Plan2!B4+'B4 it''s'!B4*TRUE+1.5E3"
    val cells = cellsOf(
      TestWorkbook(
        s"""<row r="6"><c r="B6"><f t="shared" ref="B6:C7" si="3">$formula</f><v>1</v></c></row>
           |<row r="7"><c r="C7"><f t="shared" si="3"/><v>2</v></c></row>""".stripMargin
      )
    )
    formulaOf(cells, "C7") shouldBe Some(
      "ROUND($B5*C$5,-1)+LOG10($A$1)&\"B4 \"\"C5\"\"\"+Plan2!C5+'B4 it''s'!C5*TRUE+1.5E3"
    )
  }

  it should "be none where it cannot be moved for certain" in {
    val unknown = Vector(
      "SUM(B:B)",
      "SUM(4:17)",
      "SUM($4:$17)",
      "Rate*B4",
      "Table1[Pages]",
      "[1]Plan!B4",
      "AB1:AB3!C4",
      "AB1 !C4",
      "B4#",
      "\"open",
      "SUM(4 : 17)",
      "XFD4",
      "LOG10 (A1)",
      "8" * 9000
    )
    unknown.foreach { formula =>
      withClue(s"$formula: ") {
        val cells = cellsOf(
          TestWorkbook(
            s"""<row r="1"><c r="B1"><f t="shared" ref="B1:C1" si="0">$formula</f><v>1</v></c>
               |<c r="C1"><f t="shared" si="0"/><v>2</v></c></row>""".stripMargin
          )
        )
        formulaOf(cells, "B1") shouldBe Some(formula)
        cells("C1") shouldBe typed("2")
      }
    }
  }

  it should "be none where two have one number, or no range tells whose it is" in {
    val twice = cellsOf(
      TestWorkbook(
        """<row r="1"><c r="A1"><f t="shared" ref="A1:C1" si="0">A4</f></c>
          |<c r="B1"><f t="shared" ref="A1:C1" si="0">A5</f></c>
          |<c r="C1"><f t="shared" si="0"/><v>1</v></c></row>""".stripMargin
      )
    )
    twice("C1") shouldBe typed("1")
    val nowhere = cellsOf(
      TestWorkbook(
        """<row r="1"><c r="A1"><f t="shared" si="0">A4</f></c>
          |<c r="C1"><f t="shared" si="0"/><v>1</v></c></row>""".stripMargin
      )
    )
    nowhere("C1") shouldBe typed("1")
  }

  it should "cost nothing for a range that is the whole sheet" in {
    cellsOf(
      TestWorkbook(
        """<row r="1"><c r="A1"><f t="shared" ref="A1:XFD1048576" si="0">A2</f><v>1</v></c>
          |<c r="B1"><f t="shared" si="0"/><v>1</v></c></row>""".stripMargin
      )
    ).keySet shouldBe Set("A1", "B1")
  }

  private val OneCell = """<row r="19"><c r="B19"><v>7</v></c></row>"""

  private val Placeholder =
    "[Threaded comment]\n\nYour version of the program allows you to read this threaded comment; " +
      "learn more: https://example.org/more\n\nComment:\n    Without the workshops\nReply:\n    Rounded"

  private def noted(comments: String): TestWorkbook =
    TestWorkbook(OneCell)
      .having(SheetLinks, links(link("x", "comments", "../notes/example.xml")))
      .having("xl/notes/example.xml", comments)

  private def commentsOf(workbook: TestWorkbook): Map[String, String] =
    cellsOf(workbook).collect { case (at, SheetCell(_, _, Some(text), _, _, _)) => at -> text }

  "A comment" should "be its text alone, without its author, found by the sheet's links" in {
    val workbook = noted(
      comments(
        Vector("ExampleUser", ""),
        """<comment ref="B19" authorId="0"><text><r><rPr><b/></rPr><t>ExampleUser:</t></r>
          |<r><t xml:space="preserve">
          |Rounded to tens</t></r></text></comment>
          |<comment ref="C3" authorId="1"><text><t>See the row below
          |	-ExampleUser
          |----
          |Done
          |	-ExampleUser</t></text></comment>""".stripMargin
      )
    )
    commentsOf(workbook) shouldBe
      Map("B19" -> "Rounded to tens", "C3" -> "See the row below\nDone")
    cellsOf(workbook)("B19").value shouldBe "7"
    cellsOf(workbook)("C3").value shouldBe ""
    Workbook.read(workbook.bytes).toString should not include "ExampleUser"
  }

  it should "lack what the program wrote before a threaded one" in {
    val workbook = noted(
      comments(
        Vector("tc={00000000-0000-0000-0000-000000000001}"),
        s"""<comment ref="B19" authorId="0"><text><t>$Placeholder</t></text></comment>"""
      )
    )
    commentsOf(workbook) shouldBe Map("B19" -> "Without the workshops\nRounded")
  }

  it should "come from the thread itself where the file has it" in {
    val workbook = noted(
      comments(
        Vector("ExampleUser"),
        s"""<comment ref="B19" authorId="0"><text><t>$Placeholder</t></text></comment>
           |<comment ref="C1" authorId="0"><text><t>A note</t></text></comment>""".stripMargin
      )
    ).having(
      SheetLinks,
      links(
        link("x", "comments", "../notes/example.xml"),
        link("y", "threadedComment", "../threads/example.xml")
      )
    ).having(
      "xl/threads/example.xml",
      """<ThreadedComments xmlns="http://schemas.microsoft.com/office/spreadsheetml/2018/threadedcomments">
        |<threadedComment ref="B19" personId="{1}" id="{2}"><text>First</text></threadedComment>
        |<threadedComment ref="B19" personId="{1}" id="{3}" parentId="{2}"><text>Second</text></threadedComment>
        |</ThreadedComments>""".stripMargin
    )
    commentsOf(workbook) shouldBe Map("B19" -> "First\nSecond", "C1" -> "A note")
  }

  /** With a note, threads and the persons who wrote them, as Google Sheets exports them. */
  private def threaded(persons: String, list: String, notes: String = ""): TestWorkbook =
    noted(comments(Vector(""), notes))
      .having(
        SheetLinks,
        links(
          link("x", "comments", "../notes/example.xml"),
          link("y", "threadedComment", "../threads/example.xml")
        )
      )
      .having("xl/threads/example.xml", threads(list))
      .having(
        WorkbookLinks,
        links(
          link("rId3", "worksheet", "worksheets/sheet1.xml"),
          link("rId5", "person", "persons/person.xml")
        )
      )
      .having("xl/persons/person.xml", persons)

  private def note(at: String, text: String): String =
    s"""<comment ref="$at" authorId="0"><text><t xml:space="preserve">$text</t></text></comment>"""

  it should "have \"…\" for the persons whom the file lists, in any case" in {
    val workbook = threaded(
      persons("Example User", "ExampleBot", "someone@example.org"),
      thread("B1", "@Example User, see the row of ExampleBot") +
        thread("B2", "@someone@example.org thanks, EXAMPLE USER") +
        thread("B3", "Of Example\u00a0User's list; ExampleBots and anotherexamplebot stay") +
        thread("B4", "@ExampleBotthanks"),
      note("B5", "Asked Example User\n- photos\n-files")
    )
    commentsOf(workbook) shouldBe Map(
      "B1" -> "…, see the row of …",
      "B2" -> "… thanks, …",
      "B3" -> "Of …'s list; ExampleBots and anotherexamplebot stay",
      "B4" -> "…thanks",
      "B5" -> "Asked …\n- photos\n-files"
    )
  }

  it should "have \"…\" where the file says that a person is mentioned, by a part of the name too" in {
    val mention = """<x:mention mentionpersonId="{1}" mentionId="{8}" startIndex="6" length="8"/>"""
    val astray = """<x:mention mentionpersonId="{1}" startIndex="0" length="3"/>
        |<x:mention mentionpersonId="{1}" startIndex="6" length="900"/>
        |<x:mention mentionpersonId="{1}" startIndex="-1" length="x"/>""".stripMargin
    commentsOf(
      threaded(
        persons("Example User"),
        thread("B1", "Hello @Example, look", mention * 2) + thread("B2", "Hello @you", astray)
      )
    ) shouldBe Map("B1" -> "Hello …, look", "B2" -> "Hello @you")
  }

  it should "lack the line that tells whom it is assigned to" in {
    commentsOf(
      threaded(
        persons("Example User", "someone@example.org"),
        thread("B1", "@Example User please check\nAssigned to Example User") +
          thread("B2", "Перевірте\nПризначено користувачу someone@example.org") +
          thread("B3", "Assigned to the second row\nand to Example User")
      )
    ) shouldBe Map(
      "B1" -> "… please check",
      "B2" -> "Перевірте",
      "B3" -> "Assigned to the second row\nand to …"
    )
  }

  it should "lack the author's line after each reply of a thread kept as a note" in {
    commentsOf(
      noted(
        comments(
          Vector(""),
          note(
            "B1",
            "First\n\t-Example User\nSecond, not third\n- photos\n-files\n\t-Other Example\n"
          ) +
            note("B2", "\t-Example User") +
            note("B3", "\t-Example User\n----\nAsk Other Example\n\t-Example User") +
            note("B4", "Plan\n----\n-one\n- two words")
        )
      )
    ) shouldBe Map(
      "B1" -> "First\nSecond, not third\n- photos\n-files",
      "B3" -> "Ask …",
      "B4" -> "Plan\n----\n-one\n- two words"
    )
  }

  it should "keep a line with a tab and a dash in a note that nobody signed" in {
    val long = "x " * 600
    val list = s"Left out:\n\t-no data\n\t-$long\nand the rest"
    commentsOf(
      noted(comments(Vector(""), note("B1", list) + note("B2", "There is no data yet")))
    ) shouldBe Map("B1" -> list, "B2" -> "There is no data yet")
    withClue("nor is a last line too long to be a name a signature:") {
      commentsOf(noted(comments(Vector(""), note("B1", s"One\n\t-${long.trim}")))) shouldBe
        Map("B1" -> s"One\n\t-${long.trim}")
    }
  }

  it should "keep a word that has a short name of two words inside" in {
    commentsOf(
      threaded(persons("Ol K"), thread("B1", "The control key of Ol K, and Ol K's"))
    ) shouldBe Map("B1" -> "The control key of …, and …'s")
  }

  it should "be read with a hundred persons and many short comments" in {
    val names = Vector.tabulate(100)(n => s"Example User ${n.toString}")
    val list = (1 to 600).map(row => thread(s"B${row.toString}", "Asked Example User 7")).mkString
    val read = commentsOf(threaded(persons(names*), list))
    read.size shouldBe 600
    read.values.toSet shouldBe Set("Asked …")
  }

  it should "lack a name that the file writes with codes" in {
    val coded = "Al_x0069_ce Example"
    commentsOf(noted(comments(Vector(coded), note("B1", s"As $coded said")))) shouldBe
      Map("B1" -> "As … said")
    commentsOf(noted(comments(Vector(coded), note("B1", "As Alice Example said")))) shouldBe
      Map("B1" -> "As … said")
    for text <- Vector(coded, "Alice Example") do
      commentsOf(threaded(persons(coded), thread("B1", s"As $text said"))) shouldBe
        Map("B1" -> "As … said")
  }

  it should "have no name of an author of another sheet's comments" in {
    val row = """<row r="1"><c r="A1"><v>1</v></c></row>"""
    val two = noted(comments(Vector("ExampleUser"), note("A1", "ExampleUser:\nmine")))
      .having(
        WorkbookPart,
        workbook(
          """<sheet name="a" sheetId="1" r:id="b"/><sheet name="b" sheetId="2" r:id="rId3"/>"""
        )
      )
      .having(
        WorkbookLinks,
        links(
          link("rId3", "worksheet", "worksheets/sheet1.xml"),
          link("b", "worksheet", "worksheets/sheet2.xml")
        )
      )
      .having("xl/worksheets/sheet2.xml", sheet(row))
      .having(
        "xl/worksheets/_rels/sheet2.xml.rels",
        links(link("x", "comments", "../notes/two.xml"))
      )
      .having("xl/notes/two.xml", comments(Vector(""), note("A1", "As ExampleUser said")))
    Workbook.read(two.bytes).map(_.map(_.cells(CellRef(0, 0)).comment)) shouldBe
      Right(Vector(Some("As … said"), Some("mine")))
  }

  "What is no workbook" should "be told so" in {
    def read(text: String) = Workbook.read(text.getBytes(UTF_8))
    read("<!DOCTYPE html><html><body>Sign in</body></html>") shouldBe Left(NotWorkbook)
    read("") shouldBe Left(NotWorkbook)
    Workbook.read(zip(Vector("notes.txt" -> "x".getBytes(UTF_8)))) shouldBe Left(NotWorkbook)
    refused(TestWorkbook("").having(WorkbookPart, "<document/>")) shouldBe Some(NotWorkbook)
  }

  "A part that unpacks to too much" should "be refused, used or not" in {
    val big = Array.fill[Byte](50 * 1024 * 1024 + 1)(' ')
    Workbook.read(zip(Vector("xl/media/example.png" -> big))) shouldBe Left(TooBig)
  }

  "Parts that together unpack to too much" should "be refused" in {
    val half = Array.fill[Byte](40 * 1024 * 1024)(' ')
    Workbook.read(zip(Vector("a" -> half, "b" -> half, "c" -> half))) shouldBe Left(TooBig)
  }

  "Too many cells" should "be refused" in {
    val row = s"<row>${"<c><v>1</v></c>" * 10000}</row>"
    refused(TestWorkbook(row * 51)) shouldBe Some(TooBig)
  }

  "Too many sheets" should "be refused, of charts too" in {
    val charts = TestWorkbook("")
      .having(WorkbookPart, workbook("""<sheet name="" r:id="c"/>""" * 600000))
      .having(WorkbookLinks, links(link("c", "chartsheet", "chartsheets/sheet1.xml")))
    refused(charts) shouldBe Some(TooBig)
  }

  "Many sheets and many links" should "be read without looking through all links for each" in {
    val many = TestWorkbook("")
      .having(WorkbookPart, workbook("""<sheet name="" r:id="c"/>""" * 50000))
      .having(
        WorkbookLinks,
        links(link("a", "image", "x") * 50000, link("c", "chartsheet", "chartsheets/sheet1.xml"))
      )
    failAfter(5.seconds) { Workbook.read(many.bytes) shouldBe Right(Vector.empty) }
  }

  "Many names in long comments" should "be refused before they are looked for" in {
    val names = Vector.tabulate(50000)(n => s"Example User ${n.toString}")
    failAfter(20.seconds) {
      refused(threaded(persons(names*), thread("B1", "Example User x " * 50000))) shouldBe
        Some(TooBig)
    }
  }

  "A name of thousands of words" should "be refused, not looked for" in {
    val name = "a " * 10000 + "a"
    refused(threaded(persons(name), thread("B1", name))) shouldBe Some(TooBig)
  }

  "Long formulas shared by many cells" should "be refused before their texts fill the memory" in {
    val long = s"\"${"x" * 8000}\""
    val sharing = "<c><f t=\"shared\" si=\"0\"/></c>" * 10000
    refused(
      TestWorkbook(
        s"""<row r="1"><c r="A1"><f t="shared" ref="A1:XFD1" si="0">$long</f></c>$sharing</row>"""
      )
    ) shouldBe Some(TooBig)
  }

  "A document type" should "be refused, and nothing it names opened" in {
    val secret = Files.createTempFile("example", ".txt")
    try
      Files.writeString(secret, "outside")
      val outside =
        s"""<!DOCTYPE worksheet [<!ENTITY x SYSTEM "${secret.toUri}">]>
           |<worksheet><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>&x;</t></is></c></row>
           |</sheetData></worksheet>""".stripMargin
      refused(TestWorkbook("").having(SheetPart, outside)) shouldBe Some(Damaged)
      refused(
        TestWorkbook("").having(SheetPart, s"<!DOCTYPE worksheet><worksheet/>")
      ) shouldBe Some(Damaged)
    finally Files.delete(secret)
  }

  "Many characters written as entities" should "read" in {
    val text = "&lt;" * 200000
    cellsOf(
      TestWorkbook("""<row r="1"><c r="A1" t="s"><v>0</v></c></row>""", s"<t>$text</t>")
    ) shouldBe Map("A1" -> typed("<" * 32_767 + "…"))
  }

  "A damaged workbook" should "be told so, never thrown" in {
    val whole = noted(comments(Vector(""), ""))
    val broken = Vector(
      "no sheet's file" -> whole.without(SheetPart),
      "no links of the workbook" -> whole.without(WorkbookLinks),
      "no strings' file" -> whole.without(StringsPart),
      "no comments' file" -> whole.without("xl/notes/example.xml"),
      "a string that is not there" -> TestWorkbook("""<row><c t="s"><v>0</v></c></row>"""),
      "a string's number that is none" ->
        TestWorkbook("""<row><c t="s"><v>-1</v></c></row>""", "<t>a</t>"),
      "a cell twice" ->
        TestWorkbook("""<row><c r="A1"><v>1</v></c><c r="A1"><v>2</v></c></row>"""),
      "a cell's place" -> TestWorkbook("""<row><c r="A0"><v>1</v></c></row>"""),
      "a row's number" -> TestWorkbook("""<row r="99999999999"><c><v>1</v></c></row>"""),
      "a kind of cell" -> TestWorkbook("""<row><c t="x"><v>1</v></c></row>"""),
      "an element in a value" -> TestWorkbook("""<row><c><v>1<b/></v></c></row>"""),
      "XML cut short" -> whole.having(SheetPart, "<worksheet><sheetData>"),
      "text after the XML" -> whole.having(SheetPart, "<worksheet/><more/>"),
      "an entity that nothing declares" ->
        TestWorkbook("""<row><c t="str"><v>&x;</v></c></row>"""),
      "another part in place of a sheet" -> whole.having(SheetPart, "<chartsheet/>"),
      "one file for two sheets" -> whole.having(
        WorkbookPart,
        workbook(
          """<sheet name="a" sheetId="1" r:id="rId3"/><sheet name="b" sheetId="2" r:id="rId3"/>"""
        )
      ),
      "a link out of the file" -> whole.having(
        SheetLinks,
        links(link("x", "comments", "../../../../notes/example.xml"))
      ),
      "a link to an address" -> whole.having(
        SheetLinks,
        links(
          """<Relationship Id="x" Type="a/comments" TargetMode="External" Target="https://example.org/"/>"""
        )
      ),
      "two texts of one comment" -> noted(
        comments(
          Vector(""),
          """<comment ref="A1" authorId="0"><text><t>a</t></text><text><t>b</t></text></comment>"""
        )
      ),
      "a comment's place" -> noted(
        comments(Vector(""), """<comment ref="?" authorId="0"><text><t>a</t></text></comment>""")
      )
    )
    cellsOf(whole).keySet shouldBe Set("B19")
    broken.foreach((what, workbook) =>
      withClue(s"$what: ") { refused(workbook) shouldBe Some(Damaged) }
    )
  }

  "A file cut short or changed anywhere" should "never throw" in {
    val bytes = noted(
      comments(Vector(""), """<comment ref="B19" authorId="0"><text><t>a</t></text></comment>""")
    ).bytes
    bytes.indices.foreach { at =>
      Workbook.read(bytes.take(at)): Unit
      Workbook.read(bytes.updated(at, (bytes(at) ^ 0x15).toByte)): Unit
    }
    Workbook.read(bytes.take(bytes.length / 2)) shouldBe Left(Damaged)
  }

  "Its XML broken anywhere" should "never throw" in {
    val rows = """<row r="1"><c r="A1"><f t="shared" ref="A1:B1" si="0">A2</f><v>1</v></c>""" +
      """<c r="B1"><f t="shared" si="0"/></c></row>"""
    val part = sheet(rows)
    part.indices.foreach { at =>
      Workbook.read(TestWorkbook("").having(SheetPart, part.take(at)).bytes) shouldBe Left(Damaged)
      Vector('<', '&', '"', '\u0000').foreach(sign =>
        Workbook.read(TestWorkbook("").having(SheetPart, part.updated(at, sign)).bytes): Unit
      )
    }
  }
