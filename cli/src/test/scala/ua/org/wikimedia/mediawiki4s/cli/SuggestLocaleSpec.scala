package ua.org.wikimedia.mediawiki4s.cli

import java.util.Locale
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SuggestLocaleSpec extends AnyFlatSpec with Matchers:

  "Suggest.nearest" should "ignore case the same way in a Turkish default locale" in {
    val saved = Locale.getDefault
    Locale.setDefault(Locale.forLanguageTag("tr-TR"))
    try
      Suggest.nearest("TITLE", Seq("title", "titles")) shouldBe Vector("title", "titles")
      Suggest.nearest("CMTI", Seq("cmtitle")) shouldBe Vector("cmtitle")
    finally Locale.setDefault(saved)
  }
