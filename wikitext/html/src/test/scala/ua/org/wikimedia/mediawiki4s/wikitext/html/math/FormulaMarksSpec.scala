package ua.org.wikimedia.mediawiki4s.wikitext.html.math

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.html.*

/** Until a page is whole something random stands for each formula. Nothing of the page may be made
  * of it: no id, no name, no order and no length.
  */
class FormulaMarksSpec extends AnyFlatSpec with Matchers:

  /** The wiki of formulas with the tags of the others too. */
  private val cases: HtmlCases =
    val saved = HtmlCases.formulas
    val site = saved.wiki.site
    val words = site.syntax.words
    val all = words.copy(extensionTags = words.extensionTags ++ MoreTags)
    val syntax = WikiSyntax.of(site.syntax.titles, all)
    saved.copy(wiki = saved.wiki.copy(site = site.copy(syntax = syntax)))

  private lazy val MoreTags =
    Set("maplink", "mapframe", "imagemap", "timeline", "templatestyles", "indicator", "poem", "ref")

  private val like = HtmlCases.formulas.pages.head.page
  private val files = HtmlCases.imageMaps.pages.map(_.page.files).maxBy(_.size)

  private def render(text: String): Rendered =
    val pages = like.pages ++ Map(
      "Шаблон:Двічі" -> "{{{1}}} {{{1}}}",
      "Шаблон:Стиль.css" -> ".a { color: red }"
    )
    cases.ours(
      like.copy(text = text, files = files, pages = pages),
      hasMagicLinks = false,
      ReferenceRules.Default,
      StyleRules.Default,
      Some(HtmlCases.Maps),
      None
    )

  /** All that `page` tells. */
  private def told(page: Rendered): Vector[String] =
    page.html +: page.plainText.text +: Vector(
      page.sections,
      page.headings,
      page.categories,
      page.links,
      page.webLinks,
      page.files,
      page.displayTitle,
      page.defaultSort,
      page.indicators,
      page.problems,
      page.switches,
      page.used
    ).map(_.toString)

  private def geo(title: String) =
    s"""{"type":"Feature","geometry":null,"properties":{"title":"$title","marker-symbol":"-number"}}"""

  private val Formula = "<math>\\frac{x}{y}</math>"

  private val texts = Vector(
    s"<maplink text=x>${geo(Formula)}</maplink> <maplink text=x>${geo(s"a $Formula <math>z</math>")}</maplink>",
    s"<maplink text='$Formula'>${geo("b")}</maplink>",
    s"<mapframe width=100 height=100 text='$Formula'>${geo(Formula)}</mapframe>",
    s"<mapframe width=100 height=100 group='$Formula'>${geo("b")}</mapframe>",
    s"<maplink text=x>${geo(s"<maplink text=y>${geo(Formula).replace("\"", "'")}</maplink>")}</maplink>",
    s"<imagemap>\nФайл:Example.jpg|300px|$Formula\nrect 0 0 9 9 [[Є|a $Formula]]\nrect 9 9 20 20 [[Є|b $Formula]]\n</imagemap>",
    s"<imagemap>\nФайл:Example.jpg|300px\ndefault [[Є|$Formula]]\ndesc none\n</imagemap>",
    s"<gallery caption='$Formula'>\nExample.jpg|alt=$Formula|$Formula\nSmall.jpg|link=$Formula|b\n</gallery>",
    s"[[Файл:Example.jpg|thumb|alt=$Formula|$Formula]] [[Файл:Example.jpg|20px|link=Є|$Formula]]",
    s"[[Файл:$Formula.jpg|20px]] [[$Formula]] [[Є#$Formula|$Formula]] [https://example.org/$Formula $Formula]",
    s"{{#tag:timeline|$Formula}}",
    s"<poem>\n:$Formula\n  a $Formula\n</poem> <poem title='$Formula'>$Formula</poem> {{#tag:poem|$Formula\nb}}",
    s"<ref name=a><poem>$Formula</poem></ref><ref name=a><poem>$Formula</poem></ref>",
    s"{{#tag:ref|a|name=$Formula}} {{#tag:ref|b $Formula|group=$Formula}} {{#tag:ref||name=$Formula}} <references /> {{#tag:references||group=$Formula}}",
    s"== $Formula ==\n== $Formula ==\n== <span id='$Formula'>a</span> ==\n<h2 id='$Formula'>b</h2>\n__TOC__",
    s"[[Категорія:А|$Formula]] {{DEFAULTSORT:$Formula}} {{DISPLAYTITLE:<span title='$Formula'>Приклад</span>}}",
    s"<indicator name='$Formula'>$Formula</indicator> <indicator name='a'>$Formula</indicator>",
    s"{{#tag:templatestyles||src=Стиль.css|wrapper=.$Formula}}",
    s"{{Двічі|$Formula}} {{lc:$Formula}} {{padleft:|9|$Formula}} {{anchorencode:$Formula}} {{urlencode:$Formula}} {{#if:$Formula|a|b}} {{ucfirst:$Formula}}",
    s"{| class='$Formula' title='$Formula'\n! $Formula !! b\n|-\n| style='$Formula' | $Formula || ${Formula}\n|}",
    s"* $Formula\n; $Formula : $Formula\n $Formula\n<pre>$Formula</pre> <nowiki>$Formula</nowiki>"
  )

  /** The marks of the tags themselves, which are no secret, stay in an area and in the attributes
    * of a poem there, as in MediaWiki.
    */
  private val withMarksOfTags = Vector(
    s"{{#tag:imagemap|\nФайл:Example.jpg{{!}}300px\nrect 0 0 9 9 [https://example.org/ $Formula]\n}}",
    s"{{#tag:poem|b|class=$Formula|title=$Formula|id=$Formula}}"
  )

  "A page with formulas" should "be the same each time" in:
    val pages = (HtmlCases.formulas.pages ++ HtmlCases.poemsWithFormulas.pages)
      .map(_.page.text) ++ texts ++ withMarksOfTags
    pages.foreach: text =>
      withClue(s"$text\n")(told(render(text)) shouldBe told(render(text)))

  it should "tell nothing of what stood for them" in:
    texts.foreach: text =>
      val all = told(render(text)).mkString("\n")
      withClue(s"$text\n"):
        all should not include "\u007f"
        all should not include "%7F"
        all should not include regex("formula[0-9]{9}")

  "The id of a map" should "be another one for another formula" in:
    def id(title: String) =
      "_[0-9a-f]{40}".r.findFirstIn(render(s"<maplink text=x>${geo(title)}</maplink>").html)
    id("<math>x</math>") should not be empty
    id("<math>x</math>") should not be id("<math>y</math>")
