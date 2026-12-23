package ua.org.wikimedia.mediawiki4s.tables

import java.io.StringWriter

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TextTableSpec extends AnyFlatSpec with Matchers:

  private final case class Ranked(rank: Int, readers: Long, mobile: String, title: String)

  private val columns = Columns[Ranked](
    Column.int("#")(_.rank),
    Column.long("readers")(_.readers),
    Column.text("mobile")(_.mobile),
    Column.text("article")(_.title)
  )

  "TextTable" should "align numbers right and texts left under a rule" in {
    TextTable(None).text(
      columns,
      Vector(Ranked(1, 100, "70%", "One"), Ranked(2, 45, "0% ?", "Two"))
    ) shouldBe
      """#  readers  mobile  article
        |-  -------  ------  -------
        |1      100  70%     One
        |2       45  0% ?    Two
        |""".stripMargin
  }

  it should "write a header with a line break on one line" in {
    TextTable(None).text(Columns[String](Column.text("h\nx")(identity)), Vector("a")) shouldBe
      "h x\n---\na\n"
  }

  it should "write the header and the rule for no rows" in {
    TextTable(None).text(columns, Vector.empty) shouldBe
      "#  readers  mobile  article\n-  -------  ------  -------\n"
  }

  it should "cut cells to the width and count each row once its line is out" in {
    val out = StringWriter()
    val seen = mutable.ArrayBuffer.empty[Int]
    val sink = TextTable(Some(20)).sink(columns, out, () => seen += out.toString.count(_ == '\n'))
    sink.emit(Ranked(1, 100, "70%", "A title longer than the room"))
    seen shouldBe empty
    sink.finish()
    seen shouldBe Vector(3)
    out.toString.linesIterator.forall(line => line.codePointCount(0, line.length) <= 20) shouldBe
      true
    out.toString should include(TextTable.Cut)
  }

  it should "write the rows after the sample as they come, in its widths" in {
    val rows = (1 to TextTable.SampleRows + 1).map(n => Ranked(n, 1, "", "A"))
    val lines = TextTable(None).text(columns, rows :+ Ranked(0, 1, "", "Longer")).linesIterator
    lines.toVector.last shouldBe "  0        1          Longer"
  }

  "TextTable.fitted" should "keep narrow columns and share the rest" in {
    TextTable.fitted(Vector(6, 2, 55), 36) shouldBe Vector(6, 2, 28)
    TextTable.fitted(Vector(3, 4), 10) shouldBe Vector(3, 4)
    TextTable.fitted(Vector(30, 30), 20) shouldBe Vector(10, 10)
    TextTable.fitted(Vector(5, 5, 5), 1) shouldBe Vector(1, 1, 1)
  }

  "TextTable.cut" should "cut by code points" in {
    TextTable.cut("abcdef", 4) shouldBe "abc…"
    TextTable.cut("abc", 3) shouldBe "abc"
    TextTable.cut("a\uD83D\uDE00bc", 3) shouldBe "a\uD83D\uDE00…"
  }
