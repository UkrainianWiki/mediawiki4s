package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Expanding.expand

class NumbersSpec extends AnyFlatSpec with Matchers:

  private def written(number: String): String = expand(s"{{formatnum:$number}}").text

  private def read(number: String): String = expand(s"{{formatnum:$number|R}}").text

  "Ukrainian numbers" should "be written as MediaWiki does" in {
    written("1234") shouldBe "1234"
    written("12345.6789") shouldBe "12\u00a0345,6789"
    written("-12345") shouldBe "\u221212\u00a0345"
    written("007") shouldBe "007"
    written("1234567.") shouldBe "1\u00a0234\u00a0567,"
    written("12345678901234567890") shouldBe
      "12\u00a0345\u00a0678\u00a0901\u00a0234\u00a0567\u00a0000"
    written("від 10000 до 20000") shouldBe "від 10\u00a0000 до 20\u00a0000"
    written("") shouldBe ""
    written("INF") shouldBe "∞"
  }

  it should "be read back" in {
    read("12\u00a0345,5") shouldBe "12345.5"
    read("\u2212∞") shouldBe "-INF"
  }

  "A number in another language" should "be written as the language does, or be a problem that names it" in {
    val site = Expanding.site
    def in(language: String) =
      Expander(site.copy(general = site.general.copy(lang = language)), Expanding.templates())
        .expand(Expanding.Page, "a {{formatnum:12345}}", Answers.saved.at)
    in("pl").text shouldBe "a 12\u00a0345"
    in("fa").text shouldBe "a ۱۲٬۳۴۵"
    in("xx-none").text shouldBe "a {{formatnum:12345}}"
    in("xx-none").problems.map(_.kind.toString) shouldBe Vector("NoLanguage(xx-none)")
  }

  it should "have the digits 0 to 9 where the wiki has its own turned off" in {
    ExpansionSite.ownDigitsOn("fawiki") shouldBe true
    ExpansionSite.ownDigitsOn("arwiki") shouldBe false
    val site = Expanding.site
    val arabic =
      site.copy(general = site.general.copy(lang = "ar"), ownDigits = false)
    Expander(arabic, Expanding.templates())
      .expand(Expanding.Page, "{{formatnum:12345.5}} {{CURRENTYEAR}}", Answers.saved.at)
      .text shouldBe "12٬345٫5 2026"
  }

  "A text of the interface" should "have the numbers of the language in its name" in {
    def on(page: String) =
      Expander(Expanding.site, Expanding.templates())
        .expand(PageTitle(page), "{{formatnum:12345}}", Answers.saved.at)
    on("MediaWiki:Sunday/en").text shouldBe "12,345"
    on("MediaWiki:Sunday").text shouldBe "12\u00a0345"
    on("MediaWiki:Sunday/de").text shouldBe "12.345"
    on("MediaWiki:Sunday/xx-none").text shouldBe "12\u00a0345"
    on("MediaWiki:Sunday/EN").problems.map(_.kind.toString) shouldBe Vector("NoLanguage(EN)")
    on("Example/en").text shouldBe "12\u00a0345"
  }

  "The wiki's words for no number" should "be read back whatever they hold" in {
    val own = Expanding.site.copy(messages = Expanding.site.messages + ("formatnum-nan" -> "NaN1"))
    def shown(page: String) =
      Expander(own, Expanding.templates()).expand(Expanding.Page, page, Answers.saved.at).text
    shown("{{formatnum:NaN1|R}}") shouldBe "NAN"
    shown("{{formatnum:NAN|LOSSLESS}}") shouldBe "NaN1"
    shown("{{plural:NaN1|a|b|c}}") shouldBe "c"
  }

  it should "not be asked for where they cannot stand" in {
    val bare = Expanding.site.copy(messages = Map.empty)
    val page = "{{formatnum:12|R}}{{plural:2|a|b|c}}{{plural:|a|b|c}}"
    Expander(bare, Expanding.templates())
      .expand(Expanding.Page, page, Answers.saved.at)
      .problems shouldBe empty
  }
