package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

class CharacterReferencesSpec extends AnyFlatSpec with Matchers:

  import CharacterReferences.{decoded, decodedInTarget}

  "CharacterReferences" should "read numbers and names" in {
    decoded("caf&eacute; &#58;&#x3a;&#X3A; &amp;amp; &NotEqualTilde;") shouldBe
      "café ::: &amp; \u2242\u0338"
  }

  it should "leave what is no character's name, and what has no ; after it" in {
    Vector("&nosuch;", "&amp", "&#58", "& amp;", "a & b", "100%", "%20").foreach: text =>
      withClue(text)(decoded(text) shouldBe text)
  }

  it should "give U+FFFD for a number that no character has" in {
    Vector("&#0;", "&#xD800;", "&#xFFFE;", "&#65535;", "&#x110000;", "&#99999999999999999999;")
      .foreach: text =>
        withClue(text)(decoded(text) shouldBe "\ufffd")
  }

  it should "read %XX too in the target of a link, before the others" in {
    decodedInTarget("caf%C3%A9%20a&#58;b%26%2358%3Bc") shouldBe "café a:b:c"
    decodedInTarget("100% %2") shouldBe "100% %2"
  }

  "A document" should "give the target of a link as the wiki reads it" in {
    val page = Wikitext.parse(
      "[[User&#58;Example%20User<!-- x -->/a#b|text]] [[:Example_article]] [[{{a}}%20b]]",
      WikiSyntax.wikimedia(TitleCodec(Vector.empty))
    )
    page.links.map(page.target) shouldBe
      Vector("User:Example User/a#b", ":Example_article", "{{a}} b")
  }
