package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{ListKind, WikiList, WikiSyntax, Wikitext}

/** What code outside the library can do with a page's lists. */
class ReadListsSpec extends AnyFlatSpec with Matchers:

  "A caller" should "get what the README says" in {
    val page = Wikitext.parse(
      """* [[Kyiv]]
        |** [[Podil]]
        |* [[Lviv]]
        |
        |; Area : 839 km²
        |; Founded : 482""".stripMargin,
      WikiSyntax.wikimedia(TitleCodec(Vector.empty))
    )
    val cities: WikiList = page.lists.head
    cities.kind shouldBe ListKind.Bullets
    cities.items.map(_.words) shouldBe Vector("Kyiv", "Lviv")
    cities.items.head.lists.flatMap(_.items).map(_.text) shouldBe Vector("[[Podil]]")
    page.lists.exists(_.isHtml) shouldBe false
    page.lists(1).items.map(item => item.isTerm -> item.words) shouldBe
      Vector(true -> "Area", false -> "839 km²", true -> "Founded", false -> "482")
  }
