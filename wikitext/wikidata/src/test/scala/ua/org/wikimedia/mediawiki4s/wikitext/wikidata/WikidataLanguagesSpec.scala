package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares values as text with what wikis in several languages give: days, months, eras, numbers
  * and names.
  */
class WikidataLanguagesSpec extends AnyFlatSpec with Matchers:

  for language <- Vector("ar", "crh", "de", "ja", "pl", "sr", "zh") do
    s"Values on a wiki in $language" should "be as MediaWiki has them" in {
      val saved =
        SavedWikidata(s"mediawiki-1.47-$language.jsonl", s"${language}wiki")
      saved.answers.pages should have size 63
      val wrong = saved.answers.pages.flatMap(saved.difference)
      withClue(wrong.take(8).mkString("\n", "\n", "\n"))(wrong.size shouldBe 0)
    }
