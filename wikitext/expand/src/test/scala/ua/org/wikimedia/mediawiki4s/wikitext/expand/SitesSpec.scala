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

  /** A function that no page is given. */
  private val Lacking = "{{CASCADINGSOURCES:B}}"

  /** Knows no page to be there, or nothing of pages, and gives every category `size`. */
  final private class Categories(isKnown: Boolean, size: Option[CategorySize]) extends PageSource:
    private val questions = Vector.newBuilder[String]
    def asked: Vector[String] = questions.result()
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
      questions += "exist"
      if isKnown then titles.map(_ -> false).toMap else Map.empty
    override def categorySizes(titles: Vector[PageTitle]): Map[PageTitle, CategorySize] =
      questions += "size"
      size.fold(Map.empty)(one => titles.map(_ -> one).toMap)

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

  "A category without a page" should "be told of where the language has variants" in {
    val texts = templates()
    val source = new PageSource:
      export texts.pages
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
        titles.map(title => title -> title.value.endsWith("Є")).toMap
      override def categorySizes(titles: Vector[PageTitle]): Map[PageTitle, CategorySize] =
        titles.map(_ -> CategorySize(1, 0, 0)).toMap
    val text = "{{PAGESINCATEGORY:A}}{{PAGESINCATEGORY:A|R}}{{PAGESINCATEGORY:Є}}"
    def told(language: String) =
      val done = Expander(in(language), source).expand(Page, text, Answers.saved.at)
      done.text shouldBe "111"
      done.problems.map(_.kind)
    told("sr") shouldBe Vector.fill(2)(Kind.Variants(PageTitle("Категорія:A")))
    told("uk") shouldBe empty
  }

  it should "be told of by a call behind one that was given up" in {
    val source = Categories(isKnown = true, Some(CategorySize(7, 3, 4)))
    val text = s"{{#if:{{PAGESINCATEGORY:A}}|$Lacking}} {{PAGESINCATEGORY:A}}"
    val done = Expander(in("sr"), source).expand(Page, text, Answers.saved.at)
    done.text shouldBe s"{{#if:{{PAGESINCATEGORY:A}}|$Lacking}} 7"
    done.problems.map(problem => problem.kind -> problem.call.in(text)) should contain(
      Kind.Variants(PageTitle("Категорія:A")) -> "{{PAGESINCATEGORY:A}}"
    )
    source.asked shouldBe Vector("size", "exist")
  }

  "A category whose page the source does not know" should "be asked about once" in {
    val text = "{{PAGESINCATEGORY:A}} {{PAGESINCATEGORY:A}}"
    def told(size: Option[CategorySize]) =
      val source = Categories(isKnown = false, size)
      val done = Expander(in("sr"), source).expand(Page, text, Answers.saved.at)
      done.text shouldBe text
      (done.problems.map(_.kind).distinct, source.asked)
    told(None) shouldBe (Vector(Kind.NoFunction("pagesincategory")), Vector("size"))
    told(Some(CategorySize(7, 3, 4))) shouldBe
      (Vector(Kind.PageNotKnown(PageTitle("Категорія:A"))), Vector("size", "exist"))
  }

  "A text for several ways of writing" should "be told of where the language has them" in {
    val source = templates("A" -> "x -{y}- z", "B" -> "b", "C" -> "-{")
    def told(language: String, text: String) =
      val expansion = Expander(in(language), source).expand(Page, text, Answers.saved.at)
      expansion.problems.map(problem => problem.kind -> problem.call.in(text))
    val one = Kind.ScriptConversion
    told("zh", "a {{A}} b {{B}}") shouldBe Vector(one -> "{{A}}")
    told("sr", "a -{x}- b {{B}} -{y}- -{z}-") shouldBe
      Vector(one -> "a -{x}- b ", one -> " -{y}- -{z}-")
    told("crh", "-{{{A}}}-").map((kind, _) => kind) shouldBe Vector(one)
    for text <- Vector("a -{ b", "<nowiki>-{x}-</nowiki>", "}- -{", "{{B}}", "-{{B}}-") do
      withClue(text)(told("zh", text) shouldBe empty)
    told("uk", "a -{x}- {{A}}") shouldBe empty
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
