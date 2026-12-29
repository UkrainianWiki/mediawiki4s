package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Limits, LinkedPage, PageSource, Problem}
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
      source: PageSource = PageSource.of(texts, wiki.site.syntax)
  ): Rendered =
    HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      source,
      Limits.Default,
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
