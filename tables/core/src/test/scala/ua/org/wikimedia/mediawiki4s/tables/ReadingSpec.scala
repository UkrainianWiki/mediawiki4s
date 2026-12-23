package ua.org.wikimedia.mediawiki4s.tables

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ReadingSpec extends AnyFlatSpec with Matchers:

  private val title = Field.text("title")
  private val id = Field.optionalLong("page_id")
  private val leaveOut = Field.optionalText("leave_out").requireColumn

  private def read(lines: String*) =
    Tsv
      .records(
        lines.iterator,
        "review.tsv",
        Vector(title, id, leaveOut),
        ReadOptions(Some('#'), true)
      )
      .map(_.toVector)

  "Tsv.records" should "find columns by header, skipping a BOM, CRs, comments and blank lines" in {
    val records = read(
      "\uFEFF# note",
      "",
      "leave_out\ttitle\tpage_id\textra\r",
      "x\tExample Page\t12\t?"
    ).toOption.get
    records.map(record => (record.line, record(title), record(id), record(leaveOut))) shouldBe
      Vector((4L, Right("Example Page"), Right(Some(12L)), Right(Some("x"))))
  }

  it should "name a missing required column once, before any row" in {
    read("title\tpage_id", "Example Page\t12").left.map(_.text) shouldBe
      Left("review.tsv: the header has no leave_out column")
  }

  it should "refuse a header that names a column twice, but for empty names" in {
    read("title\tleave_out\tleave_out", "A\t\tx").left.map(_.text) shouldBe
      Left("review.tsv: the header has two leave_out columns")
    read("title\tleave_out\t\t", "A\tx\t\t").map(_.map(_(title))) shouldBe
      Right(Vector(Right("A")))
  }

  it should "read a missing optional column and a short row's cell as none" in {
    read("title\tleave_out", "Example Page").toOption.get.map(record =>
      (record(id), record(leaveOut))
    ) shouldBe Vector((Right(None), Right(None)))
  }

  it should "name the file, line and column of a cell that does not parse" in {
    read("title\tpage_id\tleave_out", "A\tx12\t").toOption.get.head(id).left.map(_.text) shouldBe
      Left("review.tsv:2: page_id x12 is not a whole number")
    read("title\tleave_out", "\tx").toOption.get.head(title).left.map(_.text) shouldBe
      Left("review.tsv:2: no title")
  }

  it should "find a header name with blanks around it" in {
    read(" title \tleave_out", "Example Page\t").toOption.get.map(_(title)) shouldBe
      Vector(Right("Example Page"))
  }

  it should "give no records for a file without a header" in {
    read("# only a comment", "").map(_.size) shouldBe Right(0)
  }

  it should "read back what Tsv wrote" in {
    final case class Row(title: String, id: Option[Long])
    val written = Tsv.text(
      Columns[Row](Column.text("title")(_.title), Column.optionalLong("page_id")(_.id)),
      Vector(Row("Example Page", Some(12)), Row("Other Page", None))
    )
    Tsv
      .records(written.linesIterator, "t.tsv", Vector(title, id), ReadOptions.Default)
      .map(_.map(record => (record(title), record(id))).toVector) shouldBe
      Right(Vector((Right("Example Page"), Right(Some(12L))), (Right("Other Page"), Right(None))))
  }

  "Field" should "read numbers and refuse what is not one" in {
    val record = Record("f", 1, Map("n" -> "-3", "d" -> "1.5", "x" -> "1e"))
    record(Field.int("n")) shouldBe Right(-3)
    record(Field.decimal("d")) shouldBe Right(BigDecimal("1.5"))
    record(Field.optionalDecimal("x")).left.map(_.text) shouldBe Left("f:1: x 1e is not a number")
  }
