package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{FileName, LinkRules, Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind.*

/** What a page's links do where MediaWiki's saved answers cannot tell: what the source does not
  * know, and what is not supported.
  */
class LinksSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.saved.wiki

  /** A source that knows about `pages` and `files` alone, and keeps what it was asked. */
  private class Knowing(
      pages: Map[String, LinkedPage] = Map.empty,
      files: Map[String, Boolean] = Map.empty
  ) extends PageSource:
    val asked: mutable.ArrayBuffer[Vector[String]] = mutable.ArrayBuffer.empty
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      asked += titles.map(_.value)
      titles.flatMap(title => pages.get(title.value).map(title -> _)).toMap
    override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
      names.flatMap(name => files.get(name.value).map(name -> _)).toMap

  private def rendered(
      text: String,
      source: PageSource = Knowing(),
      site: ExpansionSite = wiki.site
  ): PageRun =
    val title = PageTitle("Приклад")
    val expansion = Expander(site, source).expand(title, text, wiki.at)
    PageRun(site, wiki.links, source, Limits.Default, title, expansion)

  "A page that the source does not know" should "be no red link" in {
    val page = rendered("[[Example page]]")
    page.html shouldBe
      "<p><a href=\"/wiki/Example_page\" title=\"Example page\">Example page</a>\n</p>"
    page.problems shouldBe Vector(PageNotKnown(PageTitle("Example page")))
  }

  "The links of a page" should "be asked for together, each page once" in {
    val source = Knowing(Map("A" -> LinkedPage.Page, "B" -> LinkedPage.Missing))
    val page = rendered("[[a]] [[A|b]] [[b#c]] [[#d]] [[Приклад]] [[de:E]] [[:de:F]]", source)
    page.html should include("redlink=1")
    page.problems shouldBe empty
    source.asked.toVector shouldBe Vector(Vector("A", "B"))
  }

  "A page without links" should "ask for none" in {
    val source = Knowing()
    rendered("a [[#b]] [[c", source).html should not be empty
    source.asked shouldBe empty
  }

  "A link to a special page" should "be a plain link and a problem" in {
    val page = rendered("[[Special:Version|a]]")
    page.html should include(">a</a>")
    page.html should not include "class="
    page.problems shouldBe Vector(SpecialPage("Version"))
  }

  "A link to the page of a file" should "be blue for a file that has no page here" in {
    val source = Knowing(Map("Файл:A.jpg" -> LinkedPage.Missing), Map("A.jpg" -> true))
    val page = rendered("[[:Файл:a.jpg]]", source)
    page.html should (include("href=\"/wiki/") and not include "redlink")
    page.problems shouldBe empty
  }

  it should "be a plain one and a problem when nobody knows about the file" in {
    val page = rendered("[[:Файл:a.jpg]]", Knowing(Map("Файл:A.jpg" -> LinkedPage.Missing)))
    page.html should not include "redlink"
    page.problems shouldBe Vector(PageNotKnown(PageTitle("Файл:A.jpg")))
  }

  "A link to a message that no page changes" should "be a plain one and a problem" in {
    val source = Knowing(Map("MediaWiki:Abc" -> LinkedPage.Missing))
    val page = rendered("[[MediaWiki:abc]]", source)
    page.html should not include "redlink"
    page.problems shouldBe Vector(MessageNotKnown("abc"))
    val known = wiki.site.copy(messages = wiki.site.messages + ("abc" -> "a"))
    rendered("[[MediaWiki:abc]]", source, known).problems shouldBe empty
  }

  "A file" should "be shown as it is written, be read no further, and be a problem" in {
    val page = rendered("a [[Файл:b.jpg|thumb|''c'' <b>d</b> [[E]] <nowiki>''f''</nowiki>]]ґ")
    page.html shouldBe "<p>a <span class=\"mw4s-unsupported\">[[Файл:b.jpg|thumb|''c'' " +
      "&lt;b&gt;d&lt;/b&gt; [[E]] ''f'']]</span>ґ\n</p>"
    page.problems should contain(NoFile(FileName("B.jpg")))
  }

  it should "still put its page in the categories of its caption" in {
    val page = rendered("[[Файл:a.jpg|b [[Категорія:C]] [[D]]]]", Knowing())
    page.links.categories.map(_.name.value) shouldBe Vector("C")
    page.links.pages.map(_.value) shouldBe Vector("D")
  }

  it should "be a problem by its address too" in {
    rendered("[[Медіа:a.jpg]]").problems shouldBe Vector(NoFile(FileName("A.jpg")))
  }

  "A wiki whose text for a page that is not there is not known" should "have the English one" in {
    val site = wiki.site.copy(messages = wiki.site.messages - "red-link-title")
    val page = rendered("[[A]]", Knowing(Map("A" -> LinkedPage.Missing)), site)
    page.html should include("title=\"A (page does not exist)\"")
    page.problems shouldBe Vector(MessageNotKnown("red-link-title"))
  }

  "A page of a map" should "know the redirects of its wiki" in {
    val texts = Map("A" -> "#ПЕРЕНАПРАВЛЕННЯ [[B]]", "B" -> "b", "C" -> "#redirect [[B]]")
      .map((name, text) => PageTitle(name) -> text)
    val titles = Vector("A", "B", "C", "D").map(PageTitle(_))
    val own = PageSource.of(texts, wiki.site.syntax).linked(titles)
    titles.map(own) shouldBe
      Vector(LinkedPage.Redirect, LinkedPage.Page, LinkedPage.Redirect, LinkedPage.Missing)
    val plain = PageSource.of(texts).linked(titles)
    titles.map(plain) shouldBe
      Vector(LinkedPage.Page, LinkedPage.Page, LinkedPage.Redirect, LinkedPage.Missing)
  }

  "What <nowiki> holds in a <pre> of a link's words" should "be put back" in {
    val page = rendered("[[A|{{#tag:pre|<nowiki>''a''</nowiki>b}}]]")
    page.html should include(">''a''b</a></pre>")
    page.html should not include "UNIQ"
  }

  "An ISBN" should "lead to the wiki's page of sources of books, by its English name" in {
    val rules = wiki.links.copy(magicLinks = Set("ISBN"))
    val title = PageTitle("Приклад")
    val expansion =
      Expander(wiki.site, Knowing()).expand(title, "ISBN 0-306&nbsp;40615x a", wiki.at)
    val page = PageRun(wiki.site, rules, Knowing(), Limits.Default, title, expansion)
    page.html should include("BookSources/030640615X\" class=\"internal mw-magiclink-isbn\">")
    page.html should include(">ISBN 0-306 40615x</a> a")
  }

  "A wiki that lets search engines follow its links" should "write no rel" in {
    val title = PageTitle("Приклад")
    val expansion = Expander(wiki.site, Knowing()).expand(title, "[http://example.org a]", wiki.at)
    def html(rules: LinkRules) =
      PageRun(wiki.site, rules, Knowing(), Limits.Default, title, expansion).html
    html(wiki.links.copy(noFollow = false)) should not include "rel="
    html(wiki.links.copy(noFollowNamespaces = Set(Namespace.Main))) should not include "rel="
    html(wiki.links) should include("rel=\"nofollow\"")
  }

  "Many links that do not end" should "not make a page slow" in {
    val parts = Vector("[[", "[[a|", "[[Файл:a|", "[[Файл:a|]]", "[[Файл:a|[[b]]", "[[Є]]«")
      ++ Vector(
        "[http://a",
        "[http://a ",
        "[http://[0",
        "http://a",
        "[//a b",
        "http://a;;;;",
        "&lt;"
      )
      ++ Vector(
        "http://a@",
        "[http://a@[",
        "http://a/../",
        "<b>http://a",
        "RFC ",
        "ISBN 1",
        "[[К:a]]",
        " [[Категорія:a]]",
        "«[[Категорія:a]]",
        "[[a[[Файл:b|c]]",
        "\n[[de:a]]"
      )
    val blanks = Vector(" ", "«").map(one => one * 300_000 + "[[Категорія:a]]" * 20_000)
    val began = System.nanoTime
    for text <- parts.map(part => part * (300_000 / part.length)) ++ blanks do
      rendered(text).html.length should be >= 0
    (System.nanoTime - began) / 1_000_000_000L should be < 120L
  }
