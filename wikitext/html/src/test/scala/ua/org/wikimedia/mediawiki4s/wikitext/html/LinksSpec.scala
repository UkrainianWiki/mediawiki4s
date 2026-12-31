package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind.*

/** What a page's links do where MediaWiki's saved answers cannot tell: what the source does not
  * know, and what is not supported.
  */
class LinksSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.saved.wiki

  /** A source that knows about `pages` and the files `known` alone, and keeps what it was asked. */
  private class Knowing(
      pages: Map[String, LinkedPage] = Map.empty,
      known: Map[String, Boolean] = Map.empty
  ) extends PageSource:
    val asked: mutable.ArrayBuffer[Vector[String]] = mutable.ArrayBuffer.empty
    val askedFiles: mutable.ArrayBuffer[Vector[String]] = mutable.ArrayBuffer.empty
    override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
      askedFiles += names.map(_.value)
      Map.empty
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      asked += titles.map(_.value)
      titles.flatMap(title => pages.get(title.value).map(title -> _)).toMap
    override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
      names.flatMap(name => known.get(name.value).map(name -> _)).toMap

  private def rendered(
      text: String,
      source: PageSource = Knowing(),
      site: ExpansionSite = wiki.site
  ): Rendered =
    HtmlRenderer(
      site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      source
    )
      .render(PageTitle("Приклад"), text, wiki.at)

  private def kinds(page: Rendered): Vector[Problem.Kind] = page.problems.map(_.kind)

  "A page that the source does not know" should "be no red link" in {
    val page = rendered("[[Example page]]")
    page.html shouldBe
      "<p><a href=\"/wiki/Example_page\" title=\"Example page\">Example page</a>\n</p>"
    kinds(page) shouldBe Vector(PageNotKnown(PageTitle("Example page")))
  }

  "The links of a page" should "be asked for together, each page once" in {
    val source = Knowing(Map("A" -> LinkedPage.Page, "B" -> LinkedPage.Missing))
    val page = rendered("[[a]] [[A|b]] [[b#c]] [[#d]] [[Приклад]] [[de:E]] [[:de:F]]", source)
    page.html should include("redlink=1")
    kinds(page) shouldBe empty
    source.asked.toVector shouldBe Vector(Vector("A", "B"))
  }

  "The files of a page" should "be asked for together however they are written" in {
    val source = Knowing()
    rendered(
      "[[File:A.jpg]] [[Файл%3AB.jpg|thumb=C&#46;jpg]] [[File&#58;D.jpg]] " +
        "[[File:E.jpg|a [[b]] c|thumb=F.jpg]] [[g|thumb=H.jpg]]",
      source
    )
    source.askedFiles.toVector shouldBe
      Vector(Vector("A.jpg", "B.jpg", "C.jpg", "D.jpg", "E.jpg", "F.jpg"))
  }

  /** A source that has the pages `of` and does not know which of them are of disambiguation. */
  private def having(of: String*) = Knowing(of.map(_ -> LinkedPage.Page).toMap)

  private lazy val withSwitch = HtmlCases.disambiguation.wiki.site

  "Links whose pages may be of disambiguation" should "tell once that nobody knows it" in {
    val page = rendered("[[A]] [[B]] [[A]]", having("A", "B"), withSwitch)
    kinds(page) shouldBe Vector(DisambiguationNotKnown)
    page.html should not include "mw-disambig"
  }

  it should "not be asked about in a wiki without the extension" in {
    kinds(rendered("[[A]]", having("A"))) shouldBe empty
  }

  it should "not be asked about for a file and a message that the wiki has" in {
    val pages = Vector("Файл:A.jpg", "MediaWiki:Edit").map(_ -> LinkedPage.Page).toMap
    val source = Knowing(pages, Map("A.jpg" -> true))
    kinds(rendered("[[:Файл:A.jpg]] [[MediaWiki:Edit]]", source, withSwitch)) shouldBe empty
  }

  it should "be asked about together, but for those that are not there" in {
    val questions = mutable.ArrayBuffer.empty[Vector[String]]
    val source = new Knowing(
      Map("A" -> LinkedPage.Page, "B" -> LinkedPage.Missing, "C" -> LinkedPage.Redirect)
    ):
      override def disambiguations(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
        questions += titles.map(_.value)
        titles.map(_ -> true).toMap
    val page = rendered("[[A]] [[B]] [[C]] [[D]] [[A]] [[Special:Version]]", source, withSwitch)
    questions.toVector shouldBe Vector(Vector("A", "C"))
    page.html should include("class=\"mw-redirect mw-disambig\"")
    page.problems.map(_.kind) should not contain DisambiguationNotKnown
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
    kinds(page) shouldBe Vector(SpecialPage("Version"))
  }

  it should "have the wiki's name whichever name it is written by, and ask for nothing" in {
    val source = Knowing()
    val pages = SpecialPages(Vector(SpecialPages.Page("Version", Vector("Версія", "Про"))), "uk")
    val named = wiki.site.copy(specialPages = Some(pages))
    val page = rendered("[[Special:version|a]] [[Спеціальна:Про|b]] [[Special:Про]]", source, named)
    page.html.split("title=\"Спеціальна:Версія\"", -1).length - 1 shouldBe 3
    page.html should include(">Special:Про</a>")
    kinds(page) shouldBe empty
    source.asked shouldBe empty
    page.links shouldBe empty
  }

  it should "be a problem when a picture leads to it and the wiki does not list it" in {
    val facts = FileFacts(FileName("A.svg"), "local", 10, 8, "image/svg+xml", 1, 0, None, Set.empty)
    val nothing = PageSource.of(Map.empty)
    val source = new PageSource:
      export nothing.{exist, pages}
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
        names.map(_ -> FileAnswer.Found(facts)).toMap
    val one = "File:A.svg|link=Special:Nosuch page"
    for text <- Vector(s"[[$one]]", s"<gallery>\n$one\n</gallery>") do
      kinds(rendered(text, source)) shouldBe Vector(SpecialPage("Nosuch page"))
  }

  "A link to the page of a file" should "be blue for a file that has no page here" in {
    val source = Knowing(Map("Файл:A.jpg" -> LinkedPage.Missing), Map("A.jpg" -> true))
    val page = rendered("[[:Файл:a.jpg]]", source)
    page.html should (include("href=\"/wiki/") and not include "redlink")
    kinds(page) shouldBe empty
  }

  it should "be a plain one and a problem when nobody knows about the file" in {
    val page = rendered("[[:Файл:a.jpg]]", Knowing(Map("Файл:A.jpg" -> LinkedPage.Missing)))
    page.html should not include "redlink"
    kinds(page) shouldBe Vector(PageNotKnown(PageTitle("Файл:A.jpg")))
  }

  "A link to a message that no page changes" should "be a plain one and a problem" in {
    val source = Knowing(Map("MediaWiki:Abc" -> LinkedPage.Missing))
    val page = rendered("[[MediaWiki:abc]]", source)
    page.html should not include "redlink"
    kinds(page) shouldBe Vector(MessageNotKnown("abc"))
    val known = wiki.site.copy(messages = wiki.site.messages + ("abc" -> "a"))
    kinds(rendered("[[MediaWiki:abc]]", source, known)) shouldBe empty
  }

  it should "be blue or red as the source tells, which is asked once about all" in {
    val names = Vector("Abc", "Def", "Def/de", "Page")
    val shown = names.map(name => s"MediaWiki:$name" -> LinkedPage.Missing).toMap +
      ("MediaWiki:Page" -> LinkedPage.Page)
    val questions = mutable.ArrayBuffer.empty[Vector[String]]
    val source = new Knowing(shown):
      override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
        questions += keys
        keys.map(_ -> MessageAnswer.Missing).toMap + ("abc" -> MessageAnswer.Found("a"))
    def red(name: String): Boolean =
      rendered(s"[[MediaWiki:$name]]", source).html.contains("redlink")
    names.filter(red) shouldBe Vector("Def")
    questions.clear()
    val page = rendered(names.map(name => s"[[MediaWiki:$name]]").mkString, source)
    kinds(page) shouldBe Vector(MessageNotKnown("def/de"))
    questions.toVector shouldBe Vector(Vector("abc", "def", "def/de"))
  }

  "A file" should "be shown as it is written, be read no further, and be a problem" in {
    val page = rendered("a [[Файл:b.jpg|thumb|''c'' <b>d</b> [[E]] <nowiki>''f''</nowiki>]]ґ")
    page.html shouldBe "<p>a <span class=\"mw4s-unsupported\">[[Файл:b.jpg|thumb|''c'' " +
      "&lt;b&gt;d&lt;/b&gt; [[E]] ''f'']]</span>ґ\n</p>"
    kinds(page) should contain(NoFile(FileName("B.jpg")))
  }

  it should "still put its page in the categories of its caption" in {
    val page = rendered("[[Файл:a.jpg|b [[Категорія:C]] [[D]]]]", Knowing())
    page.categories.map(_.name.value) shouldBe Vector("C")
    page.links.map(_.value) shouldBe Vector("D")
  }

  it should "be a problem by its address too" in {
    kinds(rendered("[[Медіа:a.jpg]]")) shouldBe Vector(NoFile(FileName("A.jpg")))
  }

  "A wiki whose text for a page that is not there is not known" should "have the English one" in {
    val site = wiki.site.copy(messages = wiki.site.messages - "red-link-title")
    val page = rendered("[[A]]", Knowing(Map("A" -> LinkedPage.Missing)), site)
    page.html should include("title=\"A (page does not exist)\"")
    kinds(page) shouldBe Vector(MessageNotKnown("red-link-title"))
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
    val page =
      HtmlRenderer(
        wiki.site,
        PageRules(rules, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
        Knowing()
      )
        .render(PageTitle("Приклад"), "ISBN 0-306&nbsp;40615x a", wiki.at)
    page.html should include("BookSources/030640615X\" class=\"internal mw-magiclink-isbn\">")
    page.html should include(">ISBN 0-306 40615x</a> a")
  }

  "A wiki that lets search engines follow its links" should "write no rel" in {
    def html(rules: LinkRules) =
      HtmlRenderer(
        wiki.site,
        PageRules(rules, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
        Knowing()
      )
        .render(PageTitle("Приклад"), "[http://example.org a]", wiki.at)
        .html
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
