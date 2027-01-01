package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{HtmlTag, Span, WikiSyntax, Wikitext}

/** What code outside the library can do with a page's tags of HTML. */
class ReadTagsSpec extends AnyFlatSpec with Matchers:

  "A caller" should "get what stands between a tag and its end" in {
    val page = Wikitext.parse(
      "Built <span class=\"year\">1650</span>,<br>burnt <span class=\"year\">1711</span>.",
      WikiSyntax.wikimedia(TitleCodec(Vector.empty))
    )
    def inside(tag: HtmlTag): Option[String] =
      tag.end.map(end => page.text(Span(tag.span.end, end.span.start)))
    val years = page.tags.filter(_.attributes.get("class").contains("year"))
    years.flatMap(inside) shouldBe Vector("1650", "1711")
    page.tags.map(_.name) shouldBe Vector("span", "span", "br", "span", "span")
  }

  it should "get the attributes in the order of the tag" in {
    val page = Wikitext.parse(
      "<td id=a class=b f=c e=d dir=e lang=f id=g>",
      WikiSyntax.wikimedia(TitleCodec(Vector.empty))
    )
    page.tags.head.attributes.toVector shouldBe
      Vector("id" -> "g", "class" -> "b", "f" -> "c", "e" -> "d", "dir" -> "e", "lang" -> "f")
  }
