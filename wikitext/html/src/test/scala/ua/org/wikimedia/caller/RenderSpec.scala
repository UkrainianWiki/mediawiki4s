package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, PageSource, Problem}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{
  HtmlCases,
  HtmlRenderer,
  PageRules,
  ReferenceRules,
  StyleRules
}

/** Renders a page as a user of the library does, who sees only what is public. */
class RenderSpec extends AnyFlatSpec with Matchers:

  "A page" should "be rendered for a caller outside the library" in {
    val answers = Answers.saved
    val pages = PageSource.of(Map(PageTitle("Шаблон:A") -> "'''{{{1}}}''' [[B]]"))
    val page = HtmlRenderer(
      answers.site,
      PageRules(answers.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      pages
    )
      .render(
        PageTitle("Приклад"),
        "== c ==\n{{A|d}} <ref>e</ref> <score>f</score>",
        answers.at
      )
    page.html should include("<b>d</b>")
    page.html should include("<span class=\"reference-text\">e</span>")
    page.headings.map(one => (one.level, one.text, one.anchor)) shouldBe Vector((2, "c", "c"))
    page.links shouldBe Vector(PageTitle("B"))
    page.problems.map(_.kind) shouldBe Vector(Problem.Kind.NoTag("score"))
  }
