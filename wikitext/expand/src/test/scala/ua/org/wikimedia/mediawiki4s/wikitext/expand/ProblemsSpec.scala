package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.Span

import Expanding.*
import Problem.Kind

class ProblemsSpec extends AnyFlatSpec with Matchers:

  private object KnowsNothing extends PageSource:
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty

  "An expansion" should "leave a call it cannot expand as it is written, and take back its tags" in {
    val page = "a {{A|<ref>x</ref>{{#language:1}}}} <ref>y</ref>"
    val expansion = expand(page, templates("A" -> "{{{1}}}"))
    expansion.text shouldBe page
    expansion.problems shouldBe Vector(Problem(Kind.NoFunction("language"), Span(2, 35)))
    expansion.tags.map(_.content) shouldBe Vector(Some("y"))
  }

  it should "expand the calls around it" in {
    val expansion = expand("{{A}}{{NUMBEROFUSERS}}{{A}}", templates("A" -> "a<ref>{{A}}</ref>"))
    expansion.text shouldBe "a<ref>{{A}}</ref>{{NUMBEROFUSERS}}a<ref>{{A}}</ref>"
    expansion.problems shouldBe Vector(Problem(Kind.NoVariable("numberofusers"), Span(5, 22)))
  }

  it should "not reuse what a failed call has made" in {
    val source = templates("Ref" -> "<ref>r</ref>", "A" -> "{{{1}}}{{{2}}}")
    val expansion = expand("{{A|{{Ref}}|{{#language:1}}}}<ref>a</ref>{{Ref}}", source)
    expansion.text shouldBe "{{A|{{Ref}}|{{#language:1}}}}<ref>a</ref><ref>r</ref>"
    expansion.tags.map(_.content) shouldBe Vector(Some("a"), Some("r"))
  }

  it should "leave a parameter that needs such a call as it is written" in {
    val expansion = expand("{{{x|{{#language:1}}}}} b")
    expansion.text shouldBe "{{{x|{{#language:1}}}}} b"
    expansion.problems.map(_.call) shouldBe Vector(Span(0, 23))
  }

  it should "tell a page that the source does not know from a missing one" in {
    expand("{{A}}").text shouldBe "[[:Шаблон:A]]"
    val expansion = expand("{{A}}", KnowsNothing)
    expansion.text shouldBe "{{A}}"
    expansion.problems.map(_.kind) shouldBe Vector(Kind.PageNotKnown(PageTitle("Шаблон:A")))
  }

  it should "name a page of another wiki, a special page and a message it does not have" in {
    expand("{{meatball:A}}{{Special:Version}}{{MediaWiki:Nosuch}}").problems.map(_.kind) shouldBe
      Vector(
        Kind.OtherWiki("meatball"),
        Kind.SpecialPage("Version"),
        Kind.MessageNotKnown("nosuch")
      )
  }

  it should "name another wiki of whose address nothing is known" in {
    val without = Expander(site.copy(interwiki = None), templates())
    for call <- Vector("{{fullurl:de:A}}", "{{localurl:de:A|x=1}}") do
      val expansion = without.expand(Page, call, Answers.saved.at)
      expansion.text shouldBe call
      expansion.problems.map(_.kind) shouldBe Vector(Kind.OtherWiki("de"))
  }

  it should "write a notice in English when the wiki's own is not known" in {
    val english = Expander(site.copy(messages = Map.empty), templates("A" -> "{{A}}"))
    val expansion = english.expand(Page, "{{A}}", Answers.saved.at)
    expansion.text shouldBe
      """<span class="error">Template loop detected: [[:Шаблон:A]]</span>"""
    expansion.problems.map(_.kind) shouldBe
      Vector(Kind.MessageNotKnown("parser-template-loop-warning"))
  }
