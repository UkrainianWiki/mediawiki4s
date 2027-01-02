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
    // MediaWiki leaves its own marks for formulas in attributes, in the names of headings, in
    // indicators and in an error about a tag in a formula.
    "place-10" -> HtmlCases.formulas,
    "place-17" -> HtmlCases.formulas,
    "place-19" -> HtmlCases.formulas,
    "place-36" -> HtmlCases.formulas,
    "place-37" -> HtmlCases.formulas,
    "call-14" -> HtmlCases.formulas,
    "call-15" -> HtmlCases.formulas,
    "call-16" -> HtmlCases.formulas,
    "heading-1" -> HtmlCases.formulas,
    "heading-2" -> HtmlCases.formulas,
    "heading-3" -> HtmlCases.formulas,
    "heading-4" -> HtmlCases.formulas,
    "heading-5" -> HtmlCases.formulas,
    "heading-6" -> HtmlCases.formulas,
    "heading-7" -> HtmlCases.formulas,
    "heading-8" -> HtmlCases.formulas,
    "heading-9" -> HtmlCases.formulas,
    "error-15" -> HtmlCases.formulas,
    // An unknown mode is the usual one, which the wiki of the answers has otherwise than Wikimedia.
    "attribute-28" -> HtmlCases.formulas,
    // It shows nothing at all for a formula when one of the things that its signs stand for is
    // not there.
    "links-missing-part" -> HtmlCases.formulaLinks,
    "links-missing-part-block" -> HtmlCases.formulaLinks,
    "links-missing-part-unused" -> HtmlCases.formulaLinks,
    // Its marks stand in the names of headings and in a title.
    "links-heading" -> HtmlCases.formulaLinks,
    "links-title" -> HtmlCases.formulaLinks,
    // MediaWiki leaves the mark of a tag in an attribute, with the number of its own count.
    "poem-49" -> HtmlCases.poems,
    // It leaves its marks for the ends of lines in the error about a formula of several lines.
    "poem-math-6" -> HtmlCases.poemsWithFormulas,
    "poem-math-7" -> HtmlCases.poemsWithFormulas,
    // The mark of a tag in an attribute, and that of a code in another one, which `#tag` put there.
    "call-19" -> HtmlCases.highlight,
    "call-22" -> HtmlCases.highlight,
    // A code in a known language has no colours here, nor what Pygments puts around them.
    "block-20" -> HtmlCases.extracts,
    // A tag that asks for the header of a work is left as it is written.
    "range-10" -> HtmlCases.scans,
    "range-11" -> HtmlCases.scans,
    "include-7" -> HtmlCases.scans,
    "include-14" -> HtmlCases.scans,
    "exclude-4" -> HtmlCases.scans,
    "titles-17" -> HtmlCases.scans,
    "en-7" -> HtmlCases.englishScans,
    "fa-7" -> HtmlCases.persianScans,
    "bn-7" -> HtmlCases.bengaliScans,
    "sr-7" -> HtmlCases.serbianScans,
    // An index that writes the side of a leaf by itself, which the API tells as one of its own.
    "raised-6" -> HtmlCases.englishScans,
    // A page put in again over more redirects than MediaWiki follows goes on where it ended.
    "chain-1" -> HtmlCases.englishScans,
    // The API tells only one number of a scan that a work has twice.
    "twice-1" -> HtmlCases.scans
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
      " of HTML" -> HtmlCases.tags,
      " of bold and italic" -> HtmlCases.emphasis,
      " of grouped maps" -> HtmlCases.groupedMaps,
      " of maps without groups" -> HtmlCases.ungroupedMaps,
      " of image maps" -> HtmlCases.imageMaps,
      " of formulas" -> HtmlCases.formulas,
      " of formulas with items" -> HtmlCases.formulaLinks,
      " of poems" -> HtmlCases.poems,
      " of poems with formulas" -> HtmlCases.poemsWithFormulas,
      " to pages of disambiguation" -> HtmlCases.disambiguation,
      " of extracts" -> HtmlCases.extracts,
      " of highlighted code" -> HtmlCases.highlight,
      " of parts of pages" -> HtmlCases.sections,
      " of parts of German pages" -> HtmlCases.germanSections,
      " of parts of Hebrew pages" -> HtmlCases.hebrewSections,
      " of scans" -> HtmlCases.scans,
      " of English scans" -> HtmlCases.englishScans,
      " of Persian scans" -> HtmlCases.persianScans,
      " of Bengali scans" -> HtmlCases.bengaliScans,
      " of Serbian scans" -> HtmlCases.serbianScans,
      " of Japanese scans" -> HtmlCases.japaneseScans,
      " of Chinese scans" -> HtmlCases.chineseScans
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
