package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The table of what a style sheet may have. */
class ValueGrammarSpec extends AnyFlatSpec with Matchers:

  "The table" should "call only types that it defines or that the matcher knows" in {
    val called = CssGrammar.all.flatMap(CssGrammar.called).toSet
    called.filterNot(name => CssGrammar.types.contains(name) || CssTypes.isKnown(name)) shouldBe
      empty
  }

  it should "have the properties of MediaWiki 1.47" in {
    CssGrammar.propertyNames should have length 386
  }

  "A value" should "be taken or refused as its property says" in {
    val values = CssValues((_, _) => false)
    def isTaken(property: String, value: String): Boolean =
      CssTree.parts(value).exists(values.of(property, _).isDefined)
    isTaken("margin", "0 auto") shouldBe true
    isTaken("margin", "0 auto 0 auto 0") shouldBe false
    isTaken("color", "#fff") shouldBe true
    isTaken("color", "#ffff1") shouldBe false
    isTaken("color", "inherit") shouldBe true
    isTaken("color", "inherit inherit") shouldBe false
    isTaken("background", "url(https://example.org/a.png)") shouldBe false
    isTaken("behavior", "none") shouldBe false
  }
