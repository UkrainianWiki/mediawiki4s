package ua.org.wikimedia.mediawiki4s.wikitext.html.math

import java.util.regex.Pattern

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.text.TextRules
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula

/** What [[HtmlCases.formulas]] cannot tell: where ours is otherwise, and what it lacks. */
class FormulasInPagesSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.formulas.wiki

  private def renderer(
      templates: Map[String, String] = Map.empty,
      limits: Limits = Limits.Default,
      site: ExpansionSite = wiki.site
  ): HtmlRenderer = HtmlRenderer(
    site,
    PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
    PageSource.of(templates.map((name, text) => PageTitle(name) -> text), wiki.site.syntax),
    limits,
    LuaModules()
  )

  private def render(text: String): Rendered =
    renderer().render(PageTitle("Приклад"), text, wiki.at)

  private def formula(tex: String): String = Formula.mathMl(tex).fold(_.toString, identity)

  "The name of a heading" should "have the words of its formula" in {
    val page = render("== a <math>\\frac{b}{c} < d</math> ==\n== a <math>\\frac{b}{c}<d</math> ==")
    page.headings.map(_.anchor) shouldBe Vector("a_bc<d", "a_bc<d_2")
    page.headings.map(_.text) shouldBe Vector.fill(2)(s"a ${formula("\\frac{b}{c} < d")}")
    HtmlCheck.faults(page.html) shouldBe empty
  }

  it should "be so in the contents box and in the links for editing" in {
    val text = (1 to 4).map(n => s"== <math>x_$n</math> ==\n").mkString
    val page = render(text)
    val view = PageView.Default
    val html = renderer().viewed(page, view)
    html.split(Pattern.quote(formula("x_1")), -1).length - 1 shouldBe 2
    html should include("href=\"#x1\"")
    html should not include "\u007f"
  }

  "A formula in a title" should "be its words, as Parsoid has it" in {
    render("<span title=\"a<math>\\frac{x}{y}</math>b\">c</span> <math>y</math>").html shouldBe
      s"<p><span title=\"axyb\">c</span> ${formula("y")}\n</p>"
    // An error is told there too.
    render("<span title='a<math>\\foo\"'</math>b'>c</span>").html should not include "\u007f"
  }

  it should "stay a text" in {
    val page = render("<span title=\"<math>\\text{'}\\&<\\text{= a}</math>\">c</span>")
    page.html shouldBe "<p><span title=\"&#039;&amp;&lt;= a\">c</span>\n</p>"
    HtmlCheck.faults(page.html) shouldBe empty
  }

  "A formula in another attribute" should "leave nothing there" in {
    // Nobody looks whether the words of a formula may stand in a style.
    render("<span style=\"color:<math>red</math>\">c</span>").html should not include "red"
    render("<span class=\"a<math>b</math>\" id=\"d<math>e</math>\">c</span>").html shouldBe
      "<p><span class=\"a\" id=\"d\">c</span>\n</p>"
  }

  "A formula in an indicator" should "be shown" in {
    render("<indicator name=\"a\"><math>x</math></indicator>").indicators shouldBe
      Vector(Indicator("a", formula("x")))
  }

  "A formula in a poem" should "be shown" in {
    val page = render("<poem>\na <math>x</math>\nb\n</poem>")
    page.html should (include("<div class=\"poem\">") and include(s"a ${formula("x")}<br />"))
    page.problems shouldBe empty
  }

  "Two footnotes of one name" should "be the same only when their formulas are" in {
    def named(tex: String) = s"{{#tag:ref|<math>$tex</math>|name=a}}"
    render(named("x") * 2 + "<references/>").html should not include "cite-error"
    render(named("x") + named("y") + "<references/>").html should include("cite-error")
  }

  "A formula of a call that is given up" should "not hinder the same one in the page" in {
    val templates = Map("Шаблон:G" -> "<math>x</math>{{NUMBEROFARTICLES}}")
    val page = renderer(templates).render(PageTitle("Приклад"), "{{G}} <math>x</math>", wiki.at)
    page.html shouldBe s"<p>${CoreTags.unsupported("{{G}}")} ${formula("x")}\n</p>"
  }

  "The steps of formulas in calls that are given up" should "count for the page" in {
    // They were made, so a page could ask for any number of them.
    val long = "<math chem>\\pu{a//b//c//d//e//f}</math>"
    val templates = Map("Шаблон:G" -> (long * 40 + "{{NUMBEROFARTICLES}}"))
    val page = renderer(templates).render(PageTitle("Приклад"), ("{{G}}" * 2 + long) * 4, wiki.at)
    page.problems.map(_.kind) should contain(Kind.OverLimit("formula-steps"))
    render(long * 4).problems shouldBe empty
  }

  "Chemistry" should "be the same by each of its tags" in {
    val water = Formula
      .mathMl("\\ce{H2O}", Formula.Options(isChemistry = true))
      .fold(_.toString, identity)
    Vector("<chem>H2O</chem>", "<ce>H2O</ce>", "<math chem>\\ce{H2O}</math>").foreach: tag =>
      val page = render(s"a $tag")
      withClue(tag):
        page.html shouldBe s"<p>a $water\n</p>"
        page.problems shouldBe empty
  }

  it should "be shown as it is written, with a problem, where MediaWiki shows no page" in {
    for (tag, name) <- Vector(
        "<chem>A_ж</chem>" -> "chem",
        "<ce>A_ж</ce>" -> "ce",
        "<math chem>\\ce{A_ж}</math>" -> "math"
      )
    do
      val page = render(s"a $tag b")
      withClue(tag):
        page.html shouldBe s"<p>a ${CoreTags.unsupported(tag)} b\n</p>"
        page.problems.map(_.kind) shouldBe Vector(Kind.NoTag(name))
  }

  it should "have the invisible A of its numbers in names and titles, as Parsoid has it" in {
    render("== <chem>H2O</chem> ==").headings.map(_.anchor) shouldBe Vector("HA2O")
    render("<span title=\"a<chem>H2O</chem>b\">c</span>").html shouldBe
      "<p><span title=\"aHA2Ob\">c</span>\n</p>"
  }

  it should "tell of an item and of a tag within it as other formulas do" in {
    render("<chem qid=\"Q1\">H2</chem>").problems.map(_.kind) shouldBe Vector(Kind.NoFormulaLinks)
    val page = render("{{#tag:chem|<nowiki>H2</nowiki>}}")
    page.html should include("texerror")
    page.html should not include "\u007f"
    page.problems shouldBe empty
  }

  it should "be bounded as other formulas are" in {
    val page = render("<chem>" + "{" * 90 + "}" * 90 + "</chem>")
    page.html should include(CoreTags.NotSupported)
    page.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("formula-depth"))
  }

  "A formula with qid" should "tell that it has no links where nothing is known of items" in {
    val page = render("<math qid=\"Q1\">x</math>")
    page.html shouldBe s"<p>${formula("x")}\n</p>"
    page.problems.map(_.kind) shouldBe Vector(Kind.NoFormulaLinks)
  }

  "An error that MediaWiki shows too" should "be no problem" in {
    render("<math>\\foo</math>").problems shouldBe empty
  }

  it should "be in English with a problem when the wiki's words are not known" in {
    val site = wiki.site.copy(messages = wiki.site.messages -- MathMessages.Keys)
    val page = renderer(site = site).render(PageTitle("Приклад"), "<math>\\foo</math>", wiki.at)
    page.html should include("Failed to parse (unknown function &quot;\\foo&quot;): ")
    page.problems.map(_.kind) should contain theSameElementsAs Vector(
      Kind.MessageNotKnown(MathMessages.Failure),
      Kind.MessageNotKnown(MathMessages.UnknownFunction)
    )
  }

  "A formula past the limits" should "be shown as it is written, with a problem" in {
    val deep = "<math>" + "{" * 1000 + "</math>"
    val page = render(deep)
    page.html should include(CoreTags.NotSupported)
    page.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("formula-depth"))
  }

  "Formulas of a template" should "be bounded together" in {
    val limits = Limits.Default.copy(includeBytes = 200)
    val long = "n" * 1500
    val page = renderer(Map("Шаблон:Т" -> "{{#tag:math|{{{1}}}}}" * 3), limits)
      .render(PageTitle("Приклад"), s"{{Т|$long}}", wiki.at)
    page.problems.map(_.kind).distinct shouldBe Vector(Kind.OverLimit("includeBytes"))
  }

  "Formulas of a page" should "be bounded by the length of their HTML" in {
    // 4,000 characters may be held beside the text of the page.
    val limits = Limits.Default.copy(includeBytes = 200)
    val text = (1 to 50).map(n => s"<math>x_{$n}</math>").mkString(" ")
    val page = renderer(limits = limits).render(PageTitle("Приклад"), text, wiki.at)
    page.problems.map(_.kind).distinct shouldBe Vector(Kind.OverLimit("includeBytes"))
    val shown = page.html.split("<math", -1).length - 1
    shown should (be > 5 and be < 25)
    page.html should include("&lt;math&gt;x_{50}&lt;/math&gt;")
  }

  it should "be bounded also where each is too large by itself" in {
    val text = (1 to 25)
      .map(n => s"<math>\\color{${"a" * 1000}${('a' + n).toChar}}${"x" * 20_000}</math>")
      .mkString
    val page = render(text)
    page.html.length should be < 2 * text.length
    page.problems.map(_.kind).distinct shouldBe Vector(Kind.OverLimit("formula-output"))
  }

  it should "be bounded where they are short but long to read" in {
    // Each fraction stands four times in the TeX of the one around it.
    val page = render("<math chem>\\pu{a//b//c//d//e//f}</math>\n" * 20_000)
    val shown = page.html.split("<math", -1).length - 1
    shown should (be > 20 and be < 20_000)
    page.problems.map(_.kind).distinct shouldBe Vector(Kind.OverLimit("formula-steps"))
  }

  it should "be bounded when a template repeats one" in {
    val limits = Limits.Default.copy(includeBytes = 20_000)
    val templates = Map("Шаблон:Т" -> "{{{1}}}" * 300)
    val large = s"<math>${"\\frac12" * 200}</math>"
    val page = renderer(templates, limits)
      .render(PageTitle("Приклад"), s"{{Т|$large}} == x ==", wiki.at)
    page.html.length should be < 20 * 20_000 * 2
    page.html should not include "\u007f"
    page.problems.map(_.kind).distinct shouldBe Vector(Kind.OverLimit("formulas"))
  }

  it should "be bounded in the contents box and in the names of headings" in {
    val templates = Map("Шаблон:Т" -> s"== ${"{{{1}}}" * 300} ==\n")
    val page = renderer(templates)
      .render(PageTitle("Приклад"), s"{{Т|<math>${"x" * 2000}</math>}}", wiki.at)
    page.sections.map(_.line.length).sum should (be > 900_000 and be < 1_100_000)
    page.headings.map(_.anchor.length) shouldBe Vector(1024)
    page.problems.map(_.kind).distinct shouldBe Vector(Kind.OverLimit("formulas"))
  }

  "The scripts of formulas" should "not be those of a call that is given up" in {
    // The wiki's numbers are not known here.
    val templates = Map("Шаблон:Т" -> "<math qid>x</math>{{NUMBEROFARTICLES}}")
    def scripts(text: String) =
      renderer(templates).render(PageTitle("Приклад"), text, wiki.at).scripts
    scripts("{{Т}}") shouldBe empty
    scripts("<math>x</math>{{Т}}") shouldBe Vector("ext.math.polyfills", "ext.math.mathjax")
  }

  it should "be those of a call that is left out for its size, as in MediaWiki" in {
    // Its arguments were read before.
    val limits = Limits.Default.copy(includeBytes = 2_000)
    val page = renderer(Map("Шаблон:Т" -> s"{{{1}}}${"y" * 3_000}"), limits)
      .render(PageTitle("Приклад"), "{{Т|<math>x</math>}} b", wiki.at)
    page.html should not include "<math"
    page.scripts shouldBe Vector("ext.math.polyfills", "ext.math.mathjax")
  }

  it should "be those of a tag whose result a module throws away, as in MediaWiki" in {
    val module = "return { f = function(frame) frame:extensionTag('math', 'x') return 'a' end }"
    val page = renderer(Map("Модуль:М" -> module))
      .render(PageTitle("Приклад"), "{{#invoke:М|f}}", wiki.at)
    page.html shouldBe "<p>a\n</p>"
    page.scripts shouldBe Vector("ext.math.polyfills", "ext.math.mathjax")
  }

  it should "not be those of a formula that is too much, whether its TeX or its HTML is" in {
    val limits = Limits.Default.copy(includeBytes = 10)
    for tex <- Vector("x" * 300, "x") do
      val page =
        renderer(limits = limits).render(PageTitle("Приклад"), s"<math>$tex</math>", wiki.at)
      page.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("includeBytes"))
      withClue(s"$tex ")(page.scripts shouldBe empty)
  }

  "The text of an article" should "have the signs of a formula in an extract only" in {
    val page = render("a <math>\\frac{a}{b}</math> c")
    // What the wiki's TextExtracts gives.
    page.plainText.text shouldBe "a ab c"
    page.plainText(TextRules.Reading).text shouldBe "a c"
  }

  "Many formulas" should "be put in in a time that grows with them" in {
    val page = render("<math>x</math> " * 20_000)
    page.html.split("<math", -1).length - 1 shouldBe 20_000
  }
