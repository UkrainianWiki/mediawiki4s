package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Where the addresses of links to the web end. */
class AddressRulesSpec extends AnyFlatSpec with Matchers:

  private def bare(written: String): String =
    written.substring(0, AddressRules.freeEnd(written))

  "A bare address" should "end before what ends a sentence" in {
    bare("https://example.org/b.") shouldBe "https://example.org/b"
    bare("https://example.org/a:b;c,") shouldBe "https://example.org/a:b;c"
    bare("https://example.org/b\\,") shouldBe "https://example.org/b"
    bare("https://example.org/a)") shouldBe "https://example.org/a"
    bare("https://example.org/a_(b)") shouldBe "https://example.org/a_(b)"
  }

  it should "end before the code of an angle or a blank, and keep another one" in {
    bare("https://example.org/a&lt;b") shouldBe "https://example.org/a"
    bare("https://example.org&nbsp;b") shouldBe "https://example.org"
    bare("https://example.org/a&amp;") shouldBe "https://example.org/a&amp;"
    bare("https://example.org/a&amp;b") shouldBe "https://example.org/a&amp;b"
  }

  "An address in brackets" should "end before the code of an angle only" in {
    AddressRules.bracketEnd("https://example.org/a&lt;b") shouldBe 21
    AddressRules.bracketEnd("https://example.org/a.") shouldBe 22
  }

  "A link" should "have its address without what none may have" in {
    AddressRules.clean("https://example.org/a|b&amp;c") shouldBe "https://example.org/a%7Cb&c"
  }
