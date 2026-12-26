package ua.org.wikimedia.mediawiki4s.bots.popular.review

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId

class ReviewTableSpec extends AnyFlatSpec with Matchers:

  private def read(lines: String*) = ReviewTable.read(lines.toVector, "review.tsv")

  private def row(title: String, pageId: Long) =
    TableRow(
      Some(1),
      Some(PageId(pageId)),
      PageTitle(title),
      Some(1000),
      Some(1200),
      Some(97),
      flagged = true,
      Some("Назва"),
      None,
      Verdict.Out(Some("technical"))
    )

  "read" should "read the decisions by header, whatever the order" in {
    read(
      "leave_out\ttitle\tnotes\tpage_id\tcard_name",
      "technical\tExample_Page\tmine\t12\t"
    ) shouldBe
      Right(
        Vector(
          Decision(
            Some(PageId(12)),
            PageTitle("Example Page"),
            None,
            Verdict.Out(Some("technical"))
          )
        )
      )
  }

  it should "read a spreadsheet's export" in {
    read(
      "\uFEFFtitle\tpage_id\tleave_out\tcard_name\r",
      "",
      "# a note of the person's",
      "Example Page\t12\ttechnical\tName\r",
      "Other Page\r"
    ) shouldBe Right(
      Vector(
        Decision(
          Some(PageId(12)),
          PageTitle("Example Page"),
          Some("Name"),
          Verdict.Out(Some("technical"))
        ),
        Decision(None, PageTitle("Other Page"), None, Verdict.Open)
      )
    )
  }

  it should "refuse a header with two columns of one name, which would leave a decision unread" in {
    read("title\tleave_out\tleave_out", "A\t\ttechnical") shouldBe
      Left("review.tsv: the header has two leave_out columns")
  }

  it should "read a cell of spaces as empty" in {
    read("title\tleave_out\tcard_name", "Example Page\t  \t ") shouldBe
      Right(Vector(Decision(None, PageTitle("Example Page"), None, Verdict.Open)))
  }

  it should "read yes and no as decisions without a reason, and the flag as nobody's" in {
    val cells = Vector("yes", "No", "perhaps not readers", "not a stub")
    val lines = cells.zipWithIndex.map((cell, index) => s"Page ${index.toString}\t$cell")
    read("title\tleave_out" +: lines*).map(_.map(_.leaveOut)) shouldBe
      Right(
        Vector(Verdict.Out(None), Verdict.Keep, Verdict.Flagged, Verdict.Out(Some("not a stub")))
      )
  }

  it should "refuse a header without title or leave_out" in {
    val noTitle = read("page_id\tleave_out", "12\tx").left.toOption.get
    noTitle should include("review.tsv")
    noTitle should include("title")
    read("title\tpage_id", "Example Page\t12").left.toOption.get should include("leave_out")
  }

  it should "refuse a page_id that is not a whole number" in {
    read("title\tpage_id\tleave_out", "Example Page\tx12\t").left.toOption.get should
      include("review.tsv:2")
  }

  it should "refuse a row without a title" in {
    read("title\tpage_id\tleave_out", "\t12\tx").left.toOption.get should include("review.tsv:2")
  }

  it should "refuse two rows for one article" in {
    read(
      "title\tpage_id\tleave_out",
      "Example Page\t12\t",
      "Renamed Page\t12\tx"
    ).left.toOption.get should
      (include("review.tsv") and include("Renamed Page"))
    read("title\tleave_out", "Example Page\t", "Example_Page\tx").left.toOption.get should
      (include("review.tsv") and include("Example Page"))
  }

  "write" should "write the columns in order, all_traffic only when counted" in {
    val kept =
      TableRow(
        None,
        None,
        PageTitle("Gone\tPage"),
        None,
        None,
        None,
        false,
        None,
        Some("A\nname"),
        Verdict.Open
      )
    ReviewTable.write(Vector(row("Example Page", 12), kept), allTraffic = false) shouldBe
      "place\tpage_id\ttitle\treaders\tmobile\tflag\tsuggested_name\tcard_name\tleave_out\n" +
      "1\t12\tExample Page\t1000\t97\tperhaps not readers\tНазва\t\ttechnical\n" +
      "\t\tGone Page\t\t\t\t\tA name\t\n"
    ReviewTable
      .write(Vector(row("Example Page", 12)), allTraffic = true)
      .linesIterator
      .toVector shouldBe
      Vector(
        "place\tpage_id\ttitle\treaders\tall_traffic\tmobile\tflag\tsuggested_name\tcard_name\tleave_out",
        "1\t12\tExample Page\t1000\t1200\t97\tperhaps not readers\tНазва\t\ttechnical"
      )
  }

  it should "write every verdict as the cell it is read back from" in {
    val verdicts = Vector(
      Verdict.Open,
      Verdict.Keep,
      Verdict.Out(None),
      Verdict.Out(Some("technical")),
      Verdict.Flagged
    )
    verdicts.map(verdict => Verdict.read(verdict.cell)) shouldBe verdicts
  }

  it should "be read back as the decisions it holds" in {
    val rows = Vector(row("Example Page", 12), row("Other Page", 13).copy(cardName = Some("Інша")))
    ReviewTable.read(
      ReviewTable.write(rows, allTraffic = true).linesIterator.toVector,
      "t"
    ) shouldBe
      Right(
        Vector(
          Decision(
            Some(PageId(12)),
            PageTitle("Example Page"),
            None,
            Verdict.Out(Some("technical"))
          ),
          Decision(
            Some(PageId(13)),
            PageTitle("Other Page"),
            Some("Інша"),
            Verdict.Out(Some("technical"))
          )
        )
      )
  }
