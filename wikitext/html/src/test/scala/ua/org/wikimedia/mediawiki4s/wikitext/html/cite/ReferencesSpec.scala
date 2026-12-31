package ua.org.wikimedia.mediawiki4s.wikitext.html.cite

import scala.collection.mutable
import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.TagsOfPageSpec.Held
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.StyleSheets
import ua.org.wikimedia.mediawiki4s.wikitext.html.tags.PageFacts
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula

/** What the saved pages of footnotes do not show: what is told of a page, and long and hostile
  * ones.
  */
class ReferencesSpec extends AnyFlatSpec with Matchers:

  private def page(text: String, pages: (String, String)*): Rendered =
    HtmlCases.footnotes.ours(PageCase("", "Приклад", text, pages.toMap), hasMagicLinks = false)

  "A footnote" should "be no problem, nor what its text holds" in {
    page("a<ref>[[Б]] {{A}}</ref>\n<references/>", "Шаблон:A" -> "b").problems shouldBe empty
  }

  it should "count though the function that has it shows nothing of it" in {
    page("{{#if:<ref>a</ref>||}}x<ref>b</ref>").html should include("id=\"cite&#95;ref-2\"")
  }

  it should "have its links and categories told as the page's" in {
    val made = page("a<ref>[[Б]] [https://example.org c] [[Категорія:В]]</ref>")
    made.links.map(_.value) shouldBe Vector("Б")
    made.webLinks shouldBe Vector("https://example.org")
    made.categories.map(_.name.value) shouldBe Vector("В")
  }

  "A tag in a footnote" should "have its problem told at the place of the footnote" in {
    val text = "a<ref>b<score>c</score></ref>"
    val problems = page(text).problems
    problems.map(_.kind) shouldBe Vector(Problem.Kind.NoTag("score"))
    problems
      .map(_.call.in(text))
      .foreach(at => "<ref>b<score>c</score></ref>".should(include(at)))
  }

  "A name" should "not leave its attribute" in {
    for value <- Vector(
        "\"><img onerror=x",
        "[[a|",
        "'''",
        "{{!}}",
        "&quot;><script>",
        "http://a.b"
      )
    do
      withClue(value):
        for text <- Vector(
            s"<ref name='$value'>a</ref><ref name='$value'/>",
            s"<ref group='$value'>a</ref>\n<references group='$value'/>",
            s"<ref follow='$value'>a</ref>",
            s"<ref $value='a'>a</ref>"
          )
        do HtmlCheck.faults(page(text).html) shouldBe empty
  }

  it should "not take a character that no page has for the place of the text" in {
    val pages = "Шаблон:T" -> "{{#tag:ref|TEXT|name=a\u0000\u0000b}}"
    val html = page("{{T}}", pages).html
    html.split("TEXT", -1).length shouldBe 2
    html should include("<li id=\"cite")
  }

  /** What a page with a footnote used twice shows on a wiki in `language`, whose labels are
    * numbers.
    */
  private def numbered(language: String, ownDigits: Boolean = true) =
    val wiki = HtmlCases.footnotes.wiki
    val messages = wiki.site.messages ++ Map(
      "cite_references_link_many_format" -> "[[#$1|$2]]",
      "cite_references_link_many_sep" -> " ",
      "cite_references_link_many_and" -> " "
    )
    val site =
      wiki.site.copy(
        general = wiki.site.general.copy(lang = language),
        messages = messages,
        ownDigits = ownDigits
      )
    val made = PageCase("", "Приклад", "", Map.empty)
    val text = "<ref>a</ref><ref name=b>b</ref><ref name=b/><ref group=g>c</ref>" +
      "<references/><references group=g/>"
    HtmlRenderer(
      site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      made.source(site.syntax)
    ).render(PageTitle("Приклад"), text, wiki.at)
      .html
      .replaceAll("<[^>]*>", "")
      .replace("&#91;", "[")
      .replace("&#93;", "]")

  "The numbers of footnotes" should "be written as the language of the wiki does" in {
    numbered("en") should (include("[1][2][2][g 1]") and include("2.0 2.1 b"))
    Seq("uk", "de", "tr", "crh").foreach: language =>
      withClue(language)(numbered(language) should (include("[1][2]") and include("2,0 2,1 b")))
    numbered("fa") should (include("[۱][۲][۲][g ۱]") and include("۲٫۰ ۲٫۱ b"))
    numbered("my") should (include("[၁][၂]") and include("၂.၀ ၂.၁ b"))
    numbered("km") should (include("[១][២]") and include("២,០ ២,១ b"))
  }

  it should "keep the digits of English where the wiki has its own turned off" in {
    numbered("ar", ownDigits = false) should
      (include("[1][2][2][g 1]") and include("2٫0 2٫1 b"))
  }

  "A footnote in parts" should "be told as a problem where the wiki has them" in {
    val one = PageCase("", "Приклад", "<ref name=a>b</ref><ref name=a details='p. 5'/>", Map.empty)
    def of(rules: ReferenceRules) =
      HtmlCases.footnotes.ours(one, hasMagicLinks = false, rules, StyleRules.Default)
    of(ReferenceRules.Wikimedia).problems.map(_.kind) shouldBe Vector(Problem.Kind.NoTag("ref"))
    of(ReferenceRules.Wikimedia).html should not include "mw-ext-cite-error"
    of(ReferenceRules.Default).problems shouldBe empty
    of(ReferenceRules.Default).html should include("mw-ext-cite-error")
  }

  "A footnote of a call that was given up" should "not be held any longer" in {
    val lost =
      "<ref>a</ref>{{#tag:ref|<nowiki>b</nowiki>|name=c}}{{#tag:ref|<nowiki>d</nowiki>|name=c}}"
    val template = s"$lost{{NUMBEROFARTICLES}}"
    val saved = HtmlCases.footnotes.wiki
    val held =
      Held(
        PageTags(
          _,
          saved.site,
          ReferenceRules.Default,
          Formula.Mode.MathJax,
          PageFacts(PageTitle("Приклад"), None, "uk"),
          StyleSheets(StyleRules.Default, 1),
          Vector.empty
        )
      )
    val source = PageCase("", "Приклад", "", Map("Шаблон:G" -> template)).source(saved.site.syntax)
    Expander(saved.site, source, Limits.Default, Scripting.None)
      .expand(
        PageTitle("Приклад"),
        "{{G}}" * 50 + "<ref>e</ref>",
        saved.at,
        None,
        Purpose.Html,
        held.begin
      ): Unit
    held.read should be > 100
    held.atEnd should be <= 5
  }

  it should "not have told of a text that is not known" in {
    val key = "cite_reference_link"
    val saved = HtmlCases.footnotes.wiki
    val site = saved.site.copy(messages = saved.site.messages - key)
    val text = "{{G}}<ref>b</ref>"
    val made = PageCase("", "Приклад", text, Map("Шаблон:G" -> "<ref>a</ref>{{NUMBEROFARTICLES}}"))
    val page = HtmlRenderer(
      site,
      PageRules(saved.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      made.source(site.syntax)
    ).render(PageTitle("Приклад"), text, saved.at)
    page.problems.map(_.kind) should contain(Problem.Kind.MessageNotKnown(key))
  }

  /** Gives `text` with a source that tells `labels` of groups, and what that was asked. */
  private def labelled(
      text: String,
      labels: Map[String, String],
      pages: (String, String)*
  ): (Rendered, Vector[Vector[String]]) =
    labelledOn(HtmlCases.footnotes.wiki.site, text, labels, pages*)

  private def labelledOn(
      site: ExpansionSite,
      text: String,
      labels: Map[String, String],
      pages: (String, String)*
  ): (Rendered, Vector[Vector[String]]) =
    val asked = mutable.ArrayBuffer.empty[Vector[String]]
    val saved = HtmlCases.footnotes.wiki
    val others = PageCase("", "", "", pages.toMap).source(saved.site.syntax)
    val source = new PageSource:
      export others.{exist, pages}
      override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
        asked += keys
        labels
          .map((group, all) => CiteMessages.ofGroup(group) -> MessageAnswer.Found(all))
          .filter((key, _) => keys.contains(key))
    val rules =
      PageRules(saved.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
    val made =
      HtmlRenderer(site, rules, source).render(PageTitle("Приклад"), text, saved.at)
    (made, asked.toVector)

  "The labels of groups" should "be asked for in one question" in {
    val text = "<ref group=a>x</ref>{{G}}<ref group=b>x</ref><ref group=lower-alpha>x</ref>" +
      "<references group=a/><references group=b/><references group=c/>" +
      "<references group=lower-alpha/>"
    val labels = Map("a" -> "A1", "b" -> "B1", "c" -> "C1")
    val (made, asked) = labelled(text, labels, "Шаблон:G" -> "<ref group=c>y</ref>")
    asked shouldBe Vector(Vector("a", "c", "b").map(CiteMessages.ofGroup))
    labels.values.foreach(label => made.html should include(s"</span>$label<span"))
    made.problems shouldBe empty
  }

  they should "be numbers, and a problem at the footnote, when nobody knows about them" in {
    val text = "z <ref group=a>x</ref> {{G}}<references group=a/><references group=b/>"
    val (made, _) = labelled(text, Map.empty, "Шаблон:G" -> "<ref group=b>y</ref>")
    made.html should (include("</span>a 1<span") and include("</span>b 1<span"))
    made.problems.map(one => one.kind -> one.call.in(text)) shouldBe Vector(
      Problem.Kind.MessageNotKnown(CiteMessages.ofGroup("a")) -> "<ref group=a>x</ref>",
      Problem.Kind.MessageNotKnown(CiteMessages.ofGroup("b")) -> "{{G}}"
    )
  }

  they should "not be asked for when the call with the footnote is given up, or without a group" in {
    val template = "Шаблон:G" -> "<ref group=a>x</ref>{{NUMBEROFARTICLES}}"
    labelled("{{G}}<ref>b</ref>", Map.empty, template)(1) shouldBe empty
  }

  /** Footnotes that are first read in the list that the page does not have itself. */
  private val Late = "<ref>x {{#tag:ref|y|group=a}} {{#tag:ref|z|group=b}}</ref>"

  "Groups first met in the list at the end" should "be asked about in one question" in {
    val (made, asked) = labelled(Late, Map("a" -> "A1", "b" -> "B1"))
    asked shouldBe Vector(Vector("a", "b").map(CiteMessages.ofGroup))
    made.html should (include("</span>A1<span") and include("</span>B1<span"))
    made.problems shouldBe empty
  }

  they should "be asked about without those that the page has asked for" in {
    val (made, asked) = labelled(s"<ref group=a>x</ref>$Late", Map("a" -> "A1 A2", "b" -> "B1"))
    asked shouldBe Vector(Vector("a"), Vector("b")).map(_.map(CiteMessages.ofGroup))
    made.html should (include("</span>A1<span") and include("</span>A2<span"))
    made.problems shouldBe empty
  }

  they should "be a problem when nobody knows about them" in {
    val (made, _) = labelled(Late, Map("a" -> "A1"))
    made.html should include("</span>b 1<span")
    made.problems.map(_.kind) shouldBe
      Vector(Problem.Kind.MessageNotKnown(CiteMessages.ofGroup("b")))
  }

  they should "show the tags that the wiki's number has" in {
    val site = HtmlCases.footnotes.wiki.site
    val number = "[[#$2|$3]]<poem>a poem</poem>{{#tag:ref|c|group=d}}"
    val own = site.copy(messages = site.messages + ("cite_reference_link" -> number))
    val (made, _) = labelledOn(own, Late, Map.empty)
    made.html should not include "UNIQ"
    // Of the footnote itself and of the two in it.
    "a poem".r.findAllIn(made.html).size shouldBe 3
    // A footnote in a number means nothing, as in one without a group.
    "&lt;ref&gt;c&lt;/ref&gt;".r.findAllIn(made.html).size shouldBe 3
  }

  "A list in many places" should "be written no more often than the page may hold it" in {
    val template = "Шаблон:R" -> "{{{1}}}" * 20_000
    val text = "<ref>a</ref>" * 10_000 + "{{R|<references/>}}"
    Soon.within(20.seconds)(page(text, template).html.length) should be > 0
  }

  "Two texts of one name" should "be compared without being put together" in {
    val template = "Шаблон:T" -> s"{{#tag:ref|${"{{{1}}}" * 8000}|name=a}}"
    val text = s"{{T|<nowiki>${"y" * 200_000}</nowiki>}}<ref name=a>x</ref>"
    Soon.within(20.seconds)(page(text, template).html) should include("mw-ext-cite-error")
  }

  they should "be the same when a tag shows what the other has" in {
    def shown(other: String) =
      page(s"{{#tag:ref|b<nowiki>[[c</nowiki>d|name=a}}{{#tag:ref|$other|name=a}}").html
    shown("b<nowiki>[[</nowiki>cd") should not include "mw-ext-cite-error"
    shown("b<nowiki>[[</nowiki>dc") should include("mw-ext-cite-error")
  }

  for (name, text) <- Vector(
      "uses of a footnote that grows" ->
        ("<ref name=a>x</ref>" + "<ref follow=a>x</ref><ref name=a>x</ref>" * 16_000),
      "uses of a long text" ->
        (s"{{#tag:ref|<nowiki>${"y" * 200_000}</nowiki>|name=a}}" + "<ref name=a>x</ref>" * 8_000),
      "calls in one footnote" ->
        (1 to 30_000).map(n => s"{{Special:a$n}}").mkString("<ref>", "", "</ref>"),
      "footnotes and files" -> ("<ref name=a/>" * 25_000 + "[[Файл:a]]" * 25_000),
      "uses of one name" -> ("<ref name=a>b</ref>" + "<ref name=a/>" * 25_000),
      "footnotes" -> "<ref>a</ref>" * 30_000,
      "groups" -> (1 to 10_000).map(n => s"<ref group=g$n>a</ref>").mkString,
      "parts of one footnote" -> ("<ref name=a>b</ref>" + "<ref follow=a>c</ref>" * 30_000),
      "footnotes in lists" -> "<references><ref name=a>b</ref></references>" * 15_000,
      "footnotes of a list" -> ("<references>" + "<ref name=a>b</ref>" * 30_000 + "</references>"),
      "footnotes that #tag takes back" ->
        ("{{#tag:references|" + "<ref name=a>b</ref>" * 30_000 + "}}"),
      "footnotes left open" -> ("<ref><b>" + "<ref " * 100_000 + "</ref>"),
      "footnotes with other texts" ->
        ("<ref name=a><nowiki/></ref>" + "<ref follow=a><nowiki/>c</ref>" * 15_000 +
          "<ref name=a><nowiki/>b</ref>" * 15_000)
    )
  do
    s"A page of many $name" should "end soon" in {
      Soon.within(20.seconds)(page(text).html.length) should be > 0
    }
