package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares whole pages with MediaWiki's, whose answers `scripts/wikitext-truth.sh html` saved. */
class SavedHtmlSpec extends AnyFlatSpec with Matchers:

  /** Where ours is meant to be otherwise. */
  private val otherwise = Map(
    // MediaWiki gives a link the place of the last link that stands in its titles.
    "counter-29" -> HtmlCases.maps
  )

  for
    (of, cases) <- Vector(
      "" -> HtmlCases.saved,
      "" -> HtmlCases.footnotes,
      "" -> HtmlCases.pictures,
      "" -> HtmlCases.styles,
      "" -> HtmlCases.moduleFiles,
      " of maps" -> HtmlCases.maps,
      " of maps" -> HtmlCases.englishMaps
    )
    (kind, pages) <- cases.pages.groupBy(_.page.id.takeWhile(_ != '-')).toVector.sortBy(_(0))
  do
    s"The pages $kind$of" should "have the HTML that MediaWiki gives them" in {
      val compared = pages.filterNot(one => otherwise.get(one.page.id).contains(cases))
      val wrong = compared.flatMap(cases.difference)
      withClue(wrong.take(5).mkString("\n", "\n=====\n", "\n"))(wrong.size shouldBe 0)
    }

  "A page that is meant to be otherwise" should "be so" in {
    for (id, cases) <- otherwise do
      cases.pages.filter(_.page.id == id).flatMap(cases.difference) should have size 1
  }
