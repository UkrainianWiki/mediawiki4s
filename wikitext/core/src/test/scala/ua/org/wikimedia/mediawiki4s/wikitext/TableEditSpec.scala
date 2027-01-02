package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.concurrent.{Callable, CountDownLatch, Executors}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

class TableEditSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  private def cells(page: Document): Vector[TableCell] =
    page.tables.flatMap(table => table.caption ++ table.rows.flatMap(_.cells))

  /** The first cell of `page` with the text `old`. */
  private def cell(page: Document, old: String): TableCell =
    cells(page).find(_.text == old).getOrElse(fail(s"no cell $old"))

  /** `source` with `text` in its cell `old`. */
  private def after(source: String, old: String, text: String): String =
    val page = parse(source)
    page.edited(Vector(cell(page, old).set(text)))

  private final case class Case(source: String, old: String, text: String, after: String)

  private def check(cases: Case*): Unit = cases.foreach: one =>
    withClue(s"${one.source} ${one.old} -> ${one.text}: "):
      after(one.source, one.old, one.text) shouldBe one.after

  private def refusal(source: String, old: String, text: String): EditRefusal =
    withClue(s"$source $old -> $text: "):
      val refused = the[EditRefusedException] thrownBy after(source, old, text)
      if text.length > 3 then refused.getMessage should not include text
      refused.reason

  private def refused(reason: EditRefusal, source: String, old: String)(texts: String*): Unit =
    texts.foreach(text => withClue(s"$text: ")(refusal(source, old, text) shouldBe reason))

  behavior of "TableCell.set"

  it should "change the text and nothing else" in check(
    Case("{|\n| a || b\n|}", "b", "c", "{|\n| a || c\n|}"),
    Case("{|\n| a || b\n|}", "a", "longer", "{|\n| longer || b\n|}"),
    Case("{|\n|a||b\n|}", "a", "c", "{|\n|c||b\n|}"),
    Case("{|\n! a !! b\n|-\n| c\n|}", "b", "d", "{|\n! a !! d\n|-\n| c\n|}"),
    Case("{|\n|+ a\n| b\n|}", "a", "c", "{|\n|+ c\n| b\n|}"),
    Case("{|\n| class=\"x\" | a\n|}", "a", "b", "{|\n| class=\"x\" | b\n|}"),
    Case(
      "<table><td class=\"x\">a</td></table>",
      "a",
      "b",
      "<table><td class=\"x\">b</td></table>"
    ),
    Case("<table><tr><td>a<td>b</table>", "a", "c", "<table><tr><td>c<td>b</table>"),
    Case("{|\n<td>a</td>\n| b\n|}", "a", "c", "{|\n<td>c</td>\n| b\n|}"),
    Case("x\n{|\n| a", "a", "b", "x\n{|\n| b"),
    Case("{|\n| a\n|}", "a", "a", "{|\n| a\n|}")
  )

  it should "keep the blanks, the ends of lines and the comments around the text" in check(
    Case("{|\n|  a  ||  b\n|}", "a", "c", "{|\n|  c  ||  b\n|}"),
    Case("{|\n|\na\n\n| b\n|}", "a", "c", "{|\n|\nc\n\n| b\n|}"),
    Case("{|\n| <!--x--> a <!--y--> || b\n|}", "a", "c", "{|\n| <!--x--> c <!--y--> || b\n|}"),
    Case("{|\n| a<!--x-->b\n|}", "ab", "c", "{|\n| c\n|}"),
    Case("{|\r\n| a\r\n| b\r\n|}\r\n", "a", "c", "{|\r\n| c\r\n| b\r\n|}\r\n")
  )

  it should "replace a text of several lines, a list and a table whole" in check(
    Case("{|\n| a\nb\n\nc\n| d\n|}", "a\nb\n\nc", "x", "{|\n| x\n| d\n|}"),
    Case("{|\n|\n* a\n* b\n| d\n|}", "* a\n* b", "x", "{|\n|\nx\n| d\n|}"),
    Case("{|\n|\n{|\n| a\n|}\n| d\n|}", "{|\n| a\n|}", "x", "{|\n|\nx\n| d\n|}"),
    Case("{|\n| a\n| b\n|}", "a", "c\n* d", "{|\n| c\n* d\n| b\n|}"),
    Case("{|\n| a\n| b\n|}", "a", "\n* d", "{|\n| \n* d\n| b\n|}"),
    Case(
      "{|\n| a\n| b\n|}",
      "a",
      "\n{| class=x\n| c || d\n|}",
      "{|\n| \n{| class=x\n| c || d\n|}\n| b\n|}"
    )
  )

  it should "leave the blanks of a cell whose text goes" in check(
    Case("{|\n| a || b\n|}", "a", "", "{|\n|  || b\n|}"),
    Case("{|\n|a||b\n|}", "a", "", "{|\n|||b\n|}"),
    Case("<table><td>a</td></table>", "a", "", "<table><td></td></table>")
  )

  it should "put a text into an empty cell as its neighbour has it" in check(
    Case("{|\n| a || || c\n|}", "", "b", "{|\n| a || b || c\n|}"),
    Case("{|\n| a ||  || c\n|}", "", "b", "{|\n| a || b || c\n|}"),
    Case("{|\n| a |||| c\n|}", "", "b", "{|\n| a || b || c\n|}"),
    Case("{|\n|a||||c\n|}", "", "b", "{|\n|a||b||c\n|}"),
    Case("{|\n| a ||\n|}", "", "b", "{|\n| a || b\n|}"),
    Case("{|\n|\n| a\n|}", "", "b", "{|\n| b\n| a\n|}"),
    Case("{|\n|a\n|\n|}", "", "b", "{|\n|a\n|b\n|}"),
    Case("{|\n|\n|}", "", "b", "{|\n|b\n|}"),
    Case("{|\n| \n| a\n|}", "", "b", "{|\n| b\n| a\n|}"),
    Case("{|\n| a || <!--x--> || c\n|}", "", "b", "{|\n| a || b<!--x--> || c\n|}"),
    Case("{|\n! a !! !! c\n|}", "", "b", "{|\n! a !! b !! c\n|}"),
    Case("<table><td></td></table>", "", "b", "<table><td>b</td></table>"),
    Case("<table><td><td>c</table>", "", "b", "<table><td>b<td>c</table>"),
    Case("{|\n| a |||| c\n|}", "", "", "{|\n| a |||| c\n|}")
  )

  it should "put a blank before a text that would be another mark behind a |" in check(
    Case("{|\n|a\n|}", "a", "-1", "{|\n| -1\n|}"),
    Case("{|\n|a\n|}", "a", "+1", "{|\n| +1\n|}"),
    Case("{|\n|a\n|}", "a", "}", "{|\n| }\n|}"),
    Case("{|\n|a\n|}", "a", "<!--x-->-1", "{|\n| <!--x-->-1\n|}"),
    Case("{|\n|<!--x-->a\n|}", "a", "-1", "{|\n|<!--x--> -1\n|}"),
    Case("{|\n{{!}}a\n|}", "a", "-1", "{|\n{{!}} -1\n|}"),
    Case("{|\n|\n|}", "", "-1", "{|\n| -1\n|}"),
    Case("{|\n| a\n|}", "a", "-1", "{|\n| -1\n|}"),
    Case("{|\n|a||b\n|}", "b", "-1", "{|\n|a||-1\n|}"),
    Case("{|\n!a\n|}", "a", "-1", "{|\n!-1\n|}"),
    Case("{|\n|class=x|a\n|}", "a", "-1", "{|\n|class=x|-1\n|}"),
    Case("<table><td>a</td></table>", "a", "-1", "<table><td>-1</td></table>")
  )

  /** A template may give `-7 %`, and a function a number below zero. */
  it should "put a blank before a call behind a | that begins a line" in check(
    Case("{|\n|a\n|b\n|}", "a", "{{#expr:2-7}}", "{|\n| {{#expr:2-7}}\n|b\n|}"),
    Case("{|\n|a\n|}", "a", "{{t}} b", "{|\n| {{t}} b\n|}"),
    Case("{|\n|a\n|}", "a", "<!--x-->{{t}}", "{|\n| <!--x-->{{t}}\n|}"),
    Case("{|\n|<!--x-->a\n|}", "a", "{{t}}", "{|\n|<!--x--> {{t}}\n|}"),
    Case("{|\n{{!}}a\n|}", "a", "{{t}}", "{|\n{{!}} {{t}}\n|}"),
    Case("{|\n|\n|}", "", "{{t}}", "{|\n| {{t}}\n|}"),
    Case("{|\n| a\n|}", "a", "{{t}}", "{|\n| {{t}}\n|}"),
    Case("{|\n|a\n|}", "a", "b {{t}}", "{|\n|b {{t}}\n|}"),
    Case("{|\n|a||b\n|}", "b", "{{t}}", "{|\n|a||{{t}}\n|}"),
    Case("{|\n|class=x|a\n|}", "a", "{{t}}", "{|\n|class=x|{{t}}\n|}"),
    Case("{|\n!a\n|}", "a", "{{t}}", "{|\n!{{t}}\n|}"),
    Case("<table><td>a</td></table>", "a", "{{t}}", "<table><td>{{t}}</td></table>")
  )

  private val table = "{|\n| a || b\n|-\n| c\n|}\n]] }} </ref>"

  it should "take a | where it is a part of the text" in {
    Vector(
      "[[a|b]]",
      "{{a|b}}",
      "<nowiki>|</nowiki>",
      "a!!b",
      "c\n* d",
      "{{a|{{!}}}}",
      "a <b>c",
      "x]"
    )
      .foreach(text => cell(parse(after(table, "c", text)), text).text shouldBe text)
    // What stands before it is a link, or the cell has attributes already, or no mark looks for it.
    cell(parse(after(table, "c", "[[a]] | b")), "[[a]] | b"): Unit
    cell(parse(after("{|\n| class=x | c\n|}", "c", "a | b")), "a | b"): Unit
    cell(parse(after("<table><td>c</td></table>", "c", "a | b")), "a | b"): Unit
    cell(parse(after("<table><td>c</td></table>", "c", "a\n| b")), "a\n| b"): Unit
  }

  it should "refuse a text that would be more than one cell" in {
    refused(EditRefusal.Value, table, "c")(
      "a | b",
      "a || b",
      "a\n| b",
      "a\n! b",
      "a\n|-",
      "a\n|}",
      "a\n|+ b",
      "|",
      "a{{!}}b",
      "</td>",
      "</tr>",
      "<tr>",
      "<td>",
      "</table>",
      "\n{|\n| b",
      "{|\n| b\n|}",
      "[[a\n|b]]",
      "[[File:a.png|b || c]]"
    )
    refused(EditRefusal.Value, "{|\n! a !! b\n|}", "a")("a !! b", "a || b", "a\n! b", "a!!")
    refused(EditRefusal.Value, "{|\n!a!!b\n|}", "a")("c!")
    refused(EditRefusal.Value, "{|\n|+ a\n| b\n|}", "a")("a | b", "a\n| b", "</caption>", "a\n|-")
    refused(EditRefusal.Value, "<table><td>a</td></table>", "a")(
      "</td>",
      "<td>b",
      "<tr>",
      "\n{|\n|b"
    )
    refused(EditRefusal.Value, "{|\n<td>a</td>\n|}", "a")("b\n| c")
  }

  it should "refuse a second line in a cell with another one behind it in its line" in {
    refused(EditRefusal.Value, table, "a")("a\nb", "a\n* b", "\na", "\n{|\n| b\n|}")
    refused(EditRefusal.Value, "{|\n! a !! b\n|}", "a")("a\nb")
    after(table, "b", "a\nb") shouldBe table.replace("|| b", "|| a\nb")
  }

  /** The template gives the line's end, and what follows it is text. */
  it should "refuse a call with a line's end in a value there" in {
    val broken = Vector(
      "{{t|\nx}}",
      "{{t|x\n}}",
      "{{t|x<!--y-->\n}}",
      "{{t|x\n|y}}",
      "{{t|a=x\ny}}",
      "{{t|{{t|x\n}}}}",
      "{{t|a={{t|x\n}}}}",
      "{{t|[[a|b\nc]]}}",
      "{{{p|\nx}}}",
      "[[File:a.png|{{t|x\n}}]]"
    )
    refused(EditRefusal.Value, table, "a")(broken*)
    refused(EditRefusal.Value, "{|\n! a !! b\n|}", "a")(broken*)
    refused(EditRefusal.Value, "{|\n| a <td>b</td> || c\n|}", "a")(broken*)
    broken.foreach(text => after(table, "b", text) should include(text))
  }

  /** Each `|` of a `||` may be written as a call, and comments may stand between them. */
  private val seconds =
    Vector(
      "{{!}}{{!}}",
      "{{ ! }}{{ ! }}",
      "|{{!}}",
      "{{!}}|",
      "|<!--c-->|",
      "|<!--c--><!--\n-->{{!}}"
    )

  it should "refuse it however the mark of the next cell is written" in {
    seconds.foreach: mark =>
      refused(EditRefusal.Value, s"{|\n| a $mark b\n|}", "a")("{{t|x\n}}")
      refused(EditRefusal.Value, s"{|\n| a <!--d-->$mark b\n|}", "a")("{{t|x\n}}")
      refused(EditRefusal.Value, s"{|\n|+ a $mark b\n| c\n|}", "a")("{{t|x\n}}")
    refused(EditRefusal.Value, "{|\n! a !<!--c-->! b\n|}", "a")("{{t|x\n}}")
  }

  it should "take a call there that is written over several lines" in {
    Vector(
      "{{t\n|a=x\n|b=\ny\n}}",
      "{{t|1=\nx\n}}",
      "{{t\n|x}}",
      "{{t|{{t|a=x\n}}}}",
      "{{t|<!--\n-->x}}",
      "{{t|<nowiki>a\nb</nowiki>}}",
      "<ref>{{t|x\n}}</ref>",
      "<ref>{{{p|x\ny}}}</ref>",
      "{{{p\n|x}}}"
    ).foreach(text => after(table, "a", text) shouldBe table.replace("| a", s"| $text"))
    after("{|\n| a\n||b||c\n|}", "a", "{{t|x\n}}") shouldBe "{|\n| {{t|x\n}}\n||b||c\n|}"
  }

  it should "refuse a text with a bracket, a tag or a comment that is not closed" in {
    refused(EditRefusal.Value, table, "c")(
      "[[a",
      "[[a|b",
      "{{a",
      "{{{a",
      "<ref>a",
      "<nowiki>a",
      "<pre>a",
      "<ref",
      "<!-- a"
    )
    refused(EditRefusal.Value, "{|\n| a\n|}\n\n b", "a")("<blockquote>c", "x<ref>a</ref><ref>")
    refused(EditRefusal.Value, "<ref>\n{|\n| a\n|}\n</ref>", "a")("b</ref>")
  }

  it should "refuse a comment that one of the page would close" in {
    refusal("{|\n| a<!--x-->\n|}", "a", "<!-- b") shouldBe EditRefusal.Value
    refusal("{|\n| a<!--x-->\n|}", "a", "<!-->") shouldBe EditRefusal.Value
    after("{|\n| a<!--x-->\n|}", "a", "b <!--c-->") shouldBe "{|\n| b <!--c--><!--x-->\n|}"
  }

  /** MediaWiki reads its braces as text and ends the cell at its `|`. */
  it should "refuse a call that no page can answer" in {
    refusal("{|\n| a || b\n|}", "a", "{{c<b>|d}}") shouldBe EditRefusal.Value
    refusal("{|\n! a !! b\n|}", "a", "{{!!-->}}") shouldBe EditRefusal.Value
    refusal("{|\n| {{c<b>|d}} || b\n|}", "{{c<b>|d}}", "a") shouldBe EditRefusal.Page
    after("{|\n| a || b\n|}", "a", "{{c<b>}}") shouldBe "{|\n| {{c<b>}} || b\n|}"
  }

  /** A `<ref>` that is not closed takes the rest of its row, or of the table, into the cell. */
  it should "refuse to take away other cells that a tag has made a part of the text" in {
    def first(page: String): String = parse(page).tables.head.rows.head.cells.head.text
    Vector(
      "{|\n| a<ref>b || c\n|-\n| d<ref>e</ref>\n|}",
      "{|\n| a<ref>b\n| c</ref>\n|}",
      "<table><tr><td>a<ref>b</td><td>c<ref>d</ref></td></tr></table>"
    ).foreach: page =>
      withClue(page):
        refusal(page, first(page), "x") shouldBe EditRefusal.OtherCalls
        val read = parse(page)
        val cell = read.tables.head.rows.head.cells.head
        read.edited(Vector(cell.set("x", Swallowed.Drop))) should include("x")
    val two = "{|\n| a<ref>b\n|}\n{|\n| c</ref>\n|}"
    refusal(two, first(two), "x") shouldBe EditRefusal.OtherCalls
    Vector("b | c", "b\n\nc ! d", "[http://e.org f", "''b", "<b>c | d").foreach: note =>
      after(s"{|\n| a<ref>$note</ref> || e\n|}", s"a<ref>$note</ref>", "x") shouldBe
        "{|\n| x || e\n|}"
    val whole = "{|\n| a<ref>[[b|c]] {{d|e}}\n{|\n| f || g\n|}</ref>\n|}"
    after(whole, first(whole), "x") shouldBe "{|\n| x\n|}"
  }

  it should "replace a tag without wikitext in it, whatever it has" in {
    after(
      "{|\n| a<nowiki>b || c</nowiki>\n|}",
      "a<nowiki>b || c</nowiki>",
      "x"
    ) shouldBe "{|\n| x\n|}"
    after("{|\n| <pre>b\n| c</pre>\n|}", "<pre>b\n| c</pre>", "x") shouldBe "{|\n| x\n|}"
  }

  /** `class=c|||` would be a cell with the text `class=c` and one that begins with a `|`. */
  it should "leave a blank in a cell with attributes that is emptied before a ||" in {
    after("{|\n| class=c|a||b\n|}", "a", "") shouldBe "{|\n| class=c| ||b\n|}"
    after("{|\n| class=c| a ||b\n|}", "a", "") shouldBe "{|\n| class=c|  ||b\n|}"
    after("{|\n| a||b\n|}", "a", "") shouldBe "{|\n| ||b\n|}"
    after("{|\n||a||b\n|}", "a", "") shouldBe "{|\n|| ||b\n|}"
    after("{|\n|c||a||b\n|}", "a", "") shouldBe "{|\n|c||||b\n|}"
    after("{|\n|a||b\n|}", "a", "") shouldBe "{|\n|||b\n|}"
    after("{|\n| class=c|a\n|b\n|}", "a", "") shouldBe "{|\n| class=c|\n|b\n|}"
    after("{|\n! class=c|a!!b\n|}", "a", "") shouldBe "{|\n! class=c| !!b\n|}"
  }

  /** MediaWiki looks for its `|}` to the end of the page, whatever ends the table in HTML. */
  it should "leave it however that mark is written" in {
    seconds.foreach: mark =>
      withClue(mark):
        after(s"{|\n| class=q|a${mark}b\n|}", "a", "") shouldBe s"{|\n| class=q| ${mark}b\n|}"
        after(s"{|\n|+ class=q|a${mark}b\n|}", "a", "") shouldBe s"{|\n|+ class=q| ${mark}b\n|}"
  }

  it should "refuse a mark in a cell in HTML behind a table of marks without its end" in {
    val rest = "<table><tr><td>a</td><td>b</td></tr></table>"
    refusal(s"<table><tr><td>\n{|\n</td></tr></table>\n$rest", "a", "\n|-\nc") shouldBe
      EditRefusal.Value
    after(s"{|\n| d\n|}\n$rest", "a", "\n|-\nc") should startWith(
      "{|\n| d\n|}\n<table><tr><td>\n|-\nc<"
    )
  }

  /** What stands in a tag such as `<ref>` is a text of its own, with tables of its own. */
  it should "take a mark in a cell in HTML that no table of marks in the same tag is around" in {
    val cell = "<table><td>a</td></table>"
    Vector(
      s"{|\n| b <ref>$cell</ref>\n|}",
      s"{|\n| b\n\n<ref>$cell</ref>",
      s"<ref>\n{|\n| b\n</ref> $cell",
      s"<poem>\n{|\n| b <ref>$cell</ref>\n|}</poem>"
    ).foreach: page =>
      withClue(page):
        after(page, "a", "c\n| d") shouldBe page.replace("<td>a", "<td>c\n| d")
    Vector(
      s"{|\n| b $cell\n|}",
      s"<ref>\n{|\n| b $cell</ref>",
      s"{|\n| b <ref>\n{|\n| c\n|}</ref> $cell\n|}"
    ).foreach(refused(EditRefusal.Value, _, "a")("c\n| d"))
  }

  it should "refuse marks that count where the page is transcluded" in {
    refused(EditRefusal.Value, table, "c")(
      "<noinclude>a</noinclude>",
      "<includeonly>",
      "</onlyinclude>"
    )
    refusal("{|\n| a<noinclude>b</noinclude>c\n|}", "abc", "d") shouldBe EditRefusal.Page
    after(
      "{|\n| <noinclude>a</noinclude>\n|}",
      "a",
      "b"
    ) shouldBe "{|\n| <noinclude>b</noinclude>\n|}"
  }

  it should "refuse a text that changes what the page has elsewhere" in {
    refusal("{|\n| [[a || b]]\n|}", "[[a", "c") shouldBe EditRefusal.Page
    refusal("{|\n| [[a || b]]\n|}", "b]]", "c") shouldBe EditRefusal.Page
    refusal("{|\n| [[a || b\n|}", "b", "c]]") shouldBe EditRefusal.Page
    val line = "<table><td>a</td><td>''b'' c</td></table>"
    refusal(line, "a", "''d") shouldBe EditRefusal.Page
    after(line, "a", "''d''") shouldBe line.replace(">a<", ">''d''<")
  }

  /** MediaWiki has the cells in HTML of a line in one line there too. */
  it should "refuse a mark that changes the next cell in HTML of a table with marks" in {
    val html = "{|\n|-\n<td>a</td><td>''b''</td>\n|}"
    Vector("x ''", "''x", "'''''x").foreach: text =>
      withClue(text)(refusal(html, "a", text) shouldBe EditRefusal.Page)
    after(html, "a", "''x''") shouldBe html.replace(">a<", ">''x''<")
    refusal("{|\n| a <td>''b''</td>\n|}", "a", "x ''") shouldBe EditRefusal.Page
    refusal("{|\n| q\n| a <th>''b''</th>\n|}", "a", "''x") shouldBe EditRefusal.Page
    val apart = "{|\n| q\n<td>a</td>\n<td>''b''</td>\n|}"
    after(apart, "a", "''x") shouldBe apart.replace(">a<", ">''x<")
  }

  it should "refuse to take a mark that the next cell in HTML needs" in {
    val open = "{|\n|-\n<td>a ''</td><td>''b'' c</td>\n|}"
    Vector("", "a", "'''x").foreach: text =>
      withClue(text)(refusal(open, "a ''", text) shouldBe EditRefusal.Page)
    refusal("{|\n| a '' <td>''b'' c</td>\n|}", "a ''", "") shouldBe EditRefusal.Page
    val alone = "{|\n|-\n<td>''a</td><td>b</td>\n|}"
    after(alone, "''a", "") shouldBe alone.replace("''a", "")
    after(alone, "''a", "a") shouldBe alone.replace("''a", "a")
  }

  it should "set a cell of a table in a cell, and both at once where they are apart" in {
    val source = "{|\n| a\n{|\n| b || c\n|}\n| d\n|}"
    after(source, "b", "x") shouldBe source.replace("b", "x")
    val page = parse(source)
    page.edited(Vector(cell(page, "d").set("y"), cell(page, "c").set("x"))) shouldBe
      source.replace("c", "x").replace("d", "y")
    val outer = cell(page, "a\n{|\n| b || c\n|}")
    refusalOf(page, outer.set("y"), cell(page, "c").set("x")) shouldBe EditRefusal.Overlap
    page.edited(Vector(outer.set("y"))) shouldBe "{|\n| y\n| d\n|}"
  }

  it should "set a cell of a table with an indent and of one that a tag ends" in check(
    Case(":{|\n| a\n|}", "a", "b", ":{|\n| b\n|}"),
    Case("::  {| class=x\n| a\n|}", "a", "-1", "::  {| class=x\n| -1\n|}"),
    Case("{|\n| a\n</table>\nb", "a", "c", "{|\n| c\n</table>\nb"),
    Case("<ref>\n{|\n| a\n|}</ref>", "a", "b", "<ref>\n{|\n| b\n|}</ref>")
  )

  private val withCalls = "{|\n| a\n{{Row}}\n| b {{c}}\n{{{d}}}\n| {{e}}\n|-\n{{Row}}\n| f\n|}"

  it should "refuse to take a line away that begins with a call, unless it is told to" in {
    Vector("a\n{{Row}}", "b {{c}}\n{{{d}}}").foreach: old =>
      refusal(withCalls, old, "x") shouldBe EditRefusal.OtherCalls
      val page = parse(withCalls)
      page.edited(Vector(cell(page, old).set("x", Swallowed.Drop))) shouldBe
        withCalls.replace(old, "x")
    Vector("{{e}}", "f").foreach: old =>
      after(withCalls, old, "x") shouldBe withCalls.replace(old, "x")
    val nested = "{|\n| a\n{|\n|-\n{{Row}}\n| b\n|}\n|}"
    refusal(nested, "a\n{|\n|-\n{{Row}}\n| b\n|}", "x") shouldBe EditRefusal.OtherCalls
    // No mark of a table counts here, so a call gives no cell.
    after("<table><td>\n{{a}}</td></table>", "{{a}}", "x") shouldBe "<table><td>\nx</td></table>"
  }

  it should "give a cell a line that begins with a call" in {
    after("{|\n| a\n| b\n|}", "a", "c\n{{d}}") shouldBe "{|\n| c\n{{d}}\n| b\n|}"
  }

  it should "name the table, the row and the column in a refusal" in {
    val page = parse(s"$withCalls\n{|\n|+ x\n| [[y || z]]\n|}")
    def message(edit: => Edit): String =
      (the[EditRefusedException] thrownBy page.edited(Vector(edit))).getMessage
    message(cell(page, "f").set("g || h")) should startWith(
      "row 2, column 1 of table 1 cannot be set"
    )
    message(cell(page, "a\n{{Row}}").set("g")) should startWith("row 1, column 1 of table 1")
    message(cell(page, "x").set("g\n| h")) should startWith("the caption of table 2")
    message(cell(page, "z]]").set("g")) should endWith("a link")
  }

  private def refusalOf(page: Document, edits: Edit*): EditRefusal =
    (the[EditRefusedException] thrownBy page.edited(edits)).reason

  it should "name the edit at fault among several" in {
    val page = parse(
      "{{t|a=0}}\n<table><tr><td>a</td><td>b</td><td>''c'' d</td></tr></table>\n" +
        "{|\n| e || f {{t|a=1}}\n{|\n| g\n|}\n|}"
    )
    def message(edits: Edit*): String =
      (the[EditRefusedException] thrownBy page.edited(edits)).getMessage
    val inner = cell(page, "g")
    val outer = cells(page).find(_.tables.nonEmpty).getOrElse(fail())
    val wrong = cell(page, "b").set("''x")
    val calls = page.templates("t")
    val right = Vector(cell(page, "a"), cell(page, "e"), inner).map(_.set("x"))
    Vector(
      Vector(wrong),
      right :+ wrong,
      calls.map(_.set("a", "2")).toVector ++ right :+ wrong
    ).foreach: edits =>
      message(edits*) shouldBe "the change in row 1, column 2 of table 1 would have the page " +
        "read otherwise elsewhere, first a bold or italic text"
    val twice = "two edits change the same place: "
    message(inner.set("x"), inner.set("y")) shouldBe s"${twice}row 1, column 1 of table 3"
    message(right :+ outer.set("y")*) shouldBe
      s"${twice}row 1, column 2 of table 2 and row 1, column 1 of table 3"
    message(calls.head.set("a", "1"), calls.head.set("a", "2")) shouldBe
      s"${twice}a call outside of the tables"
  }

  it should "say what is in the old text of a cell" in {
    val page = parse("{|\n| a<noinclude>b</noinclude>\n|}")
    (the[EditRefusedException] thrownBy cell(page, "ab").set("x")).getMessage shouldBe
      "row 1, column 1 of table 1 cannot be set: the old text has a mark such as <noinclude>"
  }

  it should "refuse to set one cell twice, or a cell and a call in it" in {
    val page = parse("{|\n| {{t|a=1}} || || {{t|a=2}} x\n|}")
    val first = cell(page, "{{t|a=1}}")
    val calls = page.templates("t")
    refusalOf(page, first.set("x"), first.set("y")) shouldBe EditRefusal.Overlap
    refusalOf(page, cell(page, "").set("x"), cell(page, "").set("y")) shouldBe EditRefusal.Overlap
    refusalOf(page, cell(page, "").set(""), cell(page, "").set("")) shouldBe EditRefusal.Overlap
    refusalOf(page, first.set("x"), calls.head.set("a", "3")) shouldBe EditRefusal.Overlap
    refusalOf(page, first.set("x"), calls.head.set("b", "3")) shouldBe EditRefusal.Overlap
  }

  it should "refuse a cell with the only text of a footnote that others use" in {
    val page = "{|\n| a<ref name=x>T</ref> || b<ref name=x/>\n|}"
    refused(EditRefusal.Page, page, "a<ref name=x>T</ref>")("c", "", "a<ref name=x/>")
    after(page, "a<ref name=x>T</ref>", "c<ref name=x>U</ref>") should include("| c<ref name=x>U")
    after(page, "b<ref name=x/>", "c") should include("|| c")
  }

  /** The template gives two lines, and the `||` is text behind the second. */
  it should "refuse a cell with a line's end in a value of a call when a cell follows" in {
    refused(EditRefusal.Page, "{|\n| {{t|x|\n}} || b\n|}", "{{t|x|\n}}")("c")
    after("{|\n| {{t|x=1\n}} || b\n|}", "{{t|x=1\n}}", "c") shouldBe "{|\n| c || b\n|}"
    after("{|\n| {{t|x|\n}}\n| b\n|}", "{{t|x|\n}}", "c") shouldBe "{|\n| c\n| b\n|}"
  }

  /** MediaWiki makes a paragraph of them behind a line that begins a cell, but not behind one that
    * only ends it.
    */
  it should "refuse a line's end in a table in HTML with empty lines between the rows" in {
    val page = "<div>\n<table>\n<tr>\n<td>a</td>\n\n\n</table>"
    refused(EditRefusal.Page, page, "a")("b\nc", "{{t|\nb}}")
    refused(EditRefusal.Page, page.replace(">a<", ">a\nb<"), "a\nb")("c")
    after(page, "a", "b") should include("<td>b</td>")
    after(page.replace("\n\n\n", "\n\n"), "a", "b\nc") should include("<td>b\nc</td>")
  }

  it should "set cells and calls together" in {
    val page = parse("{{t|a=0}}\n{|\n| {{t|a=1}} || || {{t|a=2}} x\n|-\n| y\n|}")
    val calls = page.templates("t")
    val edits = Vector(
      cell(page, "y").set("z || z".replace(" || ", " ")),
      calls(2).set("b", "4"),
      calls(0).set("a", "long"),
      cell(page, "").set("v"),
      cell(page, "{{t|a=1}}").set("")
    )
    page.edited(edits) shouldBe "{{t|a=long}}\n{|\n|  || v || {{t|a=2|b=4}} x\n|-\n| z z\n|}"
  }

  it should "refuse an edit of another document and a page that is read as transcluded" in {
    val page = parse(table)
    val edit = cell(page, "c").set("d")
    val other = the[IllegalArgumentException] thrownBy parse(table).edited(Vector(edit))
    other should not be an[EditRefusedException]
    val transcluded = Wikitext.parseTranscluded(table, syntax)
    val refused = the[IllegalArgumentException] thrownBy cell(transcluded, "c").set("d")
    refused should not be an[EditRefusedException]
    refused.getMessage should include("as it is viewed")
  }

  it should "give two threads of one document the same" in {
    val threads = Executors.newFixedThreadPool(2)
    try
      val page = parse(s"{|\n${"|-\n| a || b\n" * 200}|}")
      val together = CountDownLatch(2)
      val task: Callable[String] = () =>
        together.countDown()
        together.await()
        page.edited(cells(page).filter(_.text == "a").map(_.set("c")))
      val done = Vector.fill(2)(threads.submit(task)).map(_.get())
      done.distinct shouldBe Vector(page.source.replace("| a", "| c"))
    finally threads.shutdown()
  }

  it should "read the page a second time only when a table is edited" in {
    val page = parse("{{t|a=1}}\n{|\n| b\n|}")
    val ofCall = page.templates("t").head.set("a", "2")
    ofCall.isOfTable shouldBe false
    cell(page, "b").set("c").isOfTable shouldBe true
    // No guard looks at it: this is what it would refuse.
    val wrong = Edit(page.mark, Vector(Edit.Change(Span(13, 14), "b || c")))
    page.edited(Vector(ofCall, wrong)) should include("b || c")
    val guarded = Edit(page.mark, wrong.changes, Edit.Part.Cell)
    refusalOf(page, guarded) shouldBe EditRefusal.Page
  }
