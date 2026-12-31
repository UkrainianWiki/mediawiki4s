package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import scala.collection.mutable
import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.*

/** What the saved answers of MediaWiki do not show of `<imagemap>` (see [[SavedHtmlSpec]]). */
class ImageMapsSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.imageMaps.wiki
  private val files = RandomPages.pictures(seed = 1L, count = 1).head.files

  private def source(text: String, templates: Map[String, String] = Map.empty): PageSource =
    PageCase("", "Приклад", text, templates, files).source(wiki.site.syntax)

  private def render(
      text: String,
      templates: Map[String, String] = Map.empty,
      limits: Limits = Limits.Default,
      site: ExpansionSite = wiki.site
  ): Rendered = render(source(text, templates), text, limits, site)

  private def render(
      source: PageSource,
      text: String,
      limits: Limits,
      site: ExpansionSite
  ): Rendered =
    val rules =
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
    HtmlRenderer(site, rules, source, limits).render(PageTitle("Приклад"), text, wiki.at)

  private def map(lines: String): String =
    s"<imagemap>\nФайл:Example.jpg|300px\n$lines\n</imagemap>"

  private val Names = "<map name=\"([^\"]*)\">".r

  "The links of an image map" should "be among those of the page" in {
    val page = render(
      map("rect 0 0 9 9 [[Є]]\ncircle 1 2 3 [https://a.example b]\ndefault [[Медіа:Small.jpg]]")
    )
    page.links.map(_.value) shouldBe Vector("Є")
    page.webLinks shouldBe Vector("https://a.example")
    page.files.map(_.value) should contain theSameElementsAs Vector("Example.jpg", "Small.jpg")
    page.problems shouldBe empty
  }

  "A map in a gallery and in a footnote" should "be there" in {
    val one = map("rect 0 0 9 9 [[Є]]")
    for text <- Vector(s"<ref>$one</ref>", s"<gallery>\nSmall.jpg|{{T}}\n</gallery>") do
      val page = render(text, Map("Шаблон:T" -> one))
      withClue(page.html)(Names.findAllIn(page.html) should have size 1)
  }

  "A map in a poem" should "be there" in {
    // On one line: the poem puts a line break into each other one.
    val page = render("<poem>\nа\n<imagemap>Файл:Example.jpg|300px</imagemap>\n</poem>")
    page.html should (include("<div class=\"poem\">") and include("<img"))
    page.html should not include "class=\"error\""
    page.problems shouldBe empty
  }

  "A wiki without the extension" should "show the tag as text" in {
    val words = wiki.site.syntax.words
    val without = words.copy(extensionTags = words.extensionTags - "imagemap")
    val syntax = WikiSyntax.of(wiki.site.syntax.titles, without)
    val page = render(map("rect 0 0 9 9 [[Є]]"), site = wiki.site.copy(syntax = syntax))
    page.html should include("&lt;imagemap&gt;")
    page.html should not include "<map"
  }

  "A file that nobody looked at" should "be told" in {
    val text = map("rect 0 0 9 9 [[Є]]")
    val known = source(text)
    val unknown = new PageSource:
      export known.{exist, pages}
    val page = render(unknown, text, Limits.Default, wiki.site)
    page.html should include("&lt;imagemap&gt;")
    page.html should not include "<area"
    page.problems.map(_.kind) shouldBe
      Vector(Problem.Kind.NoFile(FileName("Example.jpg")))
    page.problems.map(_.call.in(text)) shouldBe Vector(text)
  }

  it should "be told before the special page that its picture leads to" in {
    val text = "<imagemap>\nФайл:Example.jpg|thumb=Nobody.jpg|link=Special:Nosuch page\n</imagemap>"
    val known = source(text)
    val unknown = new PageSource:
      export known.{exist, pages}
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
        known.files(names).removed(FileName("Nobody.jpg"))
    render(unknown, text, Limits.Default, wiki.site).problems.map(_.kind) shouldBe Vector(
      Problem.Kind.NoFile(FileName("Example.jpg")),
      Problem.Kind.SpecialPage("Nosuch page")
    )
  }

  "The message for a file that is not there" should "be no question and no problem of a map" in {
    val text = map("rect 0 0 9 9 [[Є]]")
    val known = source(text)
    val asked = mutable.ArrayBuffer.empty[String]
    val counting = new PageSource:
      export known.{exist, pages}
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] = known.files(names)
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        known.linked(titles)
      override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
        asked ++= keys
        Map.empty
    val without = wiki.site.copy(messages = wiki.site.messages - "imagemap_invalid_image")
    render(counting, text, Limits.Default, without).problems shouldBe empty
    asked shouldBe empty
  }

  "Image maps" should "not be held without a bound" in {
    val long = "a" * 1_000
    val text = s"<imagemap>\nФайл:Example.jpg|300px|$long\n</imagemap>"
    val page = render(text * 9, limits = Limits.Default.copy(includeBytes = 300))
    page.html should include("<figure")
    page.html should include("&lt;imagemap&gt;")
    page.problems.map(_.kind).distinct shouldBe Vector(Problem.Kind.OverLimit("includeBytes"))
  }

  "Forty thousand parts" should "be written in a time that grows with them" in {
    val lines = (1 to 40_000).map(n => s"rect $n 0 9 9 [[Є $n|b]]").mkString("\n")
    val page = Soon.within(60.seconds)(render(map(lines)))
    "<area ".r.findAllIn(page.html) should have size 40_000
  }

  "Five thousand maps" should "be written in a time that grows with them" in {
    val text = (1 to 5_000).map(n => map(s"rect $n 0 9 9 [[Є]]")).mkString("\n")
    val page = Soon.within(60.seconds)(render(text))
    Names.findAllIn(page.html) should have size 5_000
  }

  for part <- Vector("[", "[[", "[[a|", "rect ", "1 ", "[http://", ",", "\n", "\n#", "|") do
    s"A map of 2 MB of $part".replace("\n", "\\n") should "end within a minute" in {
      val many = part * (2_000_000 / part.length)
      for text <- Vector(map(many), map(s"rect 0 0 9 9 $many]"), map(s"rect $many [[Є]]")) do
        Soon.within(60.seconds)(render(text).html.length) should be >= 0
    }
