package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Span, Table, TableCell, Wikitext}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.FilterCase
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.Tidy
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
    "html-18" -> "the words are parted by a tag that the repair leaves out",
    "html-33" -> "MediaWiki adds an empty row where no mark of the {| begins one",
    "html-81" -> "a link over two cells, which MediaWiki reads after it has cut them",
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

  /** Those of `texts` whose tables are others than the renderer makes, when it has repaired the
    * tags.
    */
  private def differing(texts: Vector[String]): Vector[String] =
    val pages = Answers.saved.site.syntax
    val tables = TableMarkup(FilterCase.Filter.attributes, identity)
    // Links and quotes are still marks here, so the cells are compared by what is written in them.
    def seen(html: String) =
      Outline.ofHtml(s"<td>${Tidy.tidied(html)}</td>").map(_.words).mkString
    def filtered(text: String) = FilterCase.Filter.filtered(text, identity)
    texts.flatMap: text =>
      val page = Wikitext.parse(text, pages)
      val ours = TableShape.of(
        page,
        cell =>
          (TableShape.sourceOf(page, cell) +: movedInto(page, cell))
            .map(text => seen(filtered(text)))
            .filter(_.nonEmpty)
            .mkString(" ")
      )
      val html = tables.read(filtered(text)).replaceAll(s"$AddedRow\\s*</table>", "</table>")
      val theirs = TableShape.ofHtml(Tidy.tidied(html))
      val isSame =
        if hasMarksInText(page) then ours.map(bareOf) == theirs.map(bareOf)
        else ours.map(lettersOf) == theirs.map(lettersOf)
      Option.when(!isSame)(
        s"${text.replace("\n", "⏎")}\n  ours      $ours\n  renderer  $theirs"
      )

  /** The texts in no cell of the tables in `cell`: the repair puts them before their table, and so
    * into the cell.
    */
  private def movedInto(page: Document, cell: TableCell): Vector[String] =
    cell.tables.flatMap(_.loose).map(page.text)

  /** Whether a table of `page` may have a second caption, which is among its loose text and is not
    * moved, or a `|-` in the text of a cell.
    */
  private def hasMarksInText(page: Document): Boolean =
    val cells = page.tables.flatMap(table => table.rows.flatMap(_.cells) ++ table.caption)
    page.tables
      .flatMap(_.loose)
      .exists(span => page.text(span).matches("(?is)(\\|[|+]|<caption).*")) ||
    cells.exists(cell => page.text(cell.content).contains("\n|-"))

  /** What MediaWiki puts into a `{|` that has no mark of a row or a cell. */
  private val AddedRow = "<tr><td></td></tr>"

  /** The same with the characters of each cell in order: what the repair moves into a cell is
    * joined to other words there than here.
    */
  private def lettersOf(table: TableShape): TableShape =
    def sorted(words: String) = words.filterNot(_.isWhitespace).sorted
    TableShape(
      table.caption.map(sorted),
      table.rows.map(_.map(cell => cell.copy(words = sorted(cell.words))))
    )

  /** The cells without their words; a table with a single one may be one without any. */
  private def bareOf(table: TableShape): Vector[Vector[Boolean]] =
    if table.bare == Vector(Vector(false)) then Vector.empty else table.bare

  private def told(wrong: Vector[String]): String =
    s"${wrong.size} differ" + wrong.sortBy(_.length).take(12).mkString("\n", "\n", "\n")

  "Tables of random marks" should "be cut as the renderer cuts them" in {
    val texts =
      RandomMarkup
        .texts(20261230, 30000)
        .collect { case ("tables", text) => closed(text) }
        .take(3000)
    texts should have size 3000
    val wrong = differing(texts)
    withClue(told(wrong))(wrong shouldBe empty)
  }

  "Tables of random marks and tags" should "be those of the repaired page" in {
    val wrong = differing(RandomMarkup.htmlTables(20270101, 3000).map(closed))
    withClue(told(wrong))(wrong shouldBe empty)
  }

  it should "have each part in the one around it, with its marks" in {
    RandomMarkup
      .htmlTables(20270102, 3000)
      .foreach: text =>
        val page = Wikitext.parse(text, cases.wiki.site.syntax)
        withClue(text.replace("\n", "⏎"))(page.tables.foreach(checkPlaces(page, _)))
  }

  private def checkPlaces(page: Document, table: Table): Unit =
    def isIn(part: Span, whole: Span) = part.start >= whole.start && part.end <= whole.end
    def inOrder(parts: Vector[Span]) = parts.zip(parts.drop(1)).forall((a, b) => a.end <= b.start)
    val rows = table.rows.map(_.span)
    val cells = table.rows.flatMap(_.cells) ++ table.caption
    page.text(table.span) should startWith regex (if table.isHtml then "(?i)<table" else "\\{\\|")
    (rows ++ cells.map(_.span) ++ table.loose).filterNot(isIn(_, table.span)) shouldBe empty
    inOrder(rows) shouldBe true
    table.rows.foreach: row =>
      inOrder(row.cells.map(_.span)) shouldBe true
      row.cells.filterNot(cell => isIn(cell.span, row.span)) shouldBe empty
    cells.foreach: cell =>
      page.text(cell.span) should startWith regex "(?i)[|!]|<t[dh]|<caption"
      isIn(cell.content, cell.span) shouldBe true
      cell.tables.filterNot(one => isIn(one.span, cell.content)) shouldBe empty
