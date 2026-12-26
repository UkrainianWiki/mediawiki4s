package ua.org.wikimedia.mediawiki4s.wikitext.suites

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Differences.Piece

class DifferencesSpec extends AnyFlatSpec with Matchers:

  /** Links to the pages `targets`, one letter each; `?` for one that is not told. */
  private def links(targets: String): Pieces =
    Map("links" -> targets.toVector.map: target =>
      Piece("target", Option.when(target != '?')(target.toString)))

  private def number(suite: String, parser: String): Int =
    Differences.of(links(suite), links(parser)).getOrElse("links", 0)

  behavior of "Differences.of"

  it should "find none where all pieces agree, in their order" in {
    Differences.of(links("abc"), links("abc")) shouldBe empty
    Differences.of(links(""), Map.empty) shouldBe empty
  }

  it should "count the pieces that only one of the two has" in {
    number("abc", "ac") shouldBe 1
    number("ac", "abcd") shouldBe 2
    number("abc", "adc") shouldBe 2
    number("ab", "ba") shouldBe 2
    number("", "abc") shouldBe 3
  }

  it should "count one difference more for each further one" in {
    number("abcdef", "abdef") shouldBe 1
    number("abcdef", "abde") shouldBe 2
  }

  it should "take any text for one that the suite does not tell" in {
    number("a?c", "abc") shouldBe 0
    number("a?c", "ac") shouldBe 1
  }

  it should "tell pieces of other roles apart" in {
    Differences.of(
      Map("links" -> Vector(Piece("target", "a"))),
      Map("links" -> Vector(Piece("label", "a")))
    ) shouldBe Map("links" -> 2)
  }

  it should "tell each kind that differs" in {
    Differences.of(links("a"), Map("tags" -> Vector(Piece("tag", "ref")))) shouldBe
      Map("links" -> 1, "tags" -> 1)
  }

  behavior of "Differences.written"

  it should "write the kinds in the order of their names" in {
    Differences.written(Map("tags" -> 2, "links" -> 1)) shouldBe "links:1 tags:2"
  }
