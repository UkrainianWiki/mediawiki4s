package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class AnyOfSpec extends AnyFlatSpec with Matchers:

  private def found(text: String, words: String*): Vector[String] =
    AnyOf(words.toVector).r.findAllIn(text).toVector

  "Any of words" should "be found in the order in which they are given" in {
    found("ab!!!", "!!", "!", "a") shouldBe Vector("a", "!!", "!")
  }

  it should "be found when a word begins with what means something in a pattern" in {
    found("^a]b-c\\d&&[", "^", "]", "-", "\\", "&&", "[") shouldBe
      Vector("^", "]", "-", "\\", "&&", "[")
  }

  it should "be found when a word begins with a character of two halves" in {
    found("a\uD83D\uDE00\uD83D\uDE01", "\uD83D\uDE00") shouldBe Vector("\uD83D\uDE00")
  }

  it should "be nothing for no words" in {
    found("a") shouldBe empty
    AnyOf.startOf(Vector.empty).r.findAllIn("a").toVector shouldBe empty
  }
