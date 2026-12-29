package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

class CoordinatesSpec extends AnyFlatSpec with Matchers:

  private val wiki = Answers.savedCoordinates

  private def expand(
      text: String,
      site: ExpansionSite = wiki.site,
      limits: Limits = Limits.Default
  ): Expansion =
    Expander(site, Expanding.templates("Два" -> "{{#coordinates:3|4}}{{#example:x}}"), limits)
      .expand(Expanding.Page, text, wiki.at)

  private def latitudes(expansion: Expansion): Vector[Double] =
    expansion.coordinates.map(_.latitude)

  "Coordinates" should "be told with all that a page says of them" in {
    val text = "{{#coordinates:50|27|0|N|30|31|30|E|type:city_region:UA-30_dim:2km|primary|name=А}}"
    expand(text).coordinates shouldBe Vector(
      Coordinates(
        50.45,
        30.525,
        "earth",
        isPrimary = true,
        dim = 2000L,
        kind = Some("city"),
        name = Some("А"),
        country = Some("UA"),
        region = Some("30")
      )
    )
    expand(text).text shouldBe empty
    expand(text).problems shouldBe empty
  }

  they should "have the primary ones first" in {
    val page = expand("{{#coordinates:1|2}}{{#coordinates:3|4}}{{#coordinates:5|6|primary}}")
    latitudes(page) shouldBe Vector(5.0, 1.0, 3.0)
  }

  they should "not be told of a call that is given up" in {
    // A site that says it has a function that is not here
    val words = wiki.site.syntax.words
    val syntax = WikiSyntax.of(
      wiki.site.syntax.titles,
      words.copy(functions =
        words.functions + ("example" -> words
          .functions("if")
          .map(_.copy(text = "#example")))
      )
    )
    val site = wiki.site.copy(syntax = syntax)
    val page = expand("{{#coordinates:1|2}}{{Два}}{{#coordinates:5|6}}", site)
    page.text shouldBe "{{Два}}"
    latitudes(page) shouldBe Vector(1.0, 5.0)
  }

  they should "be as many as the limit lets" in {
    val limits = Limits.Default.copy(coordinates = 1)
    val page =
      expand("{{#coordinates:1|2}}{{#coordinates:3|4}}{{#coordinates:5|6}}", limits = limits)
    latitudes(page) shouldBe Vector(1.0)
    page.text should startWith("<span class=\"error\">")
    page.problems.map(_.kind) shouldBe Vector(Problem.Kind.OverLimit("coordinates"))
  }

  "A wiki without the function" should "keep its call" in {
    val text = "{{#coordinates:1|2}}"
    val page = expand(text, Answers.saved.site)
    page.text shouldBe text
    page.coordinates shouldBe empty
  }

  "A wiki whose messages are not known" should "be given the English ones, and told" in {
    val site = wiki.site.copy(messages = wiki.site.messages -- CoordinateMessages.Keys)
    val page = expand("{{#coordinates:x|2}}", site)
    page.text shouldBe "<span class=\"error\"><nowiki>{{#coordinates:}}</nowiki>: invalid latitude</span>"
    page.problems.map(_.kind) shouldBe
      Vector(Problem.Kind.MessageNotKnown("geodata-bad-latitude"))
  }
