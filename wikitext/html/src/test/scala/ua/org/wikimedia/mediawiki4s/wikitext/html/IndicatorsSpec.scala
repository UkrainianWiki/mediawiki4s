package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

class IndicatorsSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.indicators.wiki

  private val texts = Map(
    "Модуль:Незнане" ->
      """local p = {}
        |function p.a(frame)
        |  frame:extensionTag('indicator', 'x', {name = 'a'})
        |  return mw.wikibase.getEntityIdForCurrentPage()
        |end
        |return p""".stripMargin,
    "Є" -> "a"
  ).map((name, text) => PageTitle(name) -> text)

  private def render(
      text: String,
      source: PageSource = PageSource.of(texts, wiki.site.syntax),
      limits: Limits = Limits.Default,
      site: ExpansionSite = wiki.site
  ): Rendered =
    HtmlRenderer(
      site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
        .copy(maps = Some(HtmlCases.Maps)),
      source,
      limits,
      LuaModules()
    ).render(PageTitle("Приклад"), text, wiki.at)

  "An indicator" should "be beside the page" in {
    val page = render("a<indicator name=\"b\">''c''</indicator>")
    page.html shouldBe "<p>a\n</p>"
    page.indicators shouldBe Vector(Indicator("b", "<i>c</i>"))
    page.problems shouldBe empty
  }

  it should "not be there when the call that gave it is given up" in {
    val page = render("{{#invoke:Незнане|a}}<indicator name=\"b\">y</indicator>")
    page.problems should not be empty
    page.indicators shouldBe Vector(Indicator("b", "y"))
  }

  it should "stand again when the one in its place is given up" in {
    val page = render("<indicator name=\"a\">y</indicator>{{#invoke:Незнане|a}}")
    page.indicators shouldBe Vector(Indicator("a", "y"))
  }

  it should "have its links asked about with those of the page" in {
    val asked = mutable.ArrayBuffer.empty[Vector[PageTitle]]
    val known = PageSource.of(texts, wiki.site.syntax)
    val source = new PageSource:
      export known.{exist, pages}
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        asked += titles
        known.linked(titles)
    val page = render("[[Є]]<indicator name=\"b\">[[Є]] [[Є 2]]</indicator> [[Є 3]]", source)
    asked.map(_.map(_.value).toSet).toVector shouldBe Vector(Set("Є", "Є 2", "Є 3"))
    page.links.map(_.value) should contain theSameElementsAs Vector("Є", "Є 2", "Є 3")
  }

  it should "tell what it lacks at its own place" in {
    val text = "a <indicator name=\"b\"><poem>c</poem></indicator> d"
    render(text).problems.map(one => one.kind -> one.call.in(text)) shouldBe
      Vector(
        Problem.Kind.NoTag("poem") -> "<indicator name=\"b\"><poem>c</poem></indicator>"
      )
  }

  it should "have the headings that a page has" in {
    render("<indicator name=\"b\">\n== c ==\n__TOC__</indicator>").indicators.map(_.html) shouldBe
      Vector("<div class=\"mw-heading mw-heading2\"><h2 id=\"c\">c</h2></div>\n")
  }

  it should "have nothing in it that harms" in {
    val texts = Vector(
      "<script>alert(1)</script>",
      "<img src=x onerror=alert(1)>",
      "</div></span></indicator><b>",
      "<b><i>x</b></i><div>",
      "[javascript:alert(1) a]",
      "{{#tag:indicator|<b onclick=\"a\">|name=c}}",
      "<mw:editsection page=\"a\" section=\"1\">b</mw:editsection>",
      "\n== a ==\n== b ==\n__TOC__",
      "\u007f'\"`UNIQ--indicator-00000000-QINU`\"'\u007f"
    )
    for text <- texts do
      val page = render(s"<indicator name=\"b\">$text</indicator>x")
      withClue(text):
        (page.html +: page.indicators.map(_.html)).flatMap(HtmlCheck.faults) shouldBe empty
  }

  it should "keep its name as text" in {
    render("<indicator name='&lt;b&gt;&quot;[[Є]]'>x</indicator>").indicators shouldBe
      Vector(Indicator("<b>\"[[Є]]", "x"))
  }

  it should "lose the blanks around its name" in {
    render("<indicator name=\"&#32;a&#32;\">x</indicator>").indicators.map(_.name) shouldBe Vector(
      "a"
    )
  }

  it should "have its maps whole" in {
    val map = "<mapframe latitude=1 longitude=2 zoom=3 width=100 height=100>" +
      """{"type":"Feature","geometry":null,"properties":{"title":"x"}}</mapframe>"""
    val inPage = render(map).html
    inPage should include regex "_[0-9a-f]{40}"
    render(s"<indicator name=a>$map</indicator>").indicators.map(_.html.trim) shouldBe
      Vector(inPage.trim)
  }

  it should "tell that its formatting begins again too often" in {
    val tags = (1 to 1000).map(n => s"<i id=\"$n\">").mkString + "a\n\n" * 1000
    render(s"<indicator name=a>$tags</indicator>").problems.map(_.kind) shouldBe
      Vector(Problem.Kind.OverLimit("formatting"))
  }

  "An indicator without a name" should "show a message whose links are not the page's" in {
    val message = Map(IndicatorMessages.NoName -> "a [[Є]] b")
    val site = wiki.site.copy(messages = wiki.site.messages ++ message)
    val page = render("<indicator>x</indicator>[[Є 2]]", site = site)
    page.html should include("title=\"Є\"")
    page.links.map(_.value) shouldBe Vector("Є 2")
  }

  /** So many letters that two of them are held with these limits, and three are not. */
  private val long = "n" * 1500
  private val held = Limits.Default.copy(includeBytes = 200)

  private def templates(texts: (String, String)*): PageSource =
    PageSource.of(texts.map((name, text) => PageTitle(s"Шаблон:$name") -> text).toMap)

  private val TooLong = Vector(Problem.Kind.OverLimit("includeBytes"))

  "The texts beside a page" should "not be held without a bound" in {
    val indicator = "<indicator name=a>{{{1}}}</indicator>"
    val map = "<maplink latitude=1 longitude=2 zoom=3 text=\"{{{1}}}\"/>"
    val place = "{{#coordinates:1|2|name={{{1}}}}}"
    val call = s"{{T|$long}}"
    for text <- Vector(indicator * 3, map * 3, indicator + map + place) do
      val page = render(call, templates("T" -> text), held)
      withClue(text):
        page.html should include(call)
        page.indicators shouldBe empty
        page.coordinates shouldBe empty
        page.problems.map(_.kind).distinct shouldBe TooLong
    render(call, templates("T" -> (indicator + map)), held).indicators should have size 1
  }

  they should "leave a tag of the page itself as it is written" in {
    val indicator = s"<indicator name=a><b>$long</b></indicator>"
    val page = render(indicator * 3, limits = held)
    page.indicators.map(_.html) shouldBe Vector(s"<b>$long</b>")
    page.html should include(s"&lt;indicator name=a&gt;&lt;b&gt;$long")
    page.problems.map(_.kind) shouldBe TooLong
    // What such a tag has read before is not kept.
    val inside = "<indicator name=b>{{#tag:indicator|y|name=c}}" + long + "</indicator>"
    render(indicator * 2 + inside, limits = held).indicators.map(_.name) shouldBe Vector("a")
    val data = s"""{"type":"Feature","geometry":null,"properties":{"title":"''a'' $long"}}"""
    val map = s"<maplink latitude=1 longitude=2 zoom=3 text=x>$data</maplink>"
    val maps = render(map * 3, limits = held)
    maps.html should include("&lt;maplink latitude=1")
    maps.problems.map(_.kind) shouldBe TooLong
  }

  they should "not count when their call is given up" in {
    val lost = s"{{#if:{{#invoke:Довге|a}}{{#invoke:Незнане|a}}|a}}"
    val source = PageSource.of(
      texts + (PageTitle("Модуль:Довге") ->
        s"""local p = {}
           |function p.a(frame)
           |  return frame:extensionTag('indicator', '$long', {name = 'z'})
           |end
           |return p""".stripMargin),
      wiki.site.syntax
    )
    val page = render(lost + s"<indicator name=a>$long</indicator>" * 2, source, held)
    page.indicators.map(_.name) shouldBe Vector("a")
    page.html should not include "&lt;indicator"
  }

  "The places of a page" should "have no marks of tags, whatever the case of these" in {
    val tag = "<ref>x</ref>"
    val text = s"{{#coordinates:1|2|name=a$tag|type=b$tag|globe=c$tag}}"
    val site = HtmlCases.indicators.wiki.site
    render(text, site = site).coordinates.map(one => (one.name, one.kind, one.globe)) shouldBe
      Vector((Some("a"), Some("b"), "c"))
  }

  "A hundred thousand indicators" should "be read in a time that grows with them" in {
    val many = (1 to 100_000).map(n => s"<indicator name=$n>x</indicator>").mkString
    render(many).indicators.size shouldBe 100_000
    val same = "<indicator name=a>x</indicator>" * 100_000
    render(same).indicators shouldBe Vector(Indicator("a", "x"))
  }

  private def nested(depth: Int): String =
    if depth == 0 then "x" else s"{{#tag:indicator|${nested(depth - 1)}|name=n$depth}}"

  "Indicators in one another" should "stand side by side, the innermost first" in {
    render(nested(20)).indicators.map(_.name) shouldBe (1 to 20).map(n => s"n$n").toVector
  }
