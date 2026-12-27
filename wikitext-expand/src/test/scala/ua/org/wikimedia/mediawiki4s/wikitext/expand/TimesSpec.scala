package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Expanding.*
import Problem.Kind

class TimesSpec extends AnyFlatSpec with Matchers:

  "#time" should "write a date in the wiki's language, or the one that is asked for" in {
    expand("{{#time:j xg Y|2020-3-1}}").text shouldBe "1 березня 2020"
    expand("{{#time:F Y|2020-3-1|en}}").text shouldBe "March 2020"
    expand("{{#time:xrU|3}}").text should include("strong class=\"error\"")
    expand("{{#iferror:{{#time:Y|1 січня 2020}}|так|ні}}").text shouldBe "так"
    expand("{{#time:Y|2020}}").text shouldBe "2020"
    expand("{{#time:d\".\"m|2020-3-1}}").text shouldBe "01.03"
    expand("{{#timel:H:i|2020-07-01 00:00}}").text shouldBe "03:00"
    expand("{{#time:F|now|pl}}").problems.map(_.kind) shouldBe Vector(Kind.NoLanguage("pl"))
  }

  it should "leave alone a call with another calendar" in {
    val page = "{{#time:xjY|2020-3-1}} {{#time:xhY|2020-3-1}}"
    val expansion = expand(page)
    expansion.text shouldBe page
    expansion.problems.map(_.kind).distinct shouldBe Vector(Kind.NoFunction("time"))
  }

  it should "tell that a page goes by the time only when it does" in {
    expand("{{#time:Y|2020-3-1}}").used.readsTime shouldBe false
    expand("{{#time:Y|1 March 2020 10:00}}").used.readsTime shouldBe false
    expand("{{#time:Y|1 March}}").used.readsTime shouldBe true
    expand("{{#time:Y}}").used.readsTime shouldBe true
  }

  it should "tell which name of a month it does not know as the wiki has it" in {
    val bare = site.copy(messages = Map.empty)
    val expansion =
      Expander(bare, templates()).expand(Page, "{{#time:xg|2020-3-1}}", Answers.saved.at)
    expansion.text shouldBe "березня"
    expansion.problems.map(_.kind) shouldBe Vector(Kind.MessageNotKnown("march-gen"))
  }
