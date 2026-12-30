package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, PageCase, Problem}
import ua.org.wikimedia.mediawiki4s.wikitext.html.text.{HeadingForm, TextRules, TextSection}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{
  HtmlCases,
  HtmlRenderer,
  PageRules,
  ReferenceRules,
  Rendered,
  StyleRules
}

/** Takes the text of a page as a user of the library does, who sees only what is public. */
class ArticleTextSpec extends AnyFlatSpec with Matchers:

  private val renderer =
    val answers = Answers.saved
    val name = FileName("Example.jpg")
    val pages = PageCase(
      "",
      "Приклад",
      "",
      Map("Шаблон:A" -> "'''{{{1}}}''' <sup>2</sup>"),
      Map(name -> FileFacts(name, "local", 400, 300, "image/jpeg", 1000, 0, None, Set.empty))
    ).source(answers.site.syntax)
    HtmlRenderer(
      answers.site,
      PageRules(answers.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      pages
    )

  private def rendered(text: String): Rendered =
    renderer.render(PageTitle("Приклад"), text, Answers.saved.at)

  "The text of a page" should "have its templates' words, its introduction and its sections" in {
    val page = rendered("Є {{A|b}}<ref>c</ref>.\n== d ==\ne\n=== f ===\n{|\n| g\n|}")
    val text = page.plainText
    text.text shouldBe "Є b 2.\n\n\n== d ==\ne\n\n\n=== f ==="
    text.introduction shouldBe "Є b 2."
    text.sections shouldBe Vector(TextSection(2, "d", "e"), TextSection(3, "f", ""))
    page.plainText(TextRules.Extract).text shouldBe text.text
  }

  it should "follow rules that a caller changes" in {
    val page = rendered(
      "a <span class=\"x\">b</span> <span class=\"noprint\">c</span>\n<div>d</div>\n== e ==\nf"
    )
    page.plainText.text shouldBe "a b \n\n\n== e ==\nf"
    page.plainText(TextRules.Extract.without("span.x", "h2")).text shouldBe "a  \n\nf"
    page.plainText(TextRules.Extract.keeping(".noprint", "div", ".x")).text shouldBe
      "a b c\n\nd\n\n\n== e ==\nf"
    page.plainText(TextRules.Extract.headings(HeadingForm.Plain)).text shouldBe "a b \n\n\ne\nf"
    // The rules that were changed are as they were.
    page.plainText(TextRules.Extract).text shouldBe "a b \n\n\n== e ==\nf"
  }

  it should "have tables and the words under pictures when it is asked for them" in {
    val page = rendered("a\n{|\n! b\n| c\n|}\n[[Файл:Example.jpg|thumb|d]]\ne")
    page.plainText.text shouldBe "a\n\ne"
    page.plainText(TextRules.Extract.withTables).text.split("\\s+") shouldBe
      Array("a", "b", "c", "e")
    page.plainText(TextRules.Extract.withCaptions).text.split("\\s+") shouldBe Array("a", "d", "e")
  }

  it should "not have what could not be expanded, of which the problems tell" in {
    val page = rendered("a <poem>b</poem> {{#invoke:C|d}} e <poem>\n== f ==\n</poem>")
    page.problems should not be empty
    page.problems.map(_.kind) should contain(Problem.Kind.NoTag("poem"))
    for rules <- Vector(
        TextRules.Extract,
        TextRules.Extract.keeping(".mw4s-unsupported", "div", "table", "span")
      )
    do page.plainText(rules).text.split("\\s+") shouldBe Array("a", "e")
  }

  it should "be empty where a page has nothing to read" in {
    for (text, sections) <- Vector(
        "" -> 0,
        "{|\n| a\n|}" -> 0,
        "<div>\n== a ==\nb</div>" -> 0,
        "<poem>a</poem>" -> 0,
        "[[Категорія:A]]" -> 0
      )
    do
      withClue(text):
        val page = rendered(text).plainText
        page.text shouldBe ""
        page.introduction shouldBe ""
        page.sections should have size sections
    rendered("== a ==\n{|\n| b\n|}").plainText.sections shouldBe Vector(TextSection(2, "a", ""))
  }
