package ua.org.wikimedia.mediawiki4s.tables

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

class ColumnsSpec extends AnyFlatSpec with Matchers:

  private final case class Row(n: Long, title: String, share: Option[Int])

  "Column" should "give typed cells, numbers right-aligned" in {
    val columns = Columns[Row](
      Column.long("n")(_.n),
      Column.text("title")(_.title),
      Column.optionalInt("share")(_.share)
    )
    columns.headers shouldBe Vector("n", "title", "share")
    columns.columns.map(_.align) shouldBe Vector(Align.Right, Align.Left, Align.Right)
    columns.columns.map(_.cell(Row(5, "A", None))) shouldBe
      Vector(Cell.Whole(5), Cell.Text("A"), Cell.Empty)
  }

  it should "keep a markup column's wikitext beside its plain form" in {
    val link = Column.markup[Row]("gallery", row => Cell.Whole(row.n))(row => s"[[G|${row.n}]]")
    link.cell(Row(3, "A", None)) shouldBe Cell.Whole(3)
    link.markup.map(_(Row(3, "A", None))) shouldBe Some("[[G|3]]")
    Column.text[Row]("t")(_.title).markup shouldBe None
  }

  "Columns" should "refuse two columns with one header" in {
    val error = intercept[IllegalArgumentException](
      Columns[Row](Column.text("t")(_.title), Column.long("t")(_.n))
    )
    error.getMessage should include("t")
  }

  "Plain" should "write each cell's text" in {
    Plain.text(Cell.Decimal(BigDecimal("1E+3"))) shouldBe "1000"
    Plain.text(
      Cell.PageLink(Namespace.Main, PageTitle("Example Page"), Some(Cell.Whole(12)))
    ) shouldBe "12"
    Plain.text(
      Cell.PageLink(Namespace.Main, PageTitle("Example Page"), None)
    ) shouldBe "Example Page"
    Plain.oneLine("a\tb\r\nc") shouldBe "a b  c"
  }
