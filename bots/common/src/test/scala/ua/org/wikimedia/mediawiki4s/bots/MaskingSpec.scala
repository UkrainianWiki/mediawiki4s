package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class MaskingSpec extends AnyFlatSpec with Matchers:

  private val text = "aaaa 1 Example Street bbbb"
  private val block = "████████████████"

  "Masking" should "hide the spans and keep some context" in {
    Masking.mask(text, Seq(Span(5, 21)), context = 5) shouldBe s"aaaa $block bbbb"
    Masking.mask(text, Seq(Span(5, 21)), context = 4) shouldBe s"…aaa $block bbb…"
    Masking.mask(text, Seq(Span(5, 21)), context = 2) shouldBe s"…a $block b…"
  }

  it should "merge overlapping spans" in {
    Masking.mask("abcdef", Seq(Span(0, 3), Span(2, 5)), context = 5) shouldBe "█████f"
  }

  it should "show a cut between distant spans" in {
    Masking.mask("0123456789012345", Seq(Span(0, 1), Span(15, 16)), context = 2) shouldBe "█12…34█"
  }
