package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.*

/** What the saved pages do not show of maps. */
class MapsSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.maps.wiki

  /** Knows which pages are there, and what it was asked for. */
  private class Knowing(there: String*) extends PageSource:
    val asked: mutable.ArrayBuffer[Vector[String]] = mutable.ArrayBuffer.empty
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      asked += titles.map(_.value)
      titles
        .map(title =>
          title -> (if there.contains(title.value) then LinkedPage.Page else LinkedPage.Missing)
        )
        .toMap

  private def rendered(
      text: String,
      source: PageSource = Knowing(),
      maps: Option[MapRules] = Some(HtmlCases.Maps)
  ): Rendered =
    val rules = PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
    HtmlRenderer(wiki.site, rules.copy(maps = maps), source)
      .render(PageTitle("Приклад"), text, wiki.at)

  private def titled(title: String) =
    s"""<maplink text=x>{"type":"Feature","geometry":null,"properties":{"title":"$title"}}</maplink>"""

  private def marker(symbol: String, text: String = "") =
    s"""<maplink $text>{"type":"Feature","geometry":null,"properties":{"marker-symbol":"$symbol"}}</maplink>"""

  private val Ids = "_[0-9a-f]{40}".r

  private def idOf(page: Rendered) = Ids.findFirstIn(page.html)

  "The links of a page and of the titles of its maps" should "be asked for together" in:
    val source = Knowing("А")
    val page = rendered(
      s"[[а]] ${titled("[[б]]")} <maplink text='[[в]]' latitude=1 longitude=2/> ${titled("[[г]]")}",
      source
    )
    // The texts of tags are read before the page's own
    source.asked.toVector shouldBe Vector(Vector("Б", "В", "Г", "А"))
    page.links.map(_.value) shouldBe Vector("Б", "В", "Г", "А")
    page.problems shouldBe empty

  "The id of a map" should "tell whether the pages of its titles are there" in:
    val text = titled("[[б]]")
    idOf(rendered(text, Knowing())) should not be idOf(rendered(text, Knowing("Б")))

  "A map of a call that is given up" should "not be counted" in:
    val template = Map(PageTitle("Шаблон:G") -> s"${marker("-number")}{{NUMBEROFARTICLES}}")
    val source = new Knowing():
      override def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        titles
          .flatMap(title => template.get(title).map(title -> PageAnswer.Found(_, None)))
          .toMap
    rendered(s"{{G}} ${marker("-number")}", source).html should include(">1</a>")

  "A wiki without maps" should "show their tags as they are written" in:
    val text = s"${marker("-number")} <mapframe width=1 height=1/>"
    val page = rendered(text, maps = None)
    page.problems.map(_.kind) shouldBe Vector(NoTag("maplink"), NoTag("mapframe"))
    page.html should (include("&lt;maplink") and include("&lt;mapframe"))

  "Data that are no GeoJSON" should "be told as a problem with the message" in:
    val page = rendered("a <mapframe width=1 height=1>{\"type\":\"x\"}</mapframe>")
    page.problems.map(_.kind) shouldBe Vector(MapErrors)
    page.html should (include("mw-kartographer-error") and not include "error-log")

  it should "be no problem when something else is wrong" in:
    rendered("<mapframe width=1 height=1>{</mapframe><maplink zoom=x/>").problems shouldBe empty

  "What a title shows that is not here" should "be told" in:
    rendered(titled("<score>x</score>")).problems.map(_.kind) shouldBe Vector(NoTag("score"))

  "A title that leads to a page nobody knows about" should "be told as a problem" in:
    val silent = new Knowing():
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] = Map.empty
    rendered(s"[[а]] ${titled("[[б]]")}", silent).problems.map(_.kind).toSet shouldBe
      Set(PageNotKnown(PageTitle("А")), PageNotKnown(PageTitle("Б")))

  "The messages of maps" should "all be known to the wikis that have maps" in:
    for cases <- Vector(HtmlCases.maps, HtmlCases.englishMaps) do
      val known = cases.wiki.site.messages.keySet
      MapMessages.Keys.filterNot(known) shouldBe empty

  they should "be all that a map asks for" in:
    val messages = wiki.site.messages.filter((key, _) => ExpansionSite.MessageKeys.contains(key))
    val cases = HtmlCases.maps.copy(wiki = wiki.copy(site = wiki.site.copy(messages = messages)))
    val asked = cases.pages.flatMap: one =>
      cases
        .ours(one.page, one.hasMagicLinks, one.references, one.styles, one.maps, one.revision)
        .problems
        .map(_.kind)
        .collect { case MessageNotKnown(key) => key }
    asked shouldBe empty

  "Two footnotes of one name" should "be the same only when their maps are" in:
    def named(inside: String) = s"{{#tag:ref|$inside|name=a}}"
    def twice(inside: String) = rendered(named(inside) * 2).html
    twice(marker("a", "text=x")) should not include "cite-error"
    twice(marker("-number")) should include("cite-error")

  they should "be the same when their maps have the same fault" in:
    val page = rendered("{{#tag:ref|<maplink zoom=x/>|name=a}}" * 2 + "<references/>")
    page.html should (include("mw-kartographer-error") and not include "cite-error")

  "A map in the title of another one" should "be in the data of that one" in:
    def ids(symbol: String) =
      val inside = new Knowing():
        override def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
          titles.map(_ -> PageAnswer.Found(marker(symbol, "text=y"), None)).toMap
      val page = rendered(titled("{{T}}"), inside)
      page.html should not include "\u007f"
      Ids.findAllIn(page.html).toVector.distinct
    // Only the outer one is shown: its title is no text of the page.
    ids("a") should have size 1
    ids("a") shouldBe ids("a")
    ids("a") should not be ids("b")

  "A formula in the title of a map" should "be in its data" in:
    def ids(formula: String) =
      val page = rendered(titled(s"<math>$formula</math>"))
      page.html should not include "\u007f"
      Ids.findAllIn(page.html).toVector.distinct
    ids("x") should have size 1
    ids("x") shouldBe ids("x")
    ids("x") should not be ids("y")

  "A formula in the words of a map" should "be shown" in:
    val page = rendered("{{#tag:maplink||text=<math>x</math>|latitude=1|longitude=2}}")
    page.html should (include("<math") and not include "\u007f")
    page.problems shouldBe empty

  "What a page writes into a map" should "stay in its attribute" in:
    val bad = "&quot;&gt;&lt;script&gt;x&lt;/script&gt;&quot; onload=&quot;x"
    val page = rendered(
      s"""<mapframe width=9 height=9 latitude=1 longitude=1 alt="$bad" text="$bad"/>""" +
        s"""<maplink text="$bad" class="$bad"/><maplink lang="$bad" mapstyle="$bad"/>""" +
        """<mapframe width=9 height=9>{"type":"ExternalData","service":"geoshape","query":"\"><script>"}</mapframe>"""
    )
    HtmlCheck.faults(page.html) shouldBe empty
    page.html should not include "<script"

  it should "stay there in the name of a group and in a colour too" in:
    val rules = HtmlCases.Maps.copy(groups = true, markerColours = true)
    for bad <- Vector("\"><script>", "a&groups=b", "a&quot;,&quot;b", "'", "a|b", "a%22", "\u007f")
    do
      val size = "width=9 height=9 latitude=1 longitude=1"
      val page = rendered(
        s"""<mapframe $size group='$bad'/><mapframe $size show='x,$bad'/>""" +
          s"""<maplink>{"type":"Feature","geometry":null,"properties":{"marker-symbol":"-number",""" +
          s""""marker-color":""" + ujson.write(s"fff;$bad") + "}}</maplink>",
        maps = Some(rules)
      )
      withClue(page.html):
        HtmlCheck.faults(page.html) shouldBe empty
        page.html should (not include "<script" and not include "data-overlays=\"[&quot;a")
        page.html should not include "background-color"

  "A list of ten thousand groups" should "be shown in full" in:
    val names = Vector.tabulate(10_000)(number => s"g$number")
    val rules = HtmlCases.Maps.copy(groups = true)
    val asked = s"<mapframe width=9 height=9 show='${names.mkString(" , ")}'/>"
    rendered(asked, maps = Some(rules)).html should include("&quot;g9999&quot;]")

  "A page of ten thousand markers" should "be shown" in:
    val one =
      """{"type":"Feature","geometry":{"type":"Point","coordinates":[1,2]},"properties":{"title":"[[а]]","marker-symbol":"-number"}}"""
    val page =
      rendered(s"<mapframe width=9 height=9>[${Vector.fill(10_000)(one).mkString(",")}]</mapframe>")
    idOf(page) shouldBe defined

  "Data in one another a hundred thousand deep" should "be an error of the page" in:
    val deep = "[" * 100_000
    rendered(s"<maplink>$deep</maplink>").html should include("mw-kartographer-error")
