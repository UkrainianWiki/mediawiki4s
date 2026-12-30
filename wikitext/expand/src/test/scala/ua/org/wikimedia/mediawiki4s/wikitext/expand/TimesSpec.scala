package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.{Instant, ZoneId, ZoneOffset}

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
    expand("{{#time:j xg Y|2020-3-1|pl}}").text shouldBe "1 marca 2020"
    expand("{{#time:F|now|xx-none}}").problems.map(_.kind) shouldBe
      Vector(Kind.NoLanguage("xx-none"))
  }

  it should "write the zone of the site as PHP does" in {
    def zoneOf(zone: ZoneId) =
      Expander(site.copy(zone = zone), templates())
        .expand(Page, "{{#timel:e T O P|2020-7-1}}", Answers.saved.at)
        .text
    zoneOf(ZoneOffset.UTC) shouldBe "UTC UTC +0000 +00:00"
    zoneOf(ZoneId.of("UTC")) shouldBe "UTC UTC +0000 +00:00"
    zoneOf(ZoneOffset.ofHours(2)) shouldBe "+02:00 GMT+0200 +0200 +02:00"
    zoneOf(ZoneOffset.ofHoursMinutes(-3, -30)) shouldBe "-03:30 GMT-0330 -0330 -03:30"
    zoneOf(ZoneId.of("America/New_York")) shouldBe "America/New_York EDT -0400 -04:00"
  }

  it should "tell of a missing name again after a call that was left alone" in {
    val march = "{{#time:xg|2020-3-1}}"
    val leftAlone = s"{{#if:$march|{{#time:xjY|2020-3-1}}}}"
    val expansion = Expander(site.copy(messages = Map.empty), templates())
      .expand(Page, s"$leftAlone $march", Answers.saved.at)
    expansion.text shouldBe s"$leftAlone березня"
    expansion.problems.map(_.kind) shouldBe
      Vector(Kind.NoFunction("time"), Kind.MessageNotKnown("march-gen"))
  }

  it should "leave alone what goes by a time that is out of all years" in {
    val far = Vector(Instant.MAX, Instant.MIN, Instant.ofEpochSecond(18446744073709L))
    val calls = Vector(
      "{{#time:Y}}",
      "{{#timel:Y|now}}",
      "{{#timef:}}",
      "{{CURRENTMONTHNAME}}",
      "{{LOCALDAYNAME}}"
    )
    for
      now <- far
      call <- calls
    do
      withClue(s"$now $call"):
        val expansion = Expander(site, templates()).expand(Page, s"$call {{#time:Y|2020-1-1}}", now)
        expansion.text shouldBe s"$call 2020"
        expansion.problems should have size 1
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
