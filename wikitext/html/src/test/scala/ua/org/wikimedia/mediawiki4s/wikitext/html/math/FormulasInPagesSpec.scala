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

  "A formula in an attribute" should "leave nothing there" in {
    render("<span title=\"a<math>x</math>b\">c</span> <math>y</math>").html shouldBe
      s"<p><span title=\"ab\">c</span> ${formula("y")}\n</p>"
  }

  "A formula in an indicator" should "be shown" in {
    render("<indicator name=\"a\"><math>x</math></indicator>").indicators shouldBe
      Vector(Indicator("a", formula("x")))
  }

  "Chemistry" should "be shown as it is written, with a problem" in {
    for (tag, name) <- Vector(
        "<chem>H2O</chem>" -> "chem",
        "<ce>H2O</ce>" -> "ce",
        "<math chem>\\ce{H2O}</math>" -> "chem"
      )
    do
      val page = render(s"a $tag")
      withClue(tag):
        page.html shouldBe s"<p>a ${CoreTags.unsupported(tag)}\n</p>"
        page.problems.map(one => one.kind) shouldBe Vector(Kind.NoTag(name))
    render("<math chem>x</math>").problems shouldBe empty
  }

  "A formula with qid" should "tell that it has no links" in {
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
