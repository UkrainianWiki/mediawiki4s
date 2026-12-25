package ua.org.wikimedia.mediawiki4s.bots.ui

import org.scalatest.EitherValues.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class PercentTextSpec extends AnyFlatSpec with Matchers:

  "PercentText.decoded" should "read %XX as UTF-8 bytes, in either case of the digits" in {
    PercentText.decoded("a%2Fb%c3%A9").value shouldBe "a/bé"
  }

  it should "leave a plus and unescaped text as they are" in {
    PercentText.decoded("c+d é").value shouldBe "c+d é"
    PercentText.decoded("").value shouldBe ""
  }

  it should "refuse a malformed escape" in {
    for text <- Vector("%E", "%", "%G1", "%1G") do
      PercentText.decoded(text).left.value shouldBe "has a malformed % escape"
  }

  it should "refuse bytes that are not UTF-8" in {
    for text <- Vector("%FF", "%C3", "%C0%AF") do
      PercentText.decoded(text).left.value shouldBe "is not UTF-8 text"
  }
