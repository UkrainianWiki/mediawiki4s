package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.concurrent.TimeLimits
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.SpanSugar.*

class PoemSpec extends AnyFlatSpec with Matchers with TimeLimits:

  "The lines of a poem" should "end at a newline alone" in {
    Poem.lines("a\r:b\u0085:c\u2028:d", "|") shouldBe "a\r:b\u0085:c\u2028:d"
  }

  it should "have a break but at the ends and after a rule" in {
    Poem.lines("\na\n----\nb\n\n", "|") shouldBe "a|\n----\nb|\n"
  }

  it should "stand as far in as they have colons" in {
    Poem.lines("::a", "|") shouldBe
      "<span class=\"mw-poem-indented\" style=\"display: inline-block; " +
      "margin-inline-start: 2em;\">a</span>"
  }

  it should "be read in linear time" in {
    for one <- Vector("\n", ":", " ", ":a\n", "----\n") do
      failAfter(5.seconds)(Poem.lines(one * 100_000, "|").length should be > 0)
  }
