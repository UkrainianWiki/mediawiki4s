package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

/** What code outside the library can do with a page's bold and italic texts. */
class ReadEmphasisSpec extends AnyFlatSpec with Matchers:

  "A caller" should "find the name of what an article is about" in {
    val page = Wikitext.parse(
      "{{Card|name=Old mill}}\nThe '''Old mill''' (''Vodianyi mlyn'') is a '''mill'''.",
      WikiSyntax.wikimedia(TitleCodec(Vector.empty))
    )
    page.emphasis.find(_.isBold).map(it => page.text(it.content)) shouldBe Some("Old mill")
  }
