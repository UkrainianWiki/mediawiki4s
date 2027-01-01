package ua.org.wikimedia.mediawiki4s.wikitext.html.highlight

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Limits, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.*

class HighlightSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.highlight.wiki
  private val rules =
    PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)

  private def render(
      text: String,
      templates: Map[String, String] = Map.empty,
      limits: Limits = Limits.Default
  ): Rendered =
    HtmlRenderer(
      wiki.site,
      rules,
      PageSource.of(templates.map((name, text) => PageTitle(name) -> text)),
      limits
    )
      .render(PageTitle("Приклад"), text, wiki.at)

  private def kinds(page: Rendered): Vector[Kind] = page.problems.map(_.kind)

  /** `html` as it would be without colours: the elements that Pygments makes taken away. */
  private def plain(html: String): String =
    html
      .replaceAll("</?(?:span|a)\\b[^>]*>", "")
      .replaceAll("\n(</pre>)", "$1")

  "Code in a known language" should "stand in the same frame without its colours" in {
    for one <- HtmlCases.highlightKnown.pages do
      withClue(s"${one.page.id} "):
        val ours = HtmlCases.highlightKnown.ours(one.page, one.hasMagicLinks)
        ours.html shouldBe plain(one.html)
        kinds(ours) should have size 1
  }

  it should "be told with the name that Pygments has for it" in {
    kinds(render("<syntaxhighlight lang=\"DCPU16\">a</syntaxhighlight>")) shouldBe
      Vector(Kind.NoHighlighting("asm"))
  }

  "Code that MediaWiki gives no colours" should "be no problem" in {
    val quiet = HtmlCases.highlight.pages.filterNot(one => one.page.id.startsWith("place-20"))
    for one <- quiet do
      withClue(s"${one.page.id} "):
        val told = kinds(HtmlCases.highlight.ours(one.page, one.hasMagicLinks))
        told.collect { case kind: (Kind.NoTag | Kind.NoHighlighting) => kind } shouldBe empty
  }

  "The longest code" should "be counted in bytes" in {
    def told(letter: String, count: Int) =
      kinds(render(s"<syntaxhighlight lang=\"c\">${letter * count}</syntaxhighlight>"))
    told("x", 102_400) shouldBe Vector(Kind.NoHighlighting("c"))
    told("x", 102_401) shouldBe empty
    told("é", 51_200) shouldBe Vector(Kind.NoHighlighting("c"))
    told("é", 51_201) shouldBe empty
  }

  it should "be without the blanks around it" in {
    val code = s"\n\n${"x" * 102_400}  \n"
    kinds(render(s"<syntaxhighlight lang=\"c\">$code</syntaxhighlight>")) shouldBe
      Vector(Kind.NoHighlighting("c"))
  }

  "Code past the limit of questions" should "have no colours in MediaWiki either" in {
    val limits = Limits.Default.copy(expensive = 1)
    val one = "<syntaxhighlight lang=\"c\">a</syntaxhighlight>"
    kinds(render(one * 2, limits = limits)) shouldBe
      Vector(Kind.NoHighlighting("c"), Kind.OverLimit("expensive"))
  }

  it should "not count what MediaWiki does not give to Pygments" in {
    val limits = Limits.Default.copy(expensive = 1)
    val free =
      "<syntaxhighlight lang=\"c\"></syntaxhighlight><syntaxhighlight>a</syntaxhighlight>" +
        s"<syntaxhighlight lang=\"c\">${"x" * 102_401}</syntaxhighlight>"
    kinds(render(s"$free<syntaxhighlight lang=\"c\">a</syntaxhighlight>", limits = limits)) shouldBe
      Vector(Kind.NoHighlighting("c"))
  }

  "The scripts of code" should "be there for each tag read, an empty one too" in {
    render("a").scripts shouldBe empty
    render("<syntaxhighlight /><source>a</source>").scripts shouldBe Vector("ext.pygments.view")
  }

  it should "not be those of a call that is given up" in {
    val templates = Map("Шаблон:Т" -> "<syntaxhighlight>x</syntaxhighlight>{{NUMBEROFARTICLES}}")
    render("{{Т}}", templates).scripts shouldBe empty
  }

  "Code with many signs" should "be held in the room of its page" in {
    val limits = Limits.Default.copy(includeBytes = 50)
    for attribute <- Vector("", " inline") do
      // Each `&` is five characters in HTML.
      val page = render(s"<source$attribute>${"&" * 400}</source>" * 2, limits = limits)
      withClue(s"'$attribute' "):
        kinds(page).distinct shouldBe Vector(Kind.OverLimit("includeBytes"))
  }
