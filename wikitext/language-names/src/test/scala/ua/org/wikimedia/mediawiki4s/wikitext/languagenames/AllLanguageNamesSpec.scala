package ua.org.wikimedia.mediawiki4s.wikitext.languagenames

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class AllLanguageNamesSpec extends AnyFlatSpec with Matchers:

  "The names of languages" should "be there in each language that has its own" in {
    AllLanguageNames.in("fr").flatMap(_.get("de")) shouldBe Some("allemand")
    AllLanguageNames.in("de").flatMap(_.get("uk")) shouldBe Some("Ukrainisch")
    AllLanguageNames.in("zh-hant").flatMap(_.get("de")) shouldBe Some("德文")
  }

  they should "be those that MediaWiki has beside the CLDR" in {
    AllLanguageNames.in("en").flatMap(_.get("nl-be")) shouldBe Some("Belgian Dutch")
  }

  they should "not be there for a language without its own, nor for what is no code" in {
    for code <- Vector("crh", "", "xx-none", "FR", "../names/fr", "fr.tsv", "fr/", "a" * 300) do
      AllLanguageNames.in(code) shouldBe None
  }

  they should "be read once" in {
    (AllLanguageNames.in("fr").get should be).theSameInstanceAs(AllLanguageNames.in("fr").get)
  }
