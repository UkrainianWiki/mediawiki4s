package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SheetsCsvSpec extends AnyFlatSpec with Matchers:

  private val text =
    CardText.forWiki("uk.wikipedia", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))

  private def lines(rows: Vector[CardRow], minimums: Vector[Double]) =
    SheetsCsv.render(rows, text, 600, minimums).split("\r\n").toVector

  "render" should "give each bar a width in Google Sheets Sync's form" in {
    lines(Vector(CardRow(1, "Україна", 1000), CardRow(2, "Київ", 500)), Vector(0, 0)) shouldBe
      Vector("rank,name,views,bar", "1,Україна,1\u00a0000,600w", "2,Київ,500,300w")
  }

  it should "keep a bar as long as its text" in {
    lines(Vector(CardRow(1, "a", 1000), CardRow(2, "b", 1)), Vector(0, 250.4))(2) should
      endWith(",250w")
  }

  it should "quote a name with a comma or a quotation mark" in {
    lines(Vector(CardRow(1, "Say \"hi\", world", 7)), Vector(0))(1) shouldBe
      "1,\"Say \"\"hi\"\", world\",7,600w"
  }

  it should "end every line with CRLF" in {
    SheetsCsv.render(Vector(CardRow(1, "a", 1)), text, 600, Vector(0)) should endWith("600w\r\n")
  }
