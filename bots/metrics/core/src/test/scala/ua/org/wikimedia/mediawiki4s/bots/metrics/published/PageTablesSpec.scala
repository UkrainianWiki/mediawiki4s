package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import org.scalatest.concurrent.TimeLimits
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}

class PageTablesSpec extends AnyFlatSpec with Matchers with TimeLimits:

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
  }

  it should "end a row where a cell is lacking, though one from above comes later" in {
    only("""{|
           || a || b || rowspan=2 | c
           ||-
           || d
           ||}""".stripMargin) shouldBe Vector(Vector("a", "b", "c"), Vector("d"))
  }

  it should "leave out a table whose spans would make it huge" in {
    val row = "|-\n| rowspan=9999 colspan=999 | x\n"
    texts(s"{|\n${row * 1000}|}\n{|\n| a\n|}") shouldBe Vector(Vector(Vector("a")))
    only("{|\n| rowspan=99999999999 | a\n|-\n| b\n|}") shouldBe Vector(
      Vector("a"),
      Vector("a", "b")
    )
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

  it should "be read soon, whatever is opened and never closed" in {
    val many = 300_000
    for part <- Vector("<!--", "{{", "[[", "<nowiki>", "{|\n", "=", "|") do
      withClue(part)(failAfter(Span(20, Seconds))(PageTables.read(part * many + "x")))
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

  it should "stand as it is where another template decides" in {
    val byTemplate = "{{#switch:{{Year}}|a = 1|b = 2}}"
    cell(byTemplate) shouldBe byTemplate
    cell("{{#switch:a|{{Year}} = 1|a = 2}}") shouldBe "{{#switch:a|{{Year}} = 1|a = 2}}"
    cell("{{#switch:a|a = {{formatnum:5}}|b = 2}}") shouldBe "{{formatnum:5}}"
    cell("{{formatnum:5}}") shouldBe "{{formatnum:5}}"
  }
