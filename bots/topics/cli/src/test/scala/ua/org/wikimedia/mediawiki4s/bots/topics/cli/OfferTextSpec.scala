package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class OfferTextSpec extends AnyFlatSpec with Matchers:

  private val before = Vector("only 1 of 20 is judged: the numbers say little", "in marks.tsv:")

  "An offered line" should "stand below what is said before it" in {
    val mark = Mark.Lock(CategoryName("Light"), "made up")
    OfferText.line(mark, before) shouldBe before :+ "lock\tCategory:Light\tmade up"
  }

  it should "be withheld alone for a character of a category that is not seen" in {
    val mark = Mark.Lock(CategoryName("Li\u200bght"), "made\u200b up")
    OfferText.line(mark, before) shouldBe before :+
      ("the line is not printed: a category in it has a character that is not seen, shown here as " +
        "\\u200b, so a copy of the line would name another category; write it by hand")
  }

  it should "say that only the reason would be another one" in {
    val mark = Mark.Lock(CategoryName("Light"), "was Li\u200bght")
    OfferText.line(mark, before) shouldBe before :+
      ("the line is not printed: its reason has a character that is not seen, shown here as " +
        "\\u200b, so a copy of the line would have another reason; write it by hand")
  }
