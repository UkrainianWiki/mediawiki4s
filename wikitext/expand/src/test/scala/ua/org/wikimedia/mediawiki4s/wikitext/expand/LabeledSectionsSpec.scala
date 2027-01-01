package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What the functions of LabeledSectionTransclusion tell beside their text, which
  * `SavedExpansionsSpec` holds against MediaWiki's.
  */
class LabeledSectionsSpec extends AnyFlatSpec with Matchers:
  import LabeledSectionsSpec.*

  "A page that gives a part of it" should "be one of the templates of the page" in {
    for call <- Vector(
        "{{#lst:Твір|а}}",
        "{{#lst:Твір}}",
        "{{#lstx:Твір|а}}",
        "{{#lst:Твір|ні}}",
        "{{#lsth:Твір|Один}}",
        "{{#lsth:Твір|ні}}"
      )
    do
      withClue(call):
        val page = expand(call)
        page.used.pages.keySet shouldBe Set(PageTitle("Твір"))
        page.problems shouldBe empty
  }

  it should "be so with the redirect that leads to it" in {
    expand("{{#lst:Звідти|а}}").used.pages.keySet shouldBe
      Set(PageTitle("Звідти"), PageTitle("Твір"))
  }

  "A page that is not there" should "be one of the missing ones" in {
    for call <- Vector("{{#lst:Немає|а}}", "{{#lstx:Немає|а}}", "{{#lsth:Немає|а}}") do
      withClue(call):
        val page = expand(call)
        page.text shouldBe "[[Немає]]"
        page.used.missing shouldBe Set(PageTitle("Немає"))
  }

  "A name that is no page's" should "be asked of nobody" in {
    for call <- Vector("{{#lst:|а}}", "{{#lst:de:Твір|а}}", "{{#lst:#місце|а}}", "{{#lsth:#місце}}")
    do
      withClue(call):
        val page = expand(call)
        page.used.pages shouldBe empty
        page.used.missing shouldBe empty
        page.problems shouldBe empty
  }

  "A part of a page" should "be put in when the page is saved" in {
    val saved = Expander(wiki.site, pages).expansionOf(
      Page,
      "{{subst:#lst:Твір|а}} {{#lst:Твір|а}}",
      wiki.at,
      None,
      Purpose.Saving
    )
    saved.text shouldBe "перша {{#lst:Твір|а}}"
  }

  "A wiki without the extension" should "leave its calls as they are" in {
    val page = Expander(Answers.saved.site, pages).expand(Page, "{{#lst:Твір|а}}", wiki.at)
    page.text shouldBe "{{#lst:Твір|а}}"
  }

object LabeledSectionsSpec:

  private val wiki = Answers.savedSections
  private val Page = PageTitle("Приклад")

  private val pages = PageSource.of(
    Map(
      PageTitle("Твір") -> "a<section begin=а/>перша<section end=а/>b",
      PageTitle("Звідти") -> "#REDIRECT [[Твір]]"
    )
  )

  private def expand(text: String): Expansion =
    Expander(wiki.site, pages).expand(Page, text, wiki.at)
