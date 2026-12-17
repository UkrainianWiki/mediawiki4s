package ua.org.wikimedia.mediawiki4s.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HelpLayoutSpec extends AnyFlatSpec with Matchers:

  "HelpLayout.columns" should "wrap a long description with the continuation aligned" in {
    val text = Vector.fill(24)("word").mkString(" ") // 119 characters
    val lines = HelpLayout.columns(Vector(("--rows n", text)), 60)
    lines.size should be > 1
    lines.map(_.length).max should be <= 60
    lines.head should startWith("--rows n  word")
    all(lines.tail) should startWith(" " * 10 + "word")
    lines.flatMap(_.trim.split(" ")).filter(_.startsWith("word")) should have size 24
  }

  it should "pad the left column to the longest cell" in {
    HelpLayout.columns(Vector(("-a", "one"), ("--long", "two")), 60) shouldBe
      Vector("-a      one", "--long  two")
  }

  it should "put a left cell wider than a third of the width on its own line" in {
    val lines = HelpLayout.columns(Vector(("--a-very-long-option-name", "text"), ("-a", "one")), 30)
    lines shouldBe Vector("--a-very-long-option-name", " " * 12 + "text", "-a" + " " * 10 + "one")
  }

  "HelpLayout.section" should "title and indent the lines" in {
    HelpLayout
      .section("Options:", Vector("a", "", "b")) shouldBe Vector("Options:", "  a", "", "  b")
  }
