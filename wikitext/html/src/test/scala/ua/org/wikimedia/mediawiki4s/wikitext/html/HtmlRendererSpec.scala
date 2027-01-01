package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind.*

/** What a page's HTML comes with: what is not as MediaWiki has it, with its place, and what the
  * page asked for.
  */
class HtmlRendererSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.saved.wiki
  private val Title = PageTitle("Приклад")

  private val texts = Map(
    "Шаблон:A" -> "b",
    "Шаблон:Links" -> "[[Y]] [[Є]] [[Файл:c.jpg]]",
    "Шаблон:Tag" -> "a<hiero>b</hiero>",
    "Шаблон:Nested" -> "{{#tag:pre|<hiero>a</hiero>}}",
    "Шаблон:Long poem" -> s"<poem>${":a\n" * 350_000}</poem>",
    "Є" -> "a"
  ).map((name, text) => PageTitle(name) -> text)

  /** Knows its pages, and nothing of any other. */
  private object Source extends PageSource:
    private val all = PageSource.of(texts)
    private def here(titles: Vector[PageTitle]) = titles.filter(texts.contains)
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = all.pages(here(titles))
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = all.exist(here(titles))
    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      all.linked(here(titles))

  private def render(text: String, limits: Limits = Limits.Default): Rendered =
    HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      Source,
      limits
    )
      .render(Title, text, wiki.at)

  /** The kinds of a page's problems, each with the text that stands at its place. */
  private def told(text: String): Vector[(Problem.Kind, String)] =
    render(text).problems.map(one => one.kind -> one.call.in(text))

  "A call that is not supported" should "be shown and not read" in {
    val text = "{|\n| {{#invoke:P1|[[a]]<b>}} || c\n|}"
    val page = render(text)
    page.html should include("{{#invoke:P1|[[a]]&lt;b&gt;}}</span>")
    page.html should include("c\n</td>")
    page.links shouldBe empty
    page.problems.map(one => one.kind -> one.call.in(text)) shouldBe
      Vector(NoFunction("invoke") -> "{{#invoke:P1|[[a]]<b>}}")
  }

  it should "leave its table whole when it stands among attributes" in {
    val page = render("{| class=\"{{#invoke:P1}}\"\n| a\n|}")
    page.html should include("<table")
    page.html should include("a\n</td>")
    page.html should not include "UNIQ"
  }

  "The address of a file" should "be written by the rules of the page, when the site has none" in {
    val cases = HtmlCases.fileAddresses
    val one = cases.pages.head
    HtmlRenderer(
      cases.wiki.site.copy(files = None),
      PageRules(cases.wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      one.page.source
    ).render(PageTitle(one.page.title), one.page.text, cases.wiki.at).html shouldBe one.html
  }

  "A problem of a link" should "have the call that gave the link" in {
    told("{{A}} {{Links}} {{A}}") shouldBe Vector(
      PageNotKnown(PageTitle("Y")) -> "{{Links}}",
      NoFile(FileName("C.jpg")) -> "{{Links}}"
    )
  }

  it should "have what stands between two calls when the link stands there" in {
    told("{{A}} [[X]] {{A}} [[Є]]") shouldBe Vector(PageNotKnown(PageTitle("X")) -> " [[X]] ")
  }

  it should "be told for each of its places" in {
    told("[[Y]] {{Links}}").collect { case (PageNotKnown(_), place) => place } shouldBe
      Vector("[[Y]] ", "{{Links}}")
  }

  it should "have the whole page when its place is not certain" in {
    val text = "<b title=\"[[a]]\">c</b> {{Links}}"
    told(text).map((_, place) => place).distinct shouldBe Vector(text)
  }

  it should "know the place of a link after files with links in their captions" in {
    told("[[Файл:a.jpg|b [[Є]] [[Є]]]] {{A}} [[X]]").last shouldBe
      PageNotKnown(PageTitle("X")) -> " [[X]]"
    told("{{A}}[[Файл:a.jpg|b {{Links}}]]").last shouldBe
      NoFile(FileName("C.jpg")) -> "{{Links}}"
  }

  "A tag that is not supported" should "be told with its place" in {
    told("{{A}}<score>a</score>{{Tag}}<nowiki>a</nowiki><pre>b</pre>") shouldBe
      Vector(NoTag("score") -> "<score>a</score>", NoTag("hiero") -> "{{Tag}}")
    told("{{#tag:pre|<hiero>a</hiero>}}").map((kind, _) => kind) shouldBe
      Vector(NoTag("hiero"))
    val twice = "{{Nested}} {{Nested}}"
    render(twice).problems.map(one => (one.call.start, one.call.end)) shouldBe
      Vector((0, 10), (11, 21))
  }

  "A gallery" should "show the name of a file that is not known, and tell it with its place" in {
    val gallery = "<gallery>\nA''.jpg|b [[X]]\nA''.jpg\n</gallery>"
    val text = s"{{A}}$gallery"
    told(text) should contain theSameElementsAs Vector(
      PageNotKnown(PageTitle("X")) -> gallery,
      NoFile(FileName("A''.jpg")) -> gallery
    )
    render(text).html should include("<span class=\"mw4s-unsupported\">A''.jpg</span></div>")
  }

  it should "tell a tag in its captions" in {
    told("<gallery>\nA.jpg|<hiero>b</hiero>\n</gallery>").map((kind, _) => kind) should
      contain theSameElementsAs Vector(NoFile(FileName("A.jpg")), NoTag("hiero"))
  }

  it should "have the many files and tags in it soon" in {
    val lines = (1 to 20_000).map(n => s"A$n.jpg|b [[X]]<ref>c</ref>").mkString("\n")
    Soon.within(20.seconds)(render(s"<gallery>\n$lines\n</gallery>").problems.size) should
      be > 20_000
  }

  "A picture" should "be as large as it is when it is upright without an end" in {
    def shown(upright: String) =
      val name = FileName("Example.jpg")
      val file = FileFacts(name, "local", 400, 300, "image/jpeg", 1000, 0, None, Set.empty)
      val text = s"[[Файл:Example.jpg|thumb|upright=$upright|c]]"
      val page = PageCase("", "Приклад", text, Map.empty, Map(name -> file))
      HtmlCases.pictures.ours(page, hasMagicLinks = true).html
    val sized = "width=\"[0-9]+\" height=\"[0-9]+\"".r
    val whole = sized.findFirstIn(shown("1000"))
    whole shouldBe Some("width=\"400\" height=\"300\"")
    for upright <- Vector("1e18", "1e308", "1e999", "9" * 5000) do
      withClue(upright.take(9))(sized.findFirstIn(shown(upright)) shouldBe whole)
  }

  "Galleries with two others in each line" should "be made soon" in {
    val deep = (1 to 40).foldLeft("a")((inside, _) => s"{{Twice|$inside}}")
    val pages = PageSource.of(
      Map(PageTitle("Шаблон:Twice") -> "{{#tag:gallery|A.jpg{{!}}{{{1}}}{{{1}}}}}")
    )
    val renderer =
      HtmlRenderer(
        wiki.site,
        PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
        pages
      )
    Soon.within(20.seconds)(renderer.render(Title, deep, wiki.at).problems.size) should be > 0
  }

  "Tags with two others in each" should "be told soon" in {
    val deep = (1 to 40).foldLeft("<hiero/>"): (inside, _) =>
      s"{{Twice|$inside}}"
    val pages = PageSource.of(
      Map(PageTitle("Шаблон:Twice") -> "{{#tag:pre|{{{1}}}{{{1}}}}}")
    )
    val renderer =
      HtmlRenderer(
        wiki.site,
        PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
        pages
      )
    Soon.within(20.seconds)(renderer.render(Title, deep, wiki.at).problems.size) should be > 0
  }

  "Tags too deep in one another" should "be told" in {
    val deep = (1 to 30).foldLeft("a")((inside, _) => s"{{#tag:pre|$inside}}")
    render(deep).problems.map(_.kind).distinct shouldBe Vector(OverLimit("unstripDepth"))
  }

  "Too much text in tags" should "be told" in {
    val page = render(
      "<nowiki>aaaa</nowiki>" * 3,
      Limits.Default.copy(unstripBytes = 9)
    )
    page.problems.map(_.kind).distinct shouldBe Vector(OverLimit("unstripBytes"))
  }

  "A page with many galleries" should "be whole with the large limits" in {
    val line = s"A.jpg|${"a" * 200}\n"
    val text = s"<gallery>\n${line * 1000}</gallery>\n" * 25
    render(text).problems.map(_.kind) should contain(OverLimit("unstripBytes"))
    val page = render(text, Limits.Large)
    page.problems.map(_.kind).distinct shouldBe Vector(NoFile(FileName("A.jpg")))
    "<li class=\"gallerybox\"".r.findAllIn(page.html).size shouldBe 25_000
  }

  "Templates with ten others in each" should "be stopped soon with the large limits" in {
    val pages = (1 to 12).map(n => PageTitle(s"Шаблон:T$n") -> s"{{T${n + 1}}}" * 10).toMap ++
      Map(PageTitle("Шаблон:T13") -> "a" * 1000)
    val renderer = HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      PageSource.of(pages),
      Limits.Large
    )
    val page = Soon.within(60.seconds)(renderer.render(Title, "{{T1}}", wiki.at))
    page.problems.map(_.kind) should contain(OverLimit("includeBytes"))
  }

  "Formatting that begins again too often" should "be told" in {
    render("<b><i>a\n\n").problems shouldBe empty
    render((1 to 1000).map(n => s"<i id=\"$n\">").mkString + "a\n\n" * 1000).problems
      .map(_.kind) shouldBe
      Vector(OverLimit("formatting"))
  }

  "What a page asked for" should "have its links" in {
    val page = render("{{Links}} {{Немає}} [[:Файл:d.jpg]]")
    page.used.pages.keySet shouldBe Set(PageTitle("Шаблон:Links"))
    page.used.askedFor should contain allOf (PageTitle("Y"), PageTitle("Є"))
    page.used.notKnown should contain allOf (PageTitle("Y"), PageTitle("Шаблон:Немає"))
    page.used.notKnown should not contain PageTitle("Є")
  }

  it should "tell a file that is not known, and not its page, which is missing" in {
    val source = PageSource.of(Map.empty)
    val used = HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      source
    )
      .render(Title, "[[:Файл:D.jpg]]", wiki.at)
      .used
    used.notKnown.map(_.value.dropWhile(_ != ':')) shouldBe Set(":D.jpg")
    used.notKnown should not contain PageTitle("Файл:D.jpg")
    used.askedFor should contain(PageTitle("Файл:D.jpg"))
  }

  "A page" should "give its headings, categories, links and switches" in {
    val page = render(
      "== a ==\n__NOTOC__[[Категорія:B|c<nowiki/>]] [[Є]] [[de:D#e]] [http://example.org f]" +
        "{{DISPLAYTITLE:приклад}}{{DEFAULTSORT:g<nowiki/>}}"
    )
    page.headings shouldBe Vector(Heading(2, "a", "a"))
    page.categories.map(one => one.name.value -> one.sortKey) shouldBe Vector("B" -> Some("c"))
    page.links.map(_.value) shouldBe Vector("Є")
    page.languageLinks.map(one => (one.prefix, one.title.value, one.section)) shouldBe
      Vector(("de", "D", Some("e")))
    page.webLinks shouldBe Vector("http://example.org")
    page.switches shouldBe Set("notoc")
    page.displayTitle shouldBe Some("приклад")
    page.defaultSort shouldBe Some("g")
    page.problems shouldBe empty
  }

  "The character of number 0" should "not be there" in {
    render("<\u0000b>a").html shouldBe render("<b>a").html
  }

  "What stands for MediaWiki's marks" should "never come from a page" in {
    val mark = "\u007f'\"`UNIQ--nowiki-00000000-QINU`\"'\u007f"
    render(s"$mark<nowiki>a</nowiki>").html should not include "\u007f"
    val message = wiki.site.copy(messages = wiki.site.messages + ("red-link-title" -> mark))
    val page =
      HtmlRenderer(
        message,
        PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
        PageSource.of(Map.empty)
      )
        .render(Title, "[[a]]<nowiki><b></nowiki>", wiki.at)
    page.html should not include "\u007f"
  }

  "A title that no page can have" should "still give a page" in {
    HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      Source
    )
      .render(PageTitle("[<b>"), "{{PAGENAME}} [[/a]]", wiki.at)
      .html should startWith("<p>")
  }

  "Poems that would be too long" should "be told before they are made" in {
    val page = Soon.within(20.seconds)(render("{{Long poem}}" * 40))
    page.problems should have size 40
  }

  "Many problems" should "be told soon" in {
    val text = "{{A}}[[X]]<hiero/>" * 50_000
    Soon.within(20.seconds)(render(text).problems.size) shouldBe 100_000
  }
