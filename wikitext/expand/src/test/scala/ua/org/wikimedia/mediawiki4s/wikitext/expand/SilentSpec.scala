package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.title.{MarkupWords, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

import Problem.Kind

/** Functions that write nothing, and those that a wiki has and that are not here. */
class SilentSpec extends AnyFlatSpec with Matchers:

  private val wiki = Answers.savedSilent

  private def expand(text: String, site: ExpansionSite): Expansion =
    Expander(site, Expanding.templates("Examplehook:a" -> "x"))
      .expand(Expanding.Page, text, wiki.at)

  /** The words of the functions `names`, as a wiki tells of them. */
  private def told(names: String*): Map[String, Set[MarkupWords.Word]] =
    modules.SiteInfo.readMarkupWords(ujson.Obj("functionhooks" -> names)).functions

  private def having(site: ExpansionSite, names: String*): ExpansionSite =
    val words = site.syntax.words
    val all = words.copy(functions = words.functions ++ told(names*))
    site.copy(syntax = WikiSyntax.of(site.syntax.titles, all))

  "A function that writes nothing" should "be no problem, whatever it is given" in {
    val calls = Vector(
      "shortdesc",
      "isin",
      "assessment",
      "related",
      "insider",
      "PAGEBANNER",
      "noexternallanglinks"
    )
    for id <- calls; word <- wiki.site.syntax.words.functions(id) do
      withClue(id):
        val page = expand(s"a{{${word.text}:b|c|d=e<ref>f</ref>}}g", wiki.site)
        page.text shouldBe "ag"
        page.problems shouldBe empty
  }

  it should "be a page where the wiki does not have it" in {
    val page = expand("{{PAGEBANNER:a}}", Answers.saved.site)
    page.text shouldBe "[[:Шаблон:PAGEBANNER:a]]"
    page.used.missing should contain(PageTitle("Шаблон:PAGEBANNER:a"))
  }

  "A function that is not known here" should "be told in either way of calling it" in {
    val site = having(wiki.site, "examplehook")
    for call <- Vector("{{examplehook:a}}", "{{#examplehook:a}}") do
      val page = expand(call, site)
      page.text shouldBe call
      page.problems.map(_.kind) shouldBe Vector(Kind.NoFunction("examplehook"))
  }

  it should "be a page of a wiki that does not list it" in {
    expand("{{examplehook:a}}", wiki.site).text shouldBe "x"
  }
