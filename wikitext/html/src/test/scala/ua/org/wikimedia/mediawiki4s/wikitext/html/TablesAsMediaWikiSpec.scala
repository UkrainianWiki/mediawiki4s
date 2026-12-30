package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.Wikitext
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.FilterCase
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, Expander}

/** The tables that the parser reads, against those of MediaWiki's HTML. */
class TablesAsMediaWikiSpec extends AnyFlatSpec with Matchers:

  private val cases = HtmlCases.tables
  private val syntax = cases.wiki.site.syntax

  /** The text that the parser reads: that of the page itself, or for a page that calls templates
    * the one in which they are expanded.
    */
  private def textOf(one: HtmlCase): String =
    val page = one.page
    if one.page.id.startsWith("calls-") then
      Expander(cases.wiki.site, page.source(syntax))
        .expand(PageTitle(page.title), page.text, cases.wiki.at)
        .text
    else page.text

  /** Where ours is meant to be otherwise, and why. */
  private val otherwise = Map(
    "pieces-27" -> "a parameter stays as it is written, and its default is not looked for",
    "nested-5" -> "a table in a row without a cell: the repair of the tags ends the outer table there",
    "texts-15" -> "the words do not tell a switch from text"
  )

  "The tables of a page" should "have the rows, cells and words that MediaWiki gives them" in {
    val differing = cases.pages.flatMap: one =>
      val ours = TableShape.of(Wikitext.parse(textOf(one), syntax))
      val theirs = TableShape.ofHtml(one.html)
      Option.when(ours != theirs)(
        one.page.id -> s"${one.page.text}\n  ours      $ours\n  MediaWiki $theirs"
      )
    val wrong = differing.filterNot((id, _) => otherwise.contains(id))
    withClue(wrong.map((id, told) => s"$id: $told").mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
    withClue("no longer needed: ")(
      otherwise.keySet.diff(differing.map((id, _) => id).toSet) shouldBe empty
    )
  }

  it should "have cells that cover as much" in {
    val wrong = cases.pages
      .filterNot(one => otherwise.contains(one.page.id))
      .filter: one =>
        val tables = Wikitext.parse(textOf(one), syntax).tables
        val cells = tables.flatMap(_.rows).flatMap(_.cells).sortBy(_.span.start)
        val ours = cells.map(cell => cell.rowspan -> cell.colspan)
        // Nothing at all is all rows that follow, and a table without a row has a cell in the HTML.
        val theirs = TableShape
          .coveredIn(one.html)
          .map((rows, columns) => (if rows == 0 then 65534 else rows) -> columns)
        ours != theirs && (ours.nonEmpty || theirs != Vector(1 -> 1))
    wrong.map(_.page.id) shouldBe empty
  }

  /** `text` with an end for each table, since MediaWiki closes a caption that has none as a cell.
    */
  private def closed(text: String): String = text + "\n|}" * text.split("\\{\\|", -1).length

  "Tables of random marks" should "be cut as the renderer cuts them" in {
    val pages = Answers.saved.site.syntax
    val texts =
      RandomMarkup
        .texts(20261230, 30000)
        .collect { case ("tables", text) => closed(text) }
        .take(3000)
    texts should have size 3000
    val tables = TableMarkup(FilterCase.Filter.attributes, identity)
    // Links and quotes are still marks here, so the cells are compared by what is written in them.
    def seen(html: String) = Outline.ofHtml(s"<td>$html</td>").map(_.words).mkString
    def filtered(text: String) = FilterCase.Filter.filtered(text, identity)
    val wrong = texts.flatMap: text =>
      val page = Wikitext.parse(text, pages)
      val ours = TableShape.of(page, cell => seen(filtered(TableShape.sourceOf(page, cell))))
      val theirs = TableShape.ofHtml(tables.read(filtered(text)))
      Option.when(ours != theirs)(
        s"${text.replace("\n", "⏎")}\n  ours      $ours\n  renderer  $theirs"
      )
    withClue(s"${wrong.size} differ" + wrong.sortBy(_.length).take(12).mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
  }
