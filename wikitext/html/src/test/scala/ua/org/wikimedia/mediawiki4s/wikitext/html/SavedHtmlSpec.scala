package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares whole pages with MediaWiki's, whose answers `scripts/wikitext-truth.sh html` saved. */
class SavedHtmlSpec extends AnyFlatSpec with Matchers:

  for
    cases <- Vector(
      HtmlCases.saved,
      HtmlCases.footnotes,
      HtmlCases.pictures,
      HtmlCases.styles,
      HtmlCases.moduleFiles
    )
    (kind, pages) <- cases.pages.groupBy(_.page.id.takeWhile(_ != '-')).toVector.sortBy(_(0))
  do
    s"The pages $kind" should "have the HTML that MediaWiki gives them" in {
      val wrong = pages.flatMap(cases.difference)
      withClue(wrong.take(5).mkString("\n", "\n=====\n", "\n"))(wrong.size shouldBe 0)
    }
