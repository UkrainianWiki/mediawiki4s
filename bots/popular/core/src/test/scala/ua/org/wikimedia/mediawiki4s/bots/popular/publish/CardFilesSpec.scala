package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardText, Look, Shape}

class CardFilesSpec extends AnyFlatSpec with Matchers:

  private val from = LocalDate.of(2026, 1, 1)
  private val to = LocalDate.of(2026, 12, 31)
  private val today = LocalDate.of(2027, 1, 5)

  private val description = CardDescription(
    wiki = "uk.wikipedia",
    from = from,
    to = to,
    today = today,
    author = "ExampleUser",
    listPage = Some("Project:Example list"),
    licence = "Cc-by-sa-4.0",
    categories = Vector("Example cards", "Example statistics"),
    logos = Vector("Example logo.svg", "Example mark.svg")
  )

  "name" should "hold the prefix, the look, the shape and a whole year" in {
    CardFiles.name("Prefix", Look.Blue, Shape.Square, from, to) shouldBe
      "Prefix blue square 2026.svg"
  }

  it should "give another period by its first and last day" in {
    CardFiles.name(
      "Prefix",
      Look.Codex,
      Shape.Story,
      LocalDate.of(2026, 3, 1),
      LocalDate.of(2026, 3, 31)
    ) shouldBe "Prefix codex story 2026-03-01\u20132026-03-31.svg"
  }

  "nameProblem" should "accept an ordinary prefix" in {
    CardFiles.nameProblem("Найпопулярніші статті uk.wikipedia (2026), ч. 1") shouldBe None
  }

  it should "refuse a character a file name cannot have, naming it" in {
    for forbidden <- Vector("#", "<", ">", "[", "]", "|", "{", "}", "/", ":", "\\") do
      withClue(s"$forbidden: ") {
        CardFiles.nameProblem(s"a${forbidden}b").fold("")(identity) should include(s"'$forbidden'")
      }
    CardFiles.nameProblem("a\tb").fold("")(identity) should include("U+0009")
    CardFiles.nameProblem("a\u007fb").fold("")(identity) should include("U+007F")
  }

  private def problem(prefix: String): String = CardFiles.nameProblem(prefix).getOrElse("")

  it should "refuse a percent escape, naming it" in {
    problem("a%41b") should include("'%41'")
    problem("a%c3b") should include("'%c3'")
    CardFiles.nameProblem("100% a, %4g") shouldBe None
  }

  it should "refuse an HTML entity, naming it" in {
    for entity <- Vector("&amp;", "&nbsp;", "&frac12;", "&#123;", "&#x1F;", "&#X1f;") do
      withClue(s"$entity: ") {
        problem(s"a${entity}b") should include(s"'$entity'")
      }
    CardFiles.nameProblem("A & B; C&D, ;&") shouldBe None
  }

  it should "refuse an entity of MediaWiki's class, a character beyond ASCII among its letters" in {
    problem("a&€;b") should include("'&€;'")
    problem("a&café;b") should include("'&café;'")
  }

  it should "refuse a Unicode space the wiki reads as a space, naming it" in {
    val spaces =
      Vector(0x00a0, 0x1680, 0x2000, 0x2005, 0x200a, 0x2028, 0x2029, 0x202f, 0x205f, 0x3000)
    for space <- spaces do
      val shown = f"U+$space%04X"
      withClue(s"$shown: ") {
        problem(s"a${Character.toString(space)}b") should
          (include(s"the space $shown") and include("reads it as a space"))
      }
  }

  it should "refuse a bidi mark the wiki drops, naming it" in {
    for mark <- Vector(0x200e, 0x200f, 0x202a, 0x202b, 0x202c, 0x202d, 0x202e) do
      val shown = f"U+$mark%04X"
      withClue(s"$shown: ") {
        problem(s"a${Character.toString(mark)}b") should
          (include(s"the bidi mark $shown") and include("drops it"))
      }
  }

  it should "refuse a lower-case first letter, which Commons makes a capital" in {
    problem("example cards") should include("capital")
    problem("її") should include("capital")
    CardFiles.nameProblem("Example cards") shouldBe None
    CardFiles.nameProblem("2026 cards") shouldBe None
  }

  it should "refuse three tildes, naming them" in {
    problem("a~~~b") should include("'~~~'")
    CardFiles.nameProblem("A~~b") shouldBe None
  }

  it should "refuse spaces or underscores the wiki would fold or trim" in {
    for prefix <- Vector("A  b", "A__b", "A _b", "A_ b") do
      withClue(s"'$prefix': ") {
        problem(prefix) should include("two or more spaces or underscores")
      }
    for prefix <- Vector(" a", "_a") do
      withClue(s"'$prefix': ") {
        problem(prefix) should include("start with a space or an underscore")
      }
    for prefix <- Vector("A ", "A_") do
      withClue(s"'$prefix': ") {
        problem(prefix) should include("end with a space or an underscore")
      }
    problem("") should include("empty")
    CardFiles.nameProblem("A b_c d") shouldBe None
  }

  it should "refuse a prefix whose longest file name is over 240 bytes, naming the length" in {
    val longest = CardFiles.name(
      "",
      Look.Codex,
      Shape.Square,
      LocalDate.of(2026, 3, 1),
      LocalDate.of(2026, 3, 31)
    )
    val room = 240 - longest.getBytes(UTF_8).length
    // Two bytes a letter: the limit counts bytes, not characters.
    val fits = "Я" * (room / 2) + "a" * (room % 2)
    CardFiles.nameProblem(fits) shouldBe None
    CardFiles.nameProblem(fits + "a").fold("")(identity) should (include("241") and include("240"))
  }

  "defaultPrefix" should "be the labels' file prefix, with the wiki" in {
    CardFiles.defaultPrefix("uk.wikipedia", from, to) shouldBe
      "Найпопулярніші статті uk.wikipedia"
  }

  it should "be the card's title where the labels have none" in {
    CardFiles.defaultPrefix("de.wikipedia", from, to) shouldBe
      CardText.forWiki("de.wikipedia", from, to).title
  }

  "description" should "hold the information, the licences and the categories" in {
    CardFiles.description(description) shouldBe
      """=={{int:filedesc}}==
        |{{Information
        ||description={{en|1=Most read articles of uk.wikipedia from 2026-01-01 to 2026-12-31, by readers' views.}}{{uk|1=Найпопулярніші статті uk.wikipedia за переглядами читачів з 2026-01-01 до 2026-12-31.}}
        ||date=2027-01-05
        ||source=[https://github.com/UkrainianWiki/mediawiki4s mediawiki4s], [[:uk:Project:Example list]]
        ||author=[[User:ExampleUser|ExampleUser]]
        |}}
        |
        |=={{int:license-header}}==
        |{{Cc-by-sa-4.0}}
        |{{Wikimedia trademark}}
        |{{Derived from|Example logo.svg|Example mark.svg}}
        |[[Category:Example cards]]
        |[[Category:Example statistics]]
        |""".stripMargin
  }

  it should "leave out what there is none of, and describe in English alone" in {
    val bare = CardFiles.description(
      description.copy(
        wiki = "de.wikipedia",
        listPage = None,
        categories = Vector.empty,
        logos = Vector.empty
      )
    )
    bare should include("|source=[https://github.com/UkrainianWiki/mediawiki4s mediawiki4s]\n")
    bare should include("{{en|1=")
    bare should (not include "{{de|" and not include "Derived from" and not include "Category:")
    // Without a logo on the card there is no Wikimedia trademark to mark.
    bare should not include "Wikimedia trademark"
    bare should endWith("{{Cc-by-sa-4.0}}\n")
  }

  it should "link the list's page by the prefix Commons has for the counted project" in {
    def source(wiki: String) = CardFiles
      .description(description.copy(wiki = wiki))
      .linesIterator
      .find(_.startsWith("|source="))
      .fold("")(_.stripPrefix("|source=[https://github.com/UkrainianWiki/mediawiki4s mediawiki4s]"))
    val links = Vector(
      "uk.wikipedia" -> "uk",
      "uk.wiktionary" -> "wikt:uk",
      "uk.wikisource" -> "s:uk",
      "uk.wikiquote" -> "q:uk",
      "uk.wikibooks" -> "b:uk",
      "uk.wikinews" -> "n:uk",
      "uk.wikivoyage" -> "voy:uk",
      "uk.wikiversity" -> "v:uk"
    )
    for (wiki, prefix) <- links do
      withClue(s"$wiki: ") {
        source(wiki) shouldBe s", [[:$prefix:Project:Example list]]"
      }
  }

  it should "link no list page for a wiki that is not one of a language's projects" in {
    val text = CardFiles.description(description.copy(wiki = "commons.wikimedia"))
    text should include("|source=[https://github.com/UkrainianWiki/mediawiki4s mediawiki4s]\n")
    text should not include "Project:Example list"
  }

  it should "write a licence given as a template or as its name" in {
    val named = CardFiles.description(description.copy(licence = "Cc-zero"))
    val templated = CardFiles.description(description.copy(licence = "{{Cc-zero}}"))
    templated shouldBe named
    CardFiles.description(description.copy(licence = " {{Cc-zero}} \n")) shouldBe named
    named should include("\n{{Cc-zero}}\n")
  }

  "licenceTemplate" should "be the licence's name, without the braces of a template" in {
    CardFiles.licenceTemplate("Cc-zero") shouldBe "Cc-zero"
    CardFiles.licenceTemplate(" {{Cc-zero}} \n") shouldBe "Cc-zero"
  }
