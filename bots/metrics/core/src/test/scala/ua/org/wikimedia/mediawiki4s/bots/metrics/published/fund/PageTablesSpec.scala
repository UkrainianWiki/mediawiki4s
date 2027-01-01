package ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund

import java.time.Duration

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{LargeTable, Reason}

class PageTablesSpec extends AnyFlatSpec with Matchers:

  /** The texts of every row of the tables. */
  private def texts(text: String): Vector[Vector[Vector[String]]] =
    PageTables.read(text).map(_.rows.map(_.cells.map(_.text)))

  private def only(text: String): Vector[Vector[String]] = texts(text) match
    case Vector(table) => table
    case tables        => fail(s"${tables.size.toString} tables")

  "A page's tables" should "have their rows, on one line or on several" in {
    only("""{| class="wikitable"
           |! Name !! Target || Result
           |! Comment
           ||-
           || One || 1 || 2 !! 3
           || four
           ||- style="color: red"
           || Two
           ||}""".stripMargin) shouldBe Vector(
      Vector("Name", "Target", "Result", "Comment"),
      Vector("One", "1", "2 !! 3", "four"),
      Vector("Two")
    )
  }

  it should "have a caption and the heading of their section" in {
    val tables = PageTables.read("""== '''First''' ==
        |{|
        ||+ class="x" | '''Of the first'''
        |goes on
        |! Name
        ||}
        |=== Second ===
        |{|
        || a
        ||}""".stripMargin)
    tables.map(_.section) shouldBe Vector(Some("First"), Some("Second"))
    tables.map(_.caption) shouldBe Vector(Some("Of the first\ngoes on"), None)
    tables.map(_.rows.size) shouldBe Vector(1, 1)
  }

  it should "keep the lines of a cell, and nothing of a comment" in {
    only("""{|
           || a<!-- | b
           ||- --> c
           |* one | two
           |
           |* three || four
           || <!-- 5 -->6
           ||}""".stripMargin) shouldBe Vector(Vector("a c\n* one | two\n* three || four", "6"))
  }

  it should "lose the attributes of a cell and its bold marks, but no link's text" in {
    only("""{|
           || align="right" | '''7''' || [[Example|label]] || ''it''
           ||}""".stripMargin) shouldBe Vector(Vector("7", "[[Example|label]]", "it"))
  }

  it should "be read one in another, the outer cell keeping a mark of the inner one" in {
    texts("""{|
            || 12
            |{|
            || inner
            ||}
            || after
            ||-
            || next
            ||}""".stripMargin) shouldBe Vector(
      Vector(Vector("12\n{|", "after"), Vector("next")),
      Vector(Vector("inner"))
    )
  }

  it should "be laid out with the cells that cover several rows or columns" in {
    only("""{|
           || a || rowspan="2" | b || c
           ||-
           || d || e
           ||-
           || colspan=2 | f || g
           ||}""".stripMargin) shouldBe Vector(
      Vector("a", "b", "c"),
      Vector("d", "b", "e"),
      Vector("f", "f", "g")
    )
    val cells =
      PageTables.read("{|\n| a || rowspan=2 | b\n|-\n| c\n|}").flatMap(_.rows).map(_.cells)
    cells.map(_.map(_.isMerged)) shouldBe Vector(Vector(false, true), Vector(false, true))
    cells.map(_.map(_.isRepeated)) shouldBe Vector(Vector(false, false), Vector(false, true))
    // One cell in all its rows but the first, so its name is read once.
    val merged = PageTables.read("{|\n| rowspan=3 | a\n|-\n| b\n|-\n| c\n|}").head.rows
    merged(1).cells.head should be theSameInstanceAs merged(2).cells.head
  }

  it should "end a row where a cell is lacking, though one from above comes later" in {
    only("""{|
           || a || b || rowspan=2 | c
           ||-
           || d
           ||}""".stripMargin) shouldBe Vector(Vector("a", "b", "c"), Vector("d"))
  }

  it should "not be laid out where its merged cells would make it huge, and say so" in {
    val row = "|-\n| rowspan=9999 colspan=999 | x || y\n"
    val tables = PageTables.read(s"{|\n${row * 1000}|}\n{|\n| a\n|}")
    tables.map(_.isLaidOut) shouldBe Vector(false, true)
    tables.map(_.rows.map(_.cells.size).distinct) shouldBe Vector(Vector(2), Vector(1))
    only("{|\n| rowspan=99999999999 | a\n|-\n| b\n|}") shouldBe Vector(
      Vector("a"),
      Vector("a", "b")
    )
  }

  it should "have the source of a cell in HTML without its tags" in {
    val cells = PageTables.read("<table><tr><td>1650</td><td class=x> [[A]] </td></table>")
    cells.flatMap(_.rows).flatMap(_.cells).map(_.source) shouldBe Vector("1650", "[[A]]")
  }

  it should "tell why it is not laid out" in {
    def reasons(rows: String) = PageTables.read(s"{|\n$rows\n|}").map(_.notLaidOut)
    reasons("|-\n| rowspan=9999 colspan=999 | x || y\n" * 1000) shouldBe Vector(
      Some(Reason.WideTable)
    )
    reasons("| a\n|-\n| b") shouldBe Vector(None)
    val unknown = Vector(Some(Reason.UnknownCells))
    reasons("| rowspan={{Two}} | a\n|-\n| b") shouldBe unknown
    reasons("| {{Span}} | a\n|-\n| b") shouldBe unknown
    reasons("| a<td>b</td>\n|-\n| c") shouldBe Vector(None)
    // The rows that lack a cell are told one by one.
    reasons("| a || b || rowspan=2 | c\n|-\n| d\n|-\n| e") shouldBe Vector(None)
  }

  it should "be read soon with many tables, comments and calls in one cell" in {
    val times = 50_000
    val texts = Vector(
      "{|\n| b<!--c-->\n|}\n<!--d-->\n" * times,
      "<!--c-->\n" * times + "{|\n| b\n|}\n" * times,
      "{{Row}}\n" * times + "|-\n| b\n" * times
    )
    for (text, at) <- texts.zipWithIndex do
      withClue(at):
        LargeTable.worked(PageTables.read(s"{|\n| a\n$text|}")) should be <
          Duration.ofSeconds(5).toNanos
  }

  it should "tell that it has text in no cell" in {
    def hasLoose(rows: String) = PageTables.read(s"{|\n$rows\n|}").map(_.hasLooseText)
    hasLoose("|-\n{{Row|One|2}}\n|-\n| Two") shouldBe Vector(true)
    hasLoose("{{Row}}\n|-\n| Two") shouldBe Vector(true)
    hasLoose("|+ Caption\ngoes on\n|-\n\n| Two\n{{goes on}}") shouldBe Vector(false)
  }

  it should "hide everything after a comment that does not end" in {
    texts("{|\n| a\n|}\n<!-- {|\n| b\n|}") shouldBe Vector(Vector(Vector("a")))
  }

  it should "be read after a comment's beginning in a nowiki" in {
    texts("<nowiki><!--</nowiki>\n{|\n| a\n|}") shouldBe Vector(Vector(Vector("a")))
  }

  it should "tell that a cell with a + at its beginning is lost, a second caption" in {
    val tables = PageTables.read("{|\n|+ Caption\n|-\n| a\n|+100 new\n|}")
    tables.map(_.caption) shouldBe Vector(Some("Caption"))
    tables.map(_.hasLooseText) shouldBe Vector(true)
  }

  it should "not be cut inside a template" in {
    only("""{|
           || {{Example
           ||a=1||b=2
           ||-
           ||}} || 5
           || {{open || 6
           ||}""".stripMargin) shouldBe Vector(
      Vector("{{Example\n|a=1||b=2\n|-\n|}}", "5", "{{open", "6")
    )
    only("{|\n| <nowiki>}} {{ | || </nowiki> || 7\n|}") shouldBe
      Vector(Vector("<nowiki>}} {{ | || </nowiki>", "7"))
  }

  private def cell(text: String): String = only(s"{|\n| $text\n|}").flatten.mkString("#")

  "A switch" should "be the text that it gives" in {
    cell("{{#switch:Year 2|Year 1 = 10|Year 2 =20 |Year 3 =N/A}}") shouldBe "20"
    cell("{{ #Switch: Year 1 |Year 1 = '''A''' |Year 2 = B}}") shouldBe "A"
    cell("{{#switch:b|a = 1|b|c = 2|d = 3}}") shouldBe "2"
    cell("{{#switch:x|a = 1}}") shouldBe ""
    cell("{{#switch:x|a = 1|#default = 2}}") shouldBe "2"
    cell("{{#switch:x|a = 1|3}}") shouldBe "3"
    cell("{{#switch:x|a = 1|3|}}") shouldBe ""
    cell("{{#switch:a|a = https://example.org/?gid=1#gid=1}}") shouldBe
      "https://example.org/?gid=1#gid=1"
    cell("{{#switch:a|a = [[Example|one]]|b = 2}}, {{#switch:b|a = 1|b = 2}}") shouldBe
      "[[Example|one]], 2"
  }

  it should "take two numbers of one value for the same, as the wiki does" in {
    cell("{{#switch:01|1=20|#default=30}}") shouldBe "20"
    cell("{{#switch:1|1.0=20|#default=30}}") shouldBe "20"
    cell("{{#switch:100|1e2=20|#default=30}}") shouldBe "20"
    cell("{{#switch:-.5|-0.50=20|#default=30}}") shouldBe "20"
    cell("{{#switch:01|2|1|3=20|#default=30}}") shouldBe "20"
    cell("{{#switch:1|2=20|#default=30}}") shouldBe "30"
    cell("{{#switch:Year 01|Year 1=20|#default=30}}") shouldBe "30"
    cell("{{#switch:a|A=20|#default=30}}") shouldBe "30"
    cell("{{#switch:1f|1=20|#default=30}}") shouldBe "30"
    cell("{{#switch:0x1|1=20|#default=30}}") shouldBe "30"
    cell("{{#switch:9007199254740993|9007199254740992=20|#default=30}}") shouldBe "30"
  }

  it should "stand as it is where another template decides" in {
    val byTemplate = "{{#switch:{{Year}}|a = 1|b = 2}}"
    cell(byTemplate) shouldBe byTemplate
    cell("{{#switch:a|{{Year}} = 1|a = 2}}") shouldBe "{{#switch:a|{{Year}} = 1|a = 2}}"
    cell("{{#switch:a|a = {{formatnum:5}}|b = 2}}") shouldBe "{{formatnum:5}}"
    cell("{{formatnum:5}}") shouldBe "{{formatnum:5}}"
  }
