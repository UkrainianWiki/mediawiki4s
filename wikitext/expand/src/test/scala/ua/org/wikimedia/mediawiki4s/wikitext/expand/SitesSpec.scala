package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{PageTitle, SiteInfo}

import Expanding.{Page, site, templates}
import Problem.Kind

/** Wikis other than that of the saved answers, and what a caller may give. */
class SitesSpec extends AnyFlatSpec with Matchers:

  private val Mark = "\u007f'\"`UNIQ--ref-0000FFFF-QINU`\"'\u007f"

  private def in(language: String): ExpansionSite =
    site.copy(general = site.general.copy(lang = language))

  private def expand(wiki: ExpansionSite, text: String, at: Instant = Answers.saved.at) =
    Expander(wiki, templates("A" -> "a")).expand(Page, text, at)

  "First letters" should "go by the wiki's language" in {
    val text = "{{ucfirst:ia}} {{ucfirst:ıa}} {{lcfirst:Ia}} {{lcfirst:İa}} {{lcfirst:Ía}} {{uc:i}}"
    // MediaWiki 1.47's own answers.
    expand(in("tr"), text).text shouldBe "İa Ia ıa ia ía I"
    expand(in("crh"), text).text shouldBe "İa Ia ıa ia ía I"
    expand(in("az"), text).text shouldBe "İa Ia ia i\u0307a ía I"
    expand(in("kaa"), text).text shouldBe "Ia Ía ia i\u0307a ıa I"
    expand(in("uk"), text).text shouldBe "Ia Ia ia i\u0307a ía I"
  }

  "A page that is missing" should "be told of where the language has variants" in {
    val text = "{{B}}{{#ifexist:B|y|n}}{{A}}"
    val expansion = expand(in("sr"), text)
    expansion.text shouldBe "[[:Шаблон:B]]na"
    expansion.problems.map(_.kind) shouldBe
      Vector(Kind.Variants(PageTitle("Шаблон:B")), Kind.Variants(PageTitle("B")))
    expand(in("uk"), text).problems shouldBe empty
  }

  "The site's own texts" should "not be taken for tags" in {
    val wiki = site.copy(
      general = site.general.copy(sitename = s"a$Mark"),
      messages = Map("parentheses" -> s"b$Mark")
    )
    val expansion = expand(wiki, "<ref>q</ref>{{SITENAME}}{{int:parentheses}}")
    expansion.text should startWith("<ref>q</ref>a?")
    expansion.tags should have size 1
  }

  "The page's title" should "not be taken for a tag" in {
    val expansion = Expander(site, templates()).expand(
      PageTitle(s"a$Mark"),
      "{{PAGENAME}}",
      Answers.saved.at
    )
    expansion.text should not include "\u007f"
  }

  "A time that no wiki has" should "be a problem" in {
    for at <- Vector(Instant.MIN, Instant.MAX, Instant.parse("+10000-01-01T00:00:00Z")) do
      val expansion = expand(site, "{{CURRENTYEAR}}{{LOCALTIMESTAMP}}", at)
      expansion.text shouldBe "{{CURRENTYEAR}}{{LOCALTIMESTAMP}}"
      expansion.problems should have size 2
  }

  "Halves of characters" should "not end an expansion" in {
    val halves = "\ud83d|10|\ude00\ud83d"
    expand(site, s"{{padleft:$halves}}{{padright:$halves}}{{uc:$halves}}{{urlencode:$halves}}").text
      .should(not be empty)
  }

  "A query" should "stand before the place in an address of another wiki" in {
    val url = "https://other.example.org/wiki#$1"
    val other = SiteInfo.Interwiki("meatball", url, local = false, language = None)
    // `wfAppendQuery` puts it there.
    expand(
      site.copy(interwiki = Some(Vector(other))),
      "{{fullurl:meatball:A|x=1}}"
    ).text shouldBe "https://other.example.org/wiki?x=1#A"
  }
