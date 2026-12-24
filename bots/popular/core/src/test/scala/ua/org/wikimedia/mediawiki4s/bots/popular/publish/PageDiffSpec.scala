package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class PageDiffSpec extends AnyFlatSpec with Matchers:

  private def page(lines: String*) = lines.map(_ + "\n").mkString

  "lines" should "cut the common start and end to two lines of context" in {
    PageDiff.lines(
      Some(page("a", "b", "c", "old", "d", "e", "f")),
      page("a", "b", "c", "new", "newer", "d", "e", "f")
    ) shouldBe Vector("  b", "  c", "- old", "+ new", "+ newer", "  d", "  e")
  }

  it should "give the removed lines first, then the added ones" in {
    PageDiff.lines(Some(page("a", "x", "y", "b")), page("a", "z", "b")) shouldBe
      Vector("  a", "- x", "- y", "+ z", "  b")
  }

  it should "not count a line twice when the start and the end overlap" in {
    PageDiff.lines(Some(page("a", "a")), page("a", "a", "a")) shouldBe
      Vector("  a", "  a", "+ a")
    PageDiff.lines(Some(page("a", "a", "a")), page("a", "a")) shouldBe
      Vector("  a", "  a", "- a")
  }

  it should "give a new page as added lines only" in {
    PageDiff.lines(None, page("a", "", "b")) shouldBe Vector("+ a", "+ ", "+ b")
  }

  it should "give nothing for equal texts" in {
    PageDiff.lines(Some(page("a", "b")), page("a", "b")) shouldBe Vector.empty
  }
