package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** Compares whole pages with MediaWiki's, whose answers `scripts/wikitext-truth.sh html` saved. */
class SavedHtmlSpec extends AnyFlatSpec with Matchers:

  /** Where ours is meant to be otherwise. */
  private val otherwise = Map(
    // MediaWiki gives a link the place of the last link that stands in its titles.
    "counter-29" -> HtmlCases.maps,
    // MediaWiki leaves what it has put in for its own later steps in an indicator: the names of
    // headings, their links for editing and the place of a contents box.
    "text-31" -> HtmlCases.indicators,
    "text-32" -> HtmlCases.indicators,
    "text-34" -> HtmlCases.indicators,
    // A width above a thousand million is taken as so many; MediaWiki has one of 64 bits.
    "imagemap-342" -> HtmlCases.imageMaps,
    "imagemap-345" -> HtmlCases.imageMaps,
    // MediaWiki leaves the mark of a tag in an attribute, with the number of its own count.
    "poem-49" -> HtmlCases.poems,
    // The tag is not supported.
    "block-20" -> HtmlCases.extracts
  )

  for
    (of, cases) <- Vector(
      "" -> HtmlCases.saved,
      "" -> HtmlCases.footnotes,
      "" -> HtmlCases.groupLabels,
      "" -> HtmlCases.pictures,
      "" -> HtmlCases.styles,
      "" -> HtmlCases.moduleFiles,
      "" -> HtmlCases.fileAddresses,
      " that ask for styles" -> HtmlCases.moduleStyles,
      " read by modules" -> HtmlCases.moduleNowiki,
      " of silent functions" -> HtmlCases.silent,
      " of indicators" -> HtmlCases.indicators,
      " of maps" -> HtmlCases.maps,
      " of maps" -> HtmlCases.englishMaps,
      " of tables" -> HtmlCases.tables,
      " of lists" -> HtmlCases.lists,
      " of grouped maps" -> HtmlCases.groupedMaps,
      " of maps without groups" -> HtmlCases.ungroupedMaps,
      " of image maps" -> HtmlCases.imageMaps,
      " of poems" -> HtmlCases.poems,
      " to pages of disambiguation" -> HtmlCases.disambiguation,
      " of extracts" -> HtmlCases.extracts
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

  /** Links to special pages that the wiki does not list, which MediaWiki shows as missing ones. */
  private val NotListed = Set("special-9", "special-10")

  "Links to special pages" should "have the names that the wiki has for them" in {
    val cases = HtmlCases.specialPages
    val (unlisted, listed) = cases.pages.partition(one => NotListed(one.page.id))
    val wrong = listed.flatMap(cases.difference)
    withClue(wrong.take(5).mkString("\n", "\n=====\n", "\n"))(wrong.size shouldBe 0)
    listed.flatMap(problemsOf) shouldBe empty
    unlisted.flatMap(cases.difference).size shouldBe NotListed.size
    unlisted.flatMap(problemsOf) shouldBe
      Vector("Nosuch page/A", "Nosuch page").map(Kind.SpecialPage(_))
  }

  private def problemsOf(one: HtmlCase): Vector[Kind] =
    HtmlCases.specialPages.ours(one.page, one.hasMagicLinks).problems.map(_.kind)
