package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.concurrent.{Callable, CountDownLatch, Executors}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

class RowEditSpec extends AnyFlatSpec with Matchers:

  private val files = NamespaceInfo(
    Namespace.File,
    "File",
    Some("File"),
    NamespaceInfo.Case.FirstLetter,
    content = false,
    subpages = false
  )

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector(files)))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  /** The table and the row of `page` whose cell has the text `word`. */
  private def rowOf(page: Document, word: String): (Table, TableRow) =
    val found = for
      table <- page.tables
      row <- table.rows if row.cells.exists(_.text == word)
    yield table -> row
    found.headOption.getOrElse(fail(s"no cell $word"))

  private def row(page: Document, word: String): TableRow =
    val (_, row) = rowOf(page, word)
    row

  private def without(source: String, word: String): String =
    val page = parse(source)
    page.edited(Vector(row(page, word).remove))

  private def below(page: Document, word: String, cells: String*): Edit =
    val (table, row) = rowOf(page, word)
    table.addRow(cells.toVector, row)

  private def withRow(source: String, word: String, cells: String*): String =
    val page = parse(source)
    page.edited(Vector(below(page, word, cells*)))

  private def refused(of: => Any): EditRefusedException = the[EditRefusedException] thrownBy of

  private val table = "{|\n! h !! i\n|-\n| a || b\n|-\n| c || d\n|}\nend"

  behavior of "TableRow.remove"

  it should "take a row in the middle, the last and the first away" in {
    without(table, "a") shouldBe "{|\n! h !! i\n|-\n| c || d\n|}\nend"
    without(table, "c") shouldBe "{|\n! h !! i\n|-\n| a || b\n|}\nend"
    without(table, "h") shouldBe "{|\n|-\n| a || b\n|-\n| c || d\n|}\nend"
    without("{|\n|-\n| a\n|-\n| b\n|}", "a") shouldBe "{|\n|-\n| b\n|}"
    without("{|\n|- class=x\n|a\n|b\n|- class=y\n|c\n|}", "a") shouldBe "{|\n|- class=y\n|c\n|}"
  }

  it should "leave the row below the first one as it reads" in {
    val page = parse(without("{|\n| a\n|- class=x\n| b\n|}", "a"))
    val row = page.tables.head.rows.head
    row.cells.map(_.text) shouldBe Vector("b")
    page.text(row.attributes) shouldBe "class=x"
  }

  it should "take one of several |- and leave the comments before it" in {
    without("{|\n| a\n|-\n|-\n| b\n|-\n| c\n|}", "b") shouldBe "{|\n| a\n|-\n|-\n| c\n|}"
    without("{|\n| a\n<!--x-->\n|-\n| b\n<!--y-->\n|-\n| c\n|}", "b") shouldBe
      "{|\n| a\n<!--x-->\n<!--y-->\n|-\n| c\n|}"
    without("{|\n| a\n|-\n| b <!--x-->\n|}", "b") shouldBe "{|\n| a\n|}"
  }

  /** MediaWiki gives an empty line for a `|-` that ends no row, and makes a paragraph of two, which
    * it shows before the table.
    */
  it should "refuse a row that leaves several |- or empty lines behind one another" in {
    Vector(
      "{|\n| a\n|-\n|-\n| b\n|-\n|-\n| c\n|}" -> "b",
      "{|\n| a\n|-\n|-\n| b\n|}" -> "a",
      "{|\n|-\n<tr><td>a</td></tr>\n|-\n<tr><td>b</td></tr>\n|-\n| c\n|}" -> "b",
      "<table>\n<tr><td>a</td></tr>\n\n<tr><td>b</td></tr>\n\n<tr><td>c</td></tr></table>" -> "b"
    ).foreach: (source, word) =>
      withClue(s"$source: ")(refused(without(source, word)).reason shouldBe EditRefusal.Page)
    val page = parse("{|\n| a\n|-\n|-\n| b\n|-\n| c\n|-\n|-\n| d\n|}")
    Vector("b", "c").foreach(word => page.edited(Vector(row(page, word).remove)))
    refused(page.edited(Vector("b", "c").map(row(page, _).remove))).reason shouldBe EditRefusal.Page
  }

  it should "refuse the last row of a table that is not closed" in {
    refused(without("{|\n| a\n|-\n| b\n\ntext", "b\n\ntext")).getMessage shouldBe
      "row 2 of table 1 cannot be removed: the table is not closed, so the row has what follows it"
    without("{|\n| a\n|-\n| b\n\ntext", "a") shouldBe "{|\n|-\n| b\n\ntext"
  }

  it should "take a row with all that stands in it" in {
    without("{|\n| a\n|-\n| b\n{|\n| c\n|-\n| d\n|}\n| [[e]] {{f}}\n* g\n|-\n| h\n|}", "h") shouldBe
      "{|\n| a\n|-\n| b\n{|\n| c\n|-\n| d\n|}\n| [[e]] {{f}}\n* g\n|}"
    without("{|\n| a\n|-\n| b\n{|\n| c\n|-\n| d\n|}\n| e\n* g\n|-\n| h\n|}", "e\n* g") shouldBe
      "{|\n| a\n|-\n| h\n|}"
    without("{|\n| a\n|-\n| b\n{|\n| c\n|-\n| d\n|}\n| e\n|-\n| h\n|}", "c") shouldBe
      "{|\n| a\n|-\n| b\n{|\n|-\n| d\n|}\n| e\n|-\n| h\n|}"
  }

  it should "take the only row and leave a table without one" in {
    without("{| class=x\n| a\n|}", "a") shouldBe "{| class=x\n|}"
    without("<table><tr><td>a</td></tr></table>", "a") shouldBe "<table></table>"
    without("{|\n|+ c\n|-\n| a\n|}", "a") shouldBe "{|\n|+ c\n|}"
  }

  it should "take a row in HTML, with and without its end" in {
    without("<table><tr><td>a</td></tr><tr><td>b</td></tr></table>", "a") shouldBe
      "<table><tr><td>b</td></tr></table>"
    without("<table><tr><td>a<tr><td>b<tr><td>c</table>", "b") shouldBe
      "<table><tr><td>a<tr><td>c</table>"
    without("<table>\n  <tr>\n<td>a</td>\n</tr>\n  <tr><td>b</td></tr>\n</table>", "a") shouldBe
      "<table>\n  <tr><td>b</td></tr>\n</table>"
    without("<table>\n<tr><td>a\n<tr><td>b\n</table>", "b") shouldBe "<table>\n<tr><td>a\n</table>"
    without("{|\n<tr><td>a</td></tr>\n<tr><td>b</td></tr>\n|}", "b") shouldBe
      "{|\n<tr><td>a</td></tr>\n|}"
  }

  it should "keep the ends of lines of the page" in {
    without("{|\r\n| a\r\n|-\r\n| b\r\n|}\r\n", "b") shouldBe "{|\r\n| a\r\n|}\r\n"
    withRow("{|\r\n| a\r\n|-\r\n| b\r\n|}\r\n", "a", "x") shouldBe
      "{|\r\n| a\r\n|-\r\n| x\r\n|-\r\n| b\r\n|}\r\n"
  }

  it should "refuse a row that a merged cell covers together with another" in {
    val merged = "{|\n| rowspan=2 | a || b\n|-\n| c\n|-\n| d || e\n|-\n| f || rowspan=3 | g\n|}"
    Vector("a", "c").foreach: word =>
      refused(without(merged, word)).reason shouldBe EditRefusal.Page
    without(merged, "d") should not include "d"
    without(merged, "f") should not include "f"
    refused(without("{|\n| rowspan={{x}} | a\n|-\n| b\n|}", "b")).reason shouldBe EditRefusal.Page
  }

  it should "refuse a row with a line that begins with a call, unless it is told to drop it" in {
    Vector(
      "{|\n| a\n|-\n{{x}}\n| b\n|}" -> "b",
      "{|\n| a\n|-\n| b\n| c\n{{x}}\n|}" -> "b",
      "{|\n| a\n|-\n| b\n{{x}}\n| c\n|}" -> "c"
    ).foreach: (source, word) =>
      withClue(s"$source: "):
        refused(without(source, word)).reason shouldBe EditRefusal.OtherCalls
        val page = parse(source)
        page.edited(Vector(row(page, word).remove(Swallowed.Drop))) shouldBe "{|\n| a\n|}"
    without("{|\n| a\n|-\n{{x}}\n|-\n| b\n|}", "b") shouldBe "{|\n| a\n|-\n{{x}}\n|}"
  }

  it should "refuse a row with a text in no cell, whatever it is told" in {
    val page = parse("{|\n| a\n|-\ntext\n| b\n|}")
    val first = refused(row(page, "b").remove(Swallowed.Drop))
    first.reason shouldBe EditRefusal.Page
    first.getMessage shouldBe
      "row 2 of table 1 cannot be removed: a text in no cell stands before its cells"
  }

  it should "refuse a row with other cells in a tag, and with a mark that counts elsewhere" in {
    val open = "{|\n| a\n|-\n| b <ref>x || c\n|-\n| d</ref>\n|-\n| e\n|}"
    val page = parse(open)
    val cell = page.tables.head.rows(1)
    refused(cell.remove).reason shouldBe EditRefusal.OtherCalls
    page.edited(Vector(cell.remove(Swallowed.Drop))) shouldBe "{|\n| a\n|-\n| e\n|}"
    refused(without("{|\n| a\n|-\n| b\n| <noinclude>c</noinclude>\n|}", "b")).reason shouldBe
      EditRefusal.Page
  }

  behavior of "Table.addRow"

  it should "write a row as the one above it" in {
    withRow(table, "a", "x", "y") shouldBe
      "{|\n! h !! i\n|-\n| a || b\n|-\n| x || y\n|-\n| c || d\n|}\nend"
    withRow("{|\n|a||b\n|}", "a", "x", "y") shouldBe "{|\n|a||b\n|-\n|x||y\n|}"
    withRow("{|\n| a\n| b\n|}", "a", "x", "y") shouldBe "{|\n| a\n| b\n|-\n| x\n| y\n|}"
    withRow("{|\n|- class=x\n| id=y | a || b\n|}", "a", "x", "y") shouldBe
      "{|\n|- class=x\n| id=y | a || b\n|-\n| x || y\n|}"
    withRow("{|\n|+ c\n| a\n|}", "a", "x") shouldBe "{|\n|+ c\n| a\n|-\n| x\n|}"
  }

  it should "write it as the nearest one with several cells when the one above has one" in {
    val page = "{|\n| a || b\n|-\n| colspan=2 | c\n|}"
    withRow(page, "c", "x", "y") shouldBe "{|\n| a || b\n|-\n| colspan=2 | c\n|-\n| x || y\n|}"
    withRow("{|\n| colspan=2 | c\n|-\n|a||b\n|}", "c", "x", "y") shouldBe
      "{|\n| colspan=2 | c\n|-\n|x||y\n|-\n|a||b\n|}"
  }

  it should "add one at the end, in a table of headings too" in {
    val page = parse(table)
    page.edited(Vector(page.tables.head.addRow(Vector("x", "y")))) shouldBe
      "{|\n! h !! i\n|-\n| a || b\n|-\n| c || d\n|-\n| x || y\n|}\nend"
    withRow("{|\n! h !! i\n|}", "h", "x", "y") shouldBe "{|\n! h !! i\n|-\n| x || y\n|}"
    withRow("{|\n! h\n! i\n|-\n|}", "h", "x", "y") shouldBe "{|\n! h\n! i\n|-\n| x\n| y\n|-\n|}"
  }

  it should "make a header where all rows have one" in {
    withRow("{|\n! h !! i !! j\n|-\n! a\n| b || c\n|}", "b", "x", "y", "z") shouldBe
      "{|\n! h !! i !! j\n|-\n! a\n| b || c\n|-\n! x\n| y || z\n|}"
    withRow("{|\n! h !! i !! j\n|-\n! a\n| b || c\n|}", "h", "x", "y", "z") shouldBe
      "{|\n! h !! i !! j\n|-\n! x\n| y || z\n|-\n! a\n| b || c\n|}"
    withRow("{|\n! a\n| b\n|-\n| c\n| d\n|}", "a", "x", "y") shouldBe
      "{|\n! a\n| b\n|-\n| x\n| y\n|-\n| c\n| d\n|}"
    withRow("<table><tr><th>a</th><td>b</td></tr></table>", "a", "x", "y") shouldBe
      "<table><tr><th>a</th><td>b</td></tr><tr><th>x</th><td>y</td></tr></table>"
  }

  it should "write empty cells" in {
    withRow("{|\n| a || b || c\n|}", "a", "", "", "") shouldBe
      "{|\n| a || b || c\n|-\n| || ||\n|}"
    withRow("{|\n|a||b||c\n|}", "a", "", "", "") shouldBe "{|\n|a||b||c\n|-\n|||||\n|}"
    withRow("{|\n| a\n| b\n|}", "a", "", "") shouldBe "{|\n| a\n| b\n|-\n|\n|\n|}"
    withRow("<table><tr><td>a</td></tr></table>", "a", "") shouldBe
      "<table><tr><td>a</td></tr><tr><td></td></tr></table>"
  }

  it should "put a blank before a text that would be another mark" in {
    withRow("{|\n|a\n|}", "a", "-1") shouldBe "{|\n|a\n|-\n| -1\n|}"
    withRow("{|\n|a\n|}", "a", "{{t}}") shouldBe "{|\n|a\n|-\n| {{t}}\n|}"
    withRow("{|\n|a||b\n|}", "a", "+", "}") shouldBe "{|\n|a||b\n|-\n| +||}\n|}"
  }

  it should "give each cell a line when a text has several" in {
    withRow("{|\n| a || b\n|}", "a", "x\ny", "z") shouldBe "{|\n| a || b\n|-\n| x\ny\n| z\n|}"
    withRow("{|\n| a || b\n|}", "a", "x", "\n* z") shouldBe "{|\n| a || b\n|-\n| x ||\n* z\n|}"
  }

  it should "write a row in HTML as the one above it" in {
    withRow("<table><tr><td>a<td>b<tr><td>c<td>d</table>", "a", "x", "y") shouldBe
      "<table><tr><td>a<td>b<tr><td>x</td><td>y</td></tr><tr><td>c<td>d</table>"
    withRow("<table>\n <tr>\n  <td>a</td>\n </tr>\n</table>", "a", "x") shouldBe
      "<table>\n <tr>\n  <td>a</td>\n </tr>\n <tr>\n  <td>x</td>\n </tr>\n</table>"
    withRow("{|\n|-\n<td>a</td><td>b</td>\n|}", "a", "x", "y") shouldBe
      "{|\n|-\n<td>a</td><td>b</td>\n<tr><td>x</td><td>y</td></tr>\n|}"
    withRow("{|\n<tr><td>a</td></tr>\n|}", "a", "x") shouldBe
      "{|\n<tr><td>a</td></tr>\n<tr><td>x</td></tr>\n|}"
  }

  it should "add several below one row in the order of the edits" in {
    val page = parse(table)
    page.edited(Vector(below(page, "a", "1", "2"), below(page, "a", "3", "4"))) shouldBe
      "{|\n! h !! i\n|-\n| a || b\n|-\n| 1 || 2\n|-\n| 3 || 4\n|-\n| c || d\n|}\nend"
    val html = parse("<table><tr><td>a</td></tr></table>")
    html.edited(Vector(below(html, "a", "1"), below(html, "a", "2"))) shouldBe
      "<table><tr><td>a</td></tr><tr><td>1</td></tr><tr><td>2</td></tr></table>"
  }

  it should "add a row after one that goes, and change cells and calls beside both" in {
    Vector(
      "{|\n| a\n|-\n| b\n|-\n| c {{t|d}}\n|}" -> "{|\n| A\n|-\n| x\n|-\n| c {{t|D}}\n|}",
      "<table><tr><td>a</td></tr><tr><td>b</td></tr><tr><td>c {{t|d}}</td></tr></table>" ->
        "<table><tr><td>A</td></tr><tr><td>x</td></tr><tr><td>c {{t|D}}</td></tr></table>"
    ).foreach: (source, after) =>
      val page = parse(source)
      val edits = Vector(
        page.templates.head.set("1", "D"),
        below(page, "b", "x"),
        row(page, "b").remove,
        row(page, "a").cells.head.set("A")
      )
      page.edited(edits) shouldBe after
      page.edited(edits.reverse) shouldBe after
    val page = parse("{|\n| a\n|-\n| b\n|}")
    page.edited(Vector(row(page, "a").remove, below(page, "a", "x"))) shouldBe
      "{|\n|-\n| x\n|-\n| b\n|}"
    page.edited(page.tables.head.rows.map(_.remove)) shouldBe "{|\n|}"
  }

  it should "add one row twice, and keep the blanks of one in the place of another" in {
    val page = parse("{|\n| a\n|}")
    page.edited(Vector.fill(2)(page.tables.head.addRow(Vector("b=c")))) shouldBe
      "{|\n| a\n|-\n| b=c\n|-\n| b=c\n|}"
    val html = parse("<table>\n <tr><td>a</td></tr>\n <tr><td>b</td></tr>\n</table>")
    val first = row(html, "a")
    html.edited(Vector(first.remove, html.tables.head.addRow(Vector("x"), first))) shouldBe
      html.source.replace("<td>a", "<td>x")
  }

  it should "refuse two edits of one row" in {
    val page = parse(table)
    val (remove, set) = (row(page, "a").remove, row(page, "a").cells.head.set("x"))
    Vector(Vector(remove, remove), Vector(remove, row(page, "a").remove), Vector(set, remove))
      .foreach: edits =>
        refused(page.edited(edits)).reason shouldBe EditRefusal.Overlap
    refused(page.edited(Vector(set, remove))).getMessage should include("row 2 of table 1")
    val html = parse("<table><tr><td></table>")
    val empty = html.tables.head.rows.head
    val edits = Vector(empty.cells.head.set("x"), html.tables.head.addRow(Vector("y")))
    refused(html.edited(edits)).reason shouldBe EditRefusal.Overlap
    refused(html.edited(Vector(empty.remove, empty.cells.head.set("x")))).reason shouldBe
      EditRefusal.Overlap
  }

  it should "refuse another number of cells than the table has columns" in {
    Vector(Vector.empty, Vector("x"), Vector("x", "y", "z")).foreach: cells =>
      val page = parse(table)
      val error = refused(page.tables.head.addRow(cells))
      error.reason shouldBe EditRefusal.Value
      error.getMessage should include("2 columns")
    withRow("{|\n| colspan=2 | a || b\n|}", "a", "x", "y", "z") should include("| x || y || z")
  }

  it should "refuse a text that is not that of one cell, in each place" in {
    val texts = Vector(
      "a | b",
      "a || b",
      "a\n| b",
      "a\n! b",
      "a{{!}}b",
      "a\n|-",
      "a\n|}",
      "[[a",
      "{{a",
      "<ref>a",
      "<!-- a",
      "</td></th>",
      "<tr>",
      "<noinclude>",
      "\n{|\n| a",
      "{{a<b>|c}}"
    )
    for
      source <- Vector("{|\n| a || b || c\n|}", "{|\n| a\n| b\n| c\n|}", "{|\n!a\n|b||c\n|}")
      text <- texts
      place <- 0 to 2
    do
      withClue(s"$source, $text at $place: "):
        val error = refused(withRow(source, "a", Vector("x", "y", "z").updated(place, text)*))
        error.reason shouldBe EditRefusal.Value
        if text != "<noinclude>" then error.getMessage should not include text
    refused(withRow("{|\n!a\n|b\n|}", "a", "x !! y", "z")).reason shouldBe EditRefusal.Value
    refused(withRow("<table><tr><td>a</table>", "a", "<td>b")).getMessage shouldBe
      "column 1 of a row below row 1 of table 1 cannot be set: the new text would not be read " +
      "as that of one cell"
  }

  it should "refuse a place that a merged cell reaches over" in {
    val merged = "{|\n| rowspan=2 | a || b\n|-\n| c\n|-\n| d || e\n|}"
    refused(withRow(merged, "a", "x", "y")).reason shouldBe EditRefusal.Page
    withRow(merged, "c", "x", "y") should include("| c\n|-\n| x || y\n|-\n| d")
    val below = "{|\n| rowspan=0 | a || b\n|-\n| c\n|}"
    refused(withRow(below, "c", "x", "y")).reason shouldBe EditRefusal.Page
    refused(withRow("{|\n| a || rowspan=2 | b\n|}", "a", "x", "y")).reason shouldBe EditRefusal.Page
    refused(withRow("{|\n| {{x}} | a\n|}", "a", "x")).reason shouldBe EditRefusal.Page
  }

  it should "refuse a table with a call between its rows or in a line of the cell above" in {
    Vector(
      "{|\n| a\n|-\n{{x}}\n|-\n| b\n|}" -> "a",
      "{|\n| a\n|-\n{{x}}\n|}" -> "a",
      "{|\n| a || b\n{{x}}\n|}" -> "a"
    ).foreach: (source, word) =>
      val cells = Vector.fill(row(parse(source), word).cells.size)("x")
      withClue(s"$source: "):
        refused(withRow(source, word, cells*)).reason shouldBe EditRefusal.Page
    withRow("{|\n| a\n{{x}}\n|-\n| b\n|}", "b", "x") should include("| b\n|-\n| x\n|}")
  }

  it should "refuse the end of a table that is not closed, and a table without a row" in {
    refused(withRow("{|\n| a\n", "a", "x")).reason shouldBe EditRefusal.Page
    withRow("{|\n| a\n|-\n| b", "a", "x") shouldBe "{|\n| a\n|-\n| x\n|-\n| b"
    refused(withRow("<table><tr><td>a", "a", "x")).reason shouldBe EditRefusal.Page
    refused(parse("{|\n|}").tables.head.addRow(Vector("x"))).reason shouldBe EditRefusal.Page
  }

  it should "refuse a row that would stand in the line of something else" in {
    refused(withRow("{|\n| a\n<tr><td>b</td></tr>\n|}", "a", "x")).reason shouldBe EditRefusal.Page
    refused(withRow("{|\n| a <td>b</td>\n|}", "b", "x", "y")).reason shouldBe EditRefusal.Page
  }

  it should "refuse a change that does more than it says" in {
    val page = parse("<ref>\n{|\n| a\n|}\n")
    Vector("x</ref>", "<ref>x</ref>").foreach: text =>
      refused(page.tables.head.addRow(Vector(text))).reason shouldBe EditRefusal.Value
    val line = "<table><tr><td>''a</td></tr><tr><td>b''</td></tr></table>"
    refused(without(line, "''a")).reason shouldBe EditRefusal.Page
    refused(withRow(line, "''a", "x''")).reason shouldBe EditRefusal.Page
  }

  it should "refuse a row in HTML behind an indent that is left open" in {
    val open = ":{|\n| a\n{|\n| b\n|}\n|}\n"
    val html = "<table><tr><td>c\n:{|\n| d\n|}</td></tr><tr><th>e\nf</th></tr></table>"
    refused(without(s"$open$html", "e\nf")).reason shouldBe EditRefusal.Page
    refused(withRow(s"$open$html", "e\nf", "x")).reason shouldBe EditRefusal.Page
    without(html, "e\nf") should not include "<th>"
  }

  /** MediaWiki gives a table without a `|-` and a cell with a mark an empty row at its end. */
  it should "refuse the last row with marks in a table that keeps others in HTML" in {
    val mixed = "{|\n|-\n| a\n|-\n| b\n<tr><td>c</td></tr>\n|}"
    without(mixed, "a") shouldBe "{|\n|-\n| b\n<tr><td>c</td></tr>\n|}"
    refused(without(without(mixed, "a"), "b")).reason shouldBe EditRefusal.Page
  }

  /** MediaWiki begins or ends a paragraph at that text by the lines before it. */
  it should "refuse a row in HTML with a text in no cell behind it in a table with marks" in {
    val mixed = "{|\n<tr><td>a</td></tr>\n<tr>\n<td>b</td></tr>\ntext\n<tr><td>c</td></tr>\n|}"
    refused(without(mixed, "b")).getMessage should include("a text in no cell of table 1")
    without(mixed.replace("text\n", ""), "b") shouldBe
      "{|\n<tr><td>a</td></tr>\n<tr><td>c</td></tr>\n|}"
  }

  it should "look at the attributes of the row too" in {
    val page = "{|\n| a\n|- @\n| b\n|}"
    Vector("<noinclude>class=x</noinclude>", "{{a<b>|c}}").foreach: attributes =>
      withClue(attributes):
        val error = refused(without(page.replace("@", attributes), "b"))
        error.reason shouldBe EditRefusal.Page
        error.getMessage should startWith("row 2 of table 1 cannot be removed: ")
    without(page.replace("@", "class=x"), "b") shouldBe "{|\n| a\n|}"
  }

  it should "refuse a row with marks where the line of the row above goes on" in {
    refused(
      withRow("{|\n| a\n| b<tr><td>c</td><td>d</td></tr>\n|}", "a", "x", "y")
    ).getMessage shouldBe
      "a row below row 1 of table 1 cannot be added: " +
      "more stands in the line in which the row above ends"
  }

  it should "look at the texts of a new row together" in {
    val html = "<table><tr><td>a</td><td>b</td></tr></table>"
    Vector(Vector("[//e.org x", "y] z"), Vector("''x", "y'' z")).foreach: texts =>
      withClue(texts):
        refused(withRow(html, "a", texts*)).reason shouldBe EditRefusal.Value
  }

  it should "read a text for a table in HTML in one with marks as it is read there" in {
    val inner = "<table><tr><td>a</td></tr></table>"
    val text = "x\n| y"
    refused(withRow(s"{|\n|\n$inner\n|}", "a", text)).reason shouldBe EditRefusal.Value
    withRow(inner, "a", text) shouldBe s"<table><tr><td>a</td></tr><tr><td>$text</td></tr></table>"
  }

  it should "refuse a row in HTML whose blanks the caption has taken" in {
    refused(without("{|\n|+ c\n  <tr><td>a</td></tr>\n|}", "a")).reason shouldBe EditRefusal.Page
  }

  it should "take and bring the long end of a line with a row in HTML" in {
    val page = "<table>\r\n<tr><td>a</td></tr>\r\n<tr><td>b</td></tr>\r\n</table>"
    without(page, "a") shouldBe "<table>\r\n<tr><td>b</td></tr>\r\n</table>"
    withRow(page, "a", "x") shouldBe page.replace("<tr><td>b", "<tr><td>x</td></tr>\r\n<tr><td>b")
  }

  it should "leave the end of a line that the row shares" in {
    without("<table><tr><td>a</td></tr><tr><td>b</td></tr>\n</table>", "b") shouldBe
      "<table><tr><td>a</td></tr>\n</table>"
  }

  it should "tell that a table is not closed" in {
    refused(withRow("{|\n| a\n\ntext", "a\n\ntext", "x")).getMessage shouldBe
      "a row below row 1 of table 1 cannot be added: the table is not closed"
  }

  /** MediaWiki puts its end behind the cell, where it ends the `<i>` too. */
  it should "refuse a row with a mark without its end where a tag for the same is open" in {
    val inner = "<table><tr><td>c</td></tr></table>"
    val page = s"<i>o\n<table>\n<tr><td>a</td></tr>\n<tr><td>''b$inner</td></tr>\n</table>"
    refused(without(page, s"''b$inner")).getMessage should include("a bold or italic text")
    without(page, "a") should not include "a</td>"
    refused(withRow(page, "a", "''x")).getMessage should include("a bold or italic text")
    without(page.replace("<i>", ""), s"''b$inner") should not include "''b"
  }

  it should "refuse a row in a link that one cell begins and another one ends" in {
    val page = "<table><tr><td>[[a|b</td></tr><tr><td>c]]</td></tr><tr><td>d</td></tr></table>"
    refused(withRow(page, "[[a|b", "x")).getMessage should include("first a link")
    withRow(page, "c]]", "x") should include("<td>x</td>")
    val closed = page.replace("[[a|b", "[[File:A.png|[[b]]")
    refused(withRow(closed, "[[File:A.png|[[b]]", "x")).getMessage should include("first a link")
    withRow(closed, "c]]", "x") should include("<td>x</td>")
    val around = "[[File:A.png|<table><tr><td>[[b]]</td></tr></table>]]"
    withRow(around, "[[b]]", "x") should include("<td>x</td>")
  }

  it should "not count the empty lines in a cell, and add a row to a table in a link" in {
    without("{|\n| a\n\n\nb\n|-\n| c\n|}", "a\n\n\nb") shouldBe "{|\n|-\n| c\n|}"
    withRow("[[a|b\n{|\n| c\n|}\n]]", "c", "x") shouldBe "[[a|b\n{|\n| c\n|-\n| x\n|}\n]]"
  }

  private val footnote = "a<ref name=x>T</ref>"

  /** The row `gone` above another one and `rest`, without it. */
  private def withRest(gone: String, rest: String): String =
    without(s"{|\n| $gone\n|-\n| b\n|}\n$rest", gone)

  /** That no row with `gone` is taken from a page with `rest` behind the table. */
  private def isLost(rest: String, gone: String = footnote): Unit = withClue(s"$gone $rest: "):
    refused(withRest(gone, rest)).getMessage shouldBe
      "the change in row 1 of table 1 would have the page read otherwise elsewhere, " +
      "first a footnote that has its text only there"

  private def isKept(rest: String, gone: String = footnote): Unit = withClue(s"$gone $rest: "):
    withRest(gone, rest) should not include "| a"

  /** Cite tells an error where the others use the name. */
  it should "refuse a row with the only text of a footnote that others use by its name" in {
    isLost("<ref name=x />")
    isLost("<ref name=\"x\"></ref>")
    isLost("<REF NAME=' x '/>")
    isLost("<ref name=x/><ref name=X>U</ref><ref name=x> </ref>")
    isLost("{{t|<ref name=x/>}}")
    isLost("<gallery>\nFile:A.png|b<ref name=x/>\n</gallery>")
    isLost("<ref name=x group=g/>", "a<ref group=\"g\" name=x>T</ref>")
    isLost("<ref name=x/><references group=g><ref name=x>T</ref></references>")
    isLost("<ref name=x/><references/><ref name=x>T</ref>")
    isLost("<ref name='a b'/>", "a<ref name=\"a  b\">T</ref>")
    isKept("")
    isKept("<ref name=y/>")
    isKept("<ref name=x/><ref name=x>U</ref>")
    isKept("<ref name=x/><references><ref name=x>T</ref></references>")
    isKept(
      "<ref name=x group=g/><references group=g><ref name=x>T</ref></references>",
      "a<ref name=x group=g>T</ref>"
    )
    isKept("<references/><ref name=x/>")
    isKept("<references><ref name=x/></references>") // an error there already
    isKept("<ref name=x group=g/>")
    isKept("<nowiki><ref name=x/></nowiki>")
    isKept("<ref name=1/>", "a<ref name=1>T</ref>")
    isKept("<ref name=x/>", "a<ref name=x/>")
    isKept("<ref name=x/>", "a<ref>T</ref>")
  }

  it should "look at the footnotes of several edits together" in {
    val page = parse(
      "{|\n| a<ref name=x>T</ref>\n|-\n| b<ref name=x/>\n|-\n| c<ref name=x>T</ref>\n|}"
    )
    val rows = page.tables.head.rows
    page.edited(rows.map(_.remove)) shouldBe "{|\n|}"
    page.edited(rows.take(2).map(_.remove)) should include("| c<ref")
    val error = refused(page.edited(Vector(rows(0).remove, rows(2).remove)))
    error.getMessage should startWith("the change in row 3 of table 1 would")
    val moved = rows(1).cells.head.set("b<ref name=x>T</ref>")
    page.edited(Vector(rows(0).remove, rows(2).remove, moved)) should include("b<ref name=x>T")
  }

  it should "take 0 to 9 alone for the digits of a footnote's name" in
    isLost("<ref name=\u0661/>", "a<ref name=\u0661>T</ref>")

  /** The list in the caption shows what stands before it. */
  it should "see the footnotes beside a list in the caption of a picture" in {
    isLost("<gallery>\nFile:A.png|b<ref name=x/><references/>\n</gallery>")
    isKept("<gallery>\nFile:A.png|<references/><ref name=x/>\n</gallery>")
  }

  /** A line with a `#` is a comment there. */
  it should "see the footnotes of an image map" in {
    isLost("<imagemap>\nFile:A.png|b<ref name=x/>\n</imagemap>")
    isLost("<ref name=x/><imagemap>\nFile:A.png|b\n # <ref name=x>T</ref>\n</imagemap>")
    isLost(
      "<ref name=x/><imagemap>\nFile:A.png|b\nrect 0 0 9 9 [[B|<ref name=x>T</ref>]]\n</imagemap>"
    )
    isKept("<ref name=x/><imagemap>\nFile:A.png|b<ref name=x>T</ref>\n</imagemap>")
  }

  /** With the list the footnotes behind it count for another one. */
  it should "see a footnote that loses its text with a list" in {
    val cell = "<references/><ref name=x>T</ref>"
    def page(text: String) = s"<table><tr><td>$text</td></tr><tr><td>b</td></tr></table>"
    refused(without(page(cell) + "<ref name=x/>", cell)).getMessage should
      include("first a footnote that has its text only there")
    without(page("<references/>") + "<ref name=x>T</ref><ref name=x/>", "<references/>") should
      include("<table><tr><td>b")
    val parted = s"$footnote${page("c")}<ref name=x/>"
    refused(withRow(parted, "c", "<references/>")).getMessage should include("first a footnote")
    withRow(parted, "c", "d") should include("<td>d</td>")
  }

  /** The `|-` stands in the cell in HTML before it, or counts from before a caption. */
  it should "refuse a row whose going would change the attributes of the next one" in {
    val open = "{|\n<tr><td>a\n|- class=x\n| b\n|}"
    refused(without(open, "a\n|- class=x")).getMessage should include("first row 2 of table 1")
    val behind = "{|\n| z\n|- class=r\n|-\n| a\n|+ cap\n| b\n|}"
    refused(without(behind, "a")).getMessage should include("the page read otherwise")
    without(open.replace("a\n", "a</td></tr>\n"), "a") shouldBe "{|\n|- class=x\n| b\n|}"
  }

  it should "refuse a row in HTML in a table with empty lines between the rows" in {
    val gap = "text\n<table>\n<tr><td>a</td></tr>\n\n\n<tr><td>b</td></tr>\n</table>"
    refused(without(gap, "a")).getMessage should include("an empty line")
    refused(withRow(gap, "b", "x")).getMessage should include("an empty line")
    without(gap.replace("\n\n\n", "\n\n"), "a") should not include "<td>a"
    // a row that has no line for itself
    val shared = "<table>\n<tr>\n<td>a</td>\n</tr><tr><td>b</td></tr>\n\n\n</table>"
    refused(without(shared, "b")).getMessage should include("an empty line")
  }

  it should "refuse a row in HTML with a text in no cell before it" in {
    val page = "<table>\n<tr><th>h</th></tr>\n<tbody><tr><td>a</td></tr>\n</table>\nend"
    refused(without(page, "a")).getMessage should include("first a text in no cell of table 1")
    withRow(page, "a", "x") should include("<td>x</td>")
    val early = "<table>\n<tbody>\n<tr><td>a</td></tr>\n<tr><td>b</td></tr>\n</table>"
    refused(without(early, "a")).getMessage should include("first a text in no cell of table 1")
    without(early, "b") should not include "<td>b"
  }

  it should "see a call between rows behind other text" in {
    refused(withRow("{|\n| a\n|-\n''{{t}}''\n| b\n|}", "a", "x")).getMessage should
      include("a call stands between rows")
    val tags = "<table>\n<tbody>{{t}}\n<tr><td>a</td></tr></tbody></table>"
    refused(withRow(tags, "a", "x")).getMessage should include("a call stands between rows")
  }

  it should "drop a call before the cells, but no text in its line" in {
    val page = parse("{|\n| a\n|-\n{{t}} note\n| b\n|-\n{{t}} {{u}}\n| c\n|-\n| d\n{{t}} e\n|}")
    Swallowed.values.foreach: swallowed =>
      refused(row(page, "b").remove(swallowed)).getMessage should include("a text in no cell")
    refused(row(page, "c").remove).reason shouldBe EditRefusal.OtherCalls
    page.edited(Vector(row(page, "c").remove(Swallowed.Drop))) should not include "{{u}}"
    page.edited(Vector(row(page, "d\n{{t}} e").remove(Swallowed.Drop))) should not include "| d"
  }

  it should "tell that a table is not closed behind a call at the end of the page" in {
    val page = "{|\n| a\n|-\n| {{t}}"
    refused(without(page, "{{t}}")).getMessage should include("the table is not closed")
    refused(withRow("{|\n| a {{t}}", "a {{t}}", "x")).getMessage should include("is not closed")
    withRow("{|\n| a\n{{!}}}", "a", "x") shouldBe "{|\n| a\n|-\n| x\n{{!}}}"
  }

  /** The end of the italic text would end the tag too. */
  it should "refuse a new row with a mark behind a tag that it ends and begins itself" in {
    val page = "<i>o\n<table>\n<tr><td></i>b</td></tr></table>\ne"
    refused(withRow(page, "</i>b", "<i>''x")).getMessage should include("a bold or italic text")
  }

  it should "refuse a row of another table and of another page" in {
    val page = parse("{|\n| a\n|}\n{|\n| b\n|}")
    an[IllegalArgumentException] should be thrownBy
      page.tables.head.addRow(Vector("x"), row(page, "b"))
    val other = parse(page.source)
    val foreign = the[IllegalArgumentException] thrownBy
      page.tables.head.addRow(Vector("x"), row(other, "a"))
    foreign shouldNot be(an[EditRefusedException])
    val edit = the[IllegalArgumentException] thrownBy page.edited(Vector(row(other, "a").remove))
    edit shouldNot be(an[EditRefusedException])
    val seen = Wikitext.parseTranscluded("{|\n| a\n|}", syntax)
    an[IllegalArgumentException] should be thrownBy row(seen, "a").remove
    an[IllegalArgumentException] should be thrownBy seen.tables.head.addRow(Vector("x"))
  }

  it should "name the row at fault among several edits" in {
    val page = parse("{|\n| a\n|}\n<table><tr><td>''b</td></tr><tr><td>c''</td></tr></table>")
    val error = refused(page.edited(Vector(below(page, "a", "x"), row(page, "''b").remove)))
    error.getMessage should startWith("the change in row 1 of table 2 would")
  }

  it should "give two threads of one document the same" in {
    val page = parse("{|\n| a || b\n|-\n| c || d\n|}\n" * 50)
    val start = CountDownLatch(1)
    val pool = Executors.newFixedThreadPool(2)
    try
      val task: Callable[String] = () =>
        start.await()
        page.edited(page.tables.flatMap: table =>
          Vector(table.addRow(Vector("x", "y")), table.rows.head.remove))
      val done = Vector.fill(2)(pool.submit(task))
      start.countDown()
      done.map(_.get()).distinct shouldBe Vector("{|\n|-\n| c || d\n|-\n| x || y\n|}\n" * 50)
    finally pool.shutdown()
  }
