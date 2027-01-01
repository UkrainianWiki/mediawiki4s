package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.*

/** The styles of a page beside what MediaWiki's saved pages show. */
class TemplateStylesSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.styles.wiki
  private val Sheet = PageTitle("Шаблон:A/styles.css")
  private val Call = "<templatestyles src=\"A/styles.css\"/>"

  /** Knows the style sheet `css` in `revision`, and no other page. */
  final private class OneSheet(css: String, revision: Option[RevisionId]) extends PageSource:
    val asked: AtomicInteger = AtomicInteger()
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      asked.incrementAndGet(): Unit
      titles.filter(_ == Sheet).map(_ -> PageAnswer.Found(css, revision)).toMap
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty

  private def rendererOf(source: PageSource): HtmlRenderer =
    HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      source
    )

  private def render(
      text: String,
      css: String,
      revision: Option[RevisionId] = Some(RevisionId(7))
  ) =
    rendererOf(OneSheet(css, revision)).render(PageTitle("Приклад"), text, wiki.at)

  "A style" should "never end its element" in {
    val hostile = Vector(
      "a{content:'</style><script>'}",
      "a{content:'\\3c/style>'}",
      "/*</style>*/a{color:red}",
      "</style>",
      "</style><script>alert(1)</script>",
      "a{</style>:1}",
      "@media </style>{a{color:red}}",
      "@\\3c /style\\3e {}",
      "a[b='</style>']{color:red}",
      "a{\\2a\\2f\\3c/style:1}",
      "a{color:\\2a\\2f}"
    )
    for css <- hostile do
      val page = render(s"x${Call}y", css)
      withClue(page.html):
        HtmlCheck.faults(page.html) shouldBe empty
        page.html.split("</style>", -1).length shouldBe 2
  }

  it should "ask no other host for anything" in {
    for url <- Vector("//example.org/x.png", "https://example.org/x.png", "\\68ttps://example.org")
    do render(Call, s"a{background:url($url)}").html should not include "example.org"
  }

  it should "ask for no file by a path that leads out of the folder it may ask" in {
    // A browser takes a tab and the end of a line out of an address before it reads the path
    val folder = "https://upload.wikimedia.org/wikipedia/commons"
    def html(path: String) = render(Call, s"a{background:url(\"$folder/$path\")}").html
    html("a/x.png") should include(folder)
    for path <- Vector("../x.png", ".\\9 ./x.png", ".\\a ./x.png", ".\\d ./x.png") do
      withClue(path)(html(path) should not include folder)
  }

  it should "tell again what is not known of it when the first call with it is given up" in {
    val unsaid = wiki.site.copy(messages = wiki.site.messages - "templatestyles-errorcomment")
    val renderer = HtmlRenderer(
      unsaid,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      OneSheet("a{b:c}", Some(RevisionId(7)))
    )
    def problems(text: String) =
      renderer.render(PageTitle("Приклад"), text, wiki.at).problems.map(_.kind)
    val notKnown = Problem.Kind.MessageNotKnown("templatestyles-errorcomment")
    problems(Call) should contain(notKnown)
    problems(s"{{#if:$Call{{NUMBEROFARTICLES}}|a}}$Call") should contain(notKnown)
  }

  it should "be named by its text when nobody knows its revision" in {
    render(Call, ".a{color:red}", None).html should
      startWith("<style data-mw-deduplicate=\"TemplateStyles:b4fd9e9e6a6a3dc2b719685c76eb8372")
  }

  it should "stand whole in the words of a link, where MediaWiki loses it" in {
    render(s"[[Page|${Call}words]]", ".a{color:red}").html should
      include(
        "<style data-mw-deduplicate=\"TemplateStyles:r7\">.mw-parser-output .a{color:red}</style>"
      )
  }

  it should "count among the pages that a page is made of" in {
    render(Call, ".a{color:red}").used.pages shouldBe Map(Sheet -> Some(RevisionId(7)))
  }

  "A style that nobody knows" should "be a problem, and the page around it stand" in {
    val text = "x<templatestyles src=\"B.css\"/>y"
    val page = render(text, "")
    page.html shouldBe "<p>xy\n</p>"
    page.problems.map(_.kind) shouldBe
      Vector(Problem.Kind.PageNotKnown(PageTitle("Шаблон:B.css")))
    page.used.notKnown shouldBe Set(PageTitle("Шаблон:B.css"))
  }

  "Styles" should "be filtered once for each revision and wrapper" in {
    val sheets = StyleSheets(StyleRules.Default, 2)
    val filter = StyleSheetFilter(StyleRules.Default)
    val one = sheets.filtered("r1", ".a{color:red}", None)
    sheets.filtered("r1", ".a{color:red}", None) should be theSameInstanceAs one
    sheets.filtered("r1/.x", ".a{color:red}", filter.wrapper(".x")).css shouldBe
      Some(".mw-parser-output .x .a{color:red}")
    sheets.filtered("r2", ".b{color:red}", None): Unit
    sheets.filtered("r1", ".a{color:red}", None) shouldBe one
    sheets.filtered("r1", ".a{color:red}", None) should not be theSameInstanceAs(one)
  }

  it should "be forgotten when those that are kept are long together" in {
    val sheets = StyleSheets(StyleRules.Default, 1000)
    // Each of the 25,000 errors counts for what it takes.
    val css = s"a{${"b:c;" * 25000}}"
    val first = sheets.filtered("r0", css, None)
    sheets.filtered("r0", css, None) should be theSameInstanceAs first
    (1 to 10).foreach(n => sheets.filtered(s"r$n", css, None): Unit)
    sheets.filtered("r0", css, None) should not be theSameInstanceAs(first)
  }

  it should "stop where a page has too much of them, with a problem" in {
    val css = ".a{color:red;b:c}" * 6000
    val calls = (1 to 200).map(n => s"<templatestyles src='A/styles.css' wrapper='.a$n'/>")
    val page = render(calls.mkString("x"), css)
    page.problems.map(_.kind).distinct shouldBe Vector(Problem.Kind.OverLimit("unstripBytes"))
    page.html should include(".mw-parser-output .a1 .a{color:red}")
    page.html should not include ".mw-parser-output .a200 .a"
    // The notice stands inside the style, as MediaWiki's does.
    val notice = "<span class=\"error\">[^<]*</span>".r
    HtmlCheck.faults(notice.replaceAllIn(page.html, "")) shouldBe empty
  }

  it should "be read soon when a page has one of them in each of many rows" in {
    val css = ".a{color:red}" * 100
    val page = render(s"$Call<b>x</b>\n" * 3000, css)
    page.html.split("<style", -1).length shouldBe 2
    page.html.split("<link", -1).length shouldBe 3000
    HtmlCheck.faults(page.html) shouldBe empty
  }
