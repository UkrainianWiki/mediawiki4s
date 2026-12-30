package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** Tables laid out with their merged cells in every place that these cover. */
class TableGridSpec extends AnyFlatSpec with Matchers:

  import TableGrid.Lack

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def grids(text: String): Vector[TableGrid] =
    Wikitext.parse(text, syntax).tables.map(_.grid)

  private def grid(rows: String): TableGrid = grids(s"{|\n$rows\n|}").head

  private def texts(grid: TableGrid): Vector[Vector[String]] =
    grid.rows.map(_.map(_.cell.text))

  "A grid" should "have the cells that cover several rows or columns" in {
    texts(grid("| a || rowspan=\"2\" | b || c\n|-\n| d || e\n|-\n| colspan=2 | f || g")) shouldBe
      Vector(Vector("a", "b", "c"), Vector("d", "b", "e"), Vector("f", "f", "g"))
    val merged = grid("| a || rowspan=2 | b\n|-\n| c")
    merged.rows.map(_.map(_.isCovered)) shouldBe Vector(Vector(false, false), Vector(false, true))
    merged.isWhole shouldBe true
    merged.rows.flatten.map(_.cell).distinct should have size 3
  }

  it should "end a row where a cell is lacking, though one from above comes later" in {
    texts(grid("| a || b || rowspan=2 | c\n|-\n| d")) shouldBe Vector(
      Vector("a", "b", "c"),
      Vector("d")
    )
  }

  it should "not be whole where a cell from above stands behind a gap" in {
    val behind = grid("| a || b || rowspan=2 | c\n|-\n| d\n|-\n| e")
    behind.isWhole -> behind.lack shouldBe (false, Some(Lack.Gap))
    texts(behind) shouldBe Vector(Vector("a", "b", "c"), Vector("d"), Vector("e"))
    grid("| a || rowspan=2 | b || c\n|-\n| d").isWhole shouldBe true
    grid("| a || b || c\n|-\n| d").isWhole shouldBe true
  }

  it should "give the lower of two cells that go on in one column, for as long as it does" in {
    val below = "\n|-\n| f\n|-\n| g || h"
    texts(grid(s"| a || rowspan=4 | b || c\n|-\n| colspan=2 rowspan=2 | d || e$below")) shouldBe
      Vector(
        Vector("a", "b", "c"),
        Vector("d", "d", "e"),
        Vector("d", "d", "f"),
        Vector("g", "b", "h")
      )
    texts(grid(s"| a || rowspan=3 | b || c\n|-\n| colspan=2 rowspan=3 | d || e$below")) shouldBe
      Vector(
        Vector("a", "b", "c"),
        Vector("d", "d", "e"),
        Vector("d", "d", "f"),
        Vector("d", "d", "g", "h")
      )
  }

  it should "place a cell that would cover another one as a browser does" in {
    // The wide cell begins in the first free column, and the next one stands behind it.
    texts(grid("| a || rowspan=2 | b || c\n|-\n| colspan=2 | d || e")) shouldBe
      Vector(Vector("a", "b", "c"), Vector("d", "d", "e"))
    texts(grid("| a || rowspan=3 | b || c\n|-\n| colspan=2 | d || e\n|-\n| f || g")) shouldBe
      Vector(Vector("a", "b", "c"), Vector("d", "d", "e"), Vector("f", "b", "g"))
  }

  it should "read the numbers as a browser does" in {
    def spans(attributes: String): (Int, Int) =
      val cell = grid(s"| $attributes | a").rows.head.head.cell
      cell.rowspan -> cell.colspan
    spans("rowspan=2 colspan='3'") shouldBe (2, 3)
    spans("ROWSPAN = \" 2 \"") shouldBe (2, 1)
    spans("rowspan=\"2px\" colspan=\"+3\"") shouldBe (2, 3)
    spans("rowspan=0 colspan=0") shouldBe (65534, 1)
    spans("rowspan=99999999999 colspan=99999999999") shouldBe (65534, 1000)
    spans("rowspan=-1 colspan=x") shouldBe (1, 1)
    spans("rowspan=\"&#50;\"") shouldBe (2, 1)
    spans("data-rowspan=2 title=\"colspan=3\"") shouldBe (1, 1)
    spans("rowspan=2 rowspan=3") shouldBe (3, 1)
  }

  it should "not be laid out where its merged cells would make it huge, and say so" in {
    val row = "|-\n| rowspan=9999 colspan=999 | x || y\n"
    val both = grids(s"{|\n${row * 1000}|}\n{|\n| a\n|}")
    both.map(_.isWhole) shouldBe Vector(false, true)
    both.map(_.lack) shouldBe Vector(Some(Lack.TooLarge), None)
    grid("|-\n| colspan=1000 | x\n" * 101).lack shouldBe Some(Lack.TooLarge)
    grid("|-\n| colspan=1000 | x\n" * 100).isWhole shouldBe true
    both.map(_.rows.map(_.size).distinct) shouldBe Vector(Vector(2), Vector(1))
    texts(grid("| rowspan=99999999999 | a\n|-\n| b")) shouldBe Vector(Vector("a"), Vector("a", "b"))
  }

  it should "not be whole where a template says how much a cell covers" in {
    grid("| rowspan={{a}} | b\n|-\n| c").isWhole shouldBe false
    grid("| class={{a}} | b\n|-\n| c").isWhole shouldBe true
    grid("| class=\"a {{b}}\" style='{{{c}}}' | b\n|-\n| c").isWhole shouldBe true
    grid("| {{a}} | b\n|-\n| c").isWhole shouldBe false
    grid("| class=\"a\" {{b}} | b\n|-\n| c").isWhole shouldBe false
    grid("| {{a}}=2 | b\n|-\n| c").isWhole shouldBe false
    grid("| {{a}} | b\n|-\n| c").lack shouldBe Some(Lack.Unknown)
  }
