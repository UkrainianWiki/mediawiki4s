package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{WebLink, WikiSyntax, Wikitext}

/** What code outside the library can do with a page's links to the web. */
class ReadWebLinksSpec extends AnyFlatSpec with Matchers:

  "A caller" should "get what the README says" in {
    val page = Wikitext.parse(
      "See [https://example.org/a the ''report''] and {{cite web|url=https://example.org/b}}.",
      WikiSyntax.wikimedia(TitleCodec(Vector.empty))
    )
    val report: WebLink = page.webLinks.head
    report.target shouldBe "https://example.org/a"
    report.words shouldBe Some("the report")
    report.label.map(page.text) shouldBe Some("the ''report''")
    page.webLinks.filter(_.isBare).map(_.target) shouldBe Vector("https://example.org/b")
  }
