package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ShownSpec extends AnyFlatSpec with Matchers:

  "A shown text" should "be as it was without a character that acts on the terminal" in {
    val text = "Приклад 例 \uD83D\uDE00 \\ ”quoted”\n  the second line\n"
    Shown.lines(text) shouldBe text
    Shown.line("Приклад 例 \\") shouldBe "Приклад 例 \\"
  }

  it should "have control, format, private-use and lone surrogate characters escaped" in {
    Shown.lines("a\u001b[2J\u202eb\r\tc\u2028\ue000\ud800") shouldBe
      "a\\u001b[2J\\u202eb\\u000d\\u0009c\\u2028\\ue000\\ud800"
    // A supplementary one, a tag, as its two units.
    Shown.lines("\udb40\udc41") shouldBe "\\udb40\\udc41"
  }

  it should "have its line breaks escaped too as a part of a line" in {
    Shown.line("a\nb") shouldBe "a\\u000ab"
  }
