package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The apostrophes that mean bold and italic in a line, as MediaWiki reads them. */
class QuotesSpec extends AnyFlatSpec with Matchers:

  /** Each mark with what it is, and its place. */
  private def marks(line: String): Vector[(String, Int, Int)] =
    Quotes
      .marksOf(line)
      .map(mark =>
        (
          (if mark.isBold then "b" else "") + (if mark.isItalic then "i" else ""),
          mark.start,
          mark.end
        )
      )

  "A mark" should "be of two, three or five apostrophes" in {
    marks("''a'' '''b''' '''''c'''''") shouldBe Vector(
      ("i", 0, 2),
      ("i", 3, 5),
      ("b", 6, 9),
      ("b", 10, 13),
      ("bi", 14, 19),
      ("bi", 20, 25)
    )
    marks("a 'b' c") shouldBe empty
  }

  it should "leave the first apostrophes as text when there are more" in {
    marks("''''a''''") shouldBe Vector(("b", 1, 4), ("b", 6, 9))
    marks("''''''''a") shouldBe Vector(("bi", 3, 8))
  }

  "A bold mark" should "be an apostrophe and an italic one where both are uneven" in {
    marks("l'''a''") shouldBe Vector(("i", 2, 4), ("i", 5, 7))
    marks("'''a b'''c''d '''e") shouldBe
      Vector(("b", 0, 3), ("i", 7, 9), ("i", 10, 12), ("b", 14, 17))
    marks("'''a bb'''c''d '''e").head shouldBe ("i", 1, 3)
  }

  it should "not be one behind a node, which is no word of one letter" in {
    marks(s"'''a ${Siblings.Marker}'''c''d '''e").head shouldBe ("i", 1, 3)
  }
