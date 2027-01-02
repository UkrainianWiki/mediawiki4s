package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

/** Pages changed by hand, as a wrong edit would change them, and as a right one does. */
class TableGuardSpec extends AnyFlatSpec with Matchers:

  private val files = NamespaceInfo(Namespace.File, "File", None, NamespaceInfo.Case.FirstLetter)
  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector(files)))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  /** What is told of `page` when each of `texts` takes the place of a word that is there once. */
  private def told(page: String, texts: (String, String)*): Option[String] =
    val changes = texts
      .map: (word, text) =>
        withClue(s"$word in $page: ")(page.split(java(word), -1).length shouldBe 2)
        val at = page.indexOf(word)
        Edit.Change(Span(at, at + word.length), text)
      .toVector
      .sortBy(change => (change.span.start, change.span.end))
    val after = changes.foldRight(page): (change, text) =>
      text.patch(change.span.start, change.text, change.span.end - change.span.start)
    TableGuard.damage(parse(page), changes, parse(after))

  private def java(word: String): String = s"\\Q$word\\E"

  private val table = "{|\n|+ cap\n! one !! two\n|-\n| three || four\n|-\n| five || six\n|}\nend"

  behavior of "TableGuard"

  it should "let a right change pass" in {
    told(table, "four" -> "x") shouldBe None
    told(table, "four" -> "") shouldBe None
    told(table, "six" -> "[[a|b]] {{c|d}}\n* e\n{|\n| f\n|}") shouldBe None
    told(table, "cap" -> "x", "one" -> "", "six" -> "longer than it was") shouldBe None
    told("<table><tr><td>one</td><td>two</td></tr></table>", "one" -> "x") shouldBe None
    told(s"$table [[a|b]] {{c}} <ref>d</ref>\n== e ==", "one" -> "x") shouldBe None
  }

  it should "let what a change takes away or brings with it pass" in {
    told("{|\n| [[a]] {{b}} <ref>c</ref>\n| d\n|}", "[[a]] {{b}} <ref>c</ref>" -> "x") shouldBe None
    told("{|\n| a\n{|\n| b\n|}\n| d\n|}", "{|\n| b\n|}" -> "x") shouldBe None
  }

  it should "let changes in a table of a table pass, and of both at once" in {
    val nested = "{|\n| one\n{|\n| two || three\n|}\n| four\n|}"
    told(nested, "two" -> "x") shouldBe None
    told(nested, "one" -> "x", "three" -> "") shouldBe None
    told(nested, "two" -> "longer", "four" -> "x") shouldBe None
  }

  it should "let a text at the end of an empty cell pass" in {
    val page = "{|\n|a||@||b\n|}".replace("@", "")
    val at = page.indexOf("||b")
    val change = Edit.Change(Span(at, at), "x")
    TableGuard.damage(parse(page), Vector(change), parse("{|\n|a||x||b\n|}")) shouldBe None
    val html = "<table><td><td>b</table>"
    val first = Edit.Change(Span(11, 11), "x")
    TableGuard.damage(parse(html), Vector(first), parse("<table><td>x<td>b</table>")) shouldBe None
  }

  it should "let a change of a call pass" in {
    told("{|\n| {{t|a=one}} || two\n|}", "one" -> "x") shouldBe None
    told("{{t|a=one}}\n{|\n| two\n|}", "one" -> "xyz", "two" -> "x") shouldBe None
  }

  it should "tell of a cell that is split" in {
    told(table, "three" -> "a || b") shouldBe Some("row 2, column 1 of table 1")
    told(table, "four" -> "a\n| b") shouldBe Some("row 2, column 2 of table 1")
    told(table, "one" -> "a !! b") shouldBe Some("row 1, column 1 of table 1")
  }

  it should "tell of a text that became attributes" in {
    told(table, "three" -> "class=a | b") shouldBe Some("row 2, column 1 of table 1")
  }

  it should "tell of a row that is lost and of one more" in {
    told("{|\n| one\n|-\n| two\n|}", "one\n|-" -> "one") should not be empty
    told(table, "four" -> "x\n|-\n| y") should not be empty
  }

  it should "tell of cells that a tag without its end takes over" in {
    told(s"$table<ref>a</ref>", "three" -> "<ref>x") should not be empty
    told(table, "three" -> "<!-- x") should not be empty
  }

  it should "tell of a header that became a cell" in {
    told("{|\n! one\n! two\n|}", "\n! t" -> "\n| t") shouldBe Some("row 1, column 2 of table 1")
  }

  it should "tell of a header that became a cell where it stood" in {
    told("{|\n! one || two\n|}", "! one " -> "| one ") shouldBe Some("row 1, column 2 of table 1")
  }

  it should "tell of the attributes of a cell and of a row" in {
    told("{|\n|one|two\n|}", "one|" -> "") shouldBe Some("row 1, column 1 of table 1")
    told("{|\n|- one\n| two\n|}", " one\n" -> "\n") shouldBe Some("row 1 of table 1")
  }

  it should "tell of the level of a heading" in {
    told("== one =", "one " -> "one =") shouldBe Some("a heading")
  }

  it should "tell of a cell that covers more rows or columns" in {
    told("{|\n| rowspan=2 | one\n| two\n|}", "rowspan=2" -> "rowspan=3") should not be empty
  }

  it should "tell of a link that is cut or comes up" in {
    told("{|\n| [[one || two]]\n|}", "[[one" -> "x") shouldBe Some("a link")
    told("{|\n| one || two]]\n|}", "one" -> "[[x") shouldBe Some("a link")
  }

  it should "tell of a call that lost its end or comes up" in {
    told("{{a|\n{|\n| one\n|}\n}}\n{{b}}", "one" -> "}}") should not be empty
    told("{|\n| one\n|}\n}}", "one" -> "{{x") should not be empty
  }

  it should "tell of a table that ends early and of one that goes on" in {
    told(table, "four" -> "x\n|}") shouldBe Some("table 1")
    told(table, "four" -> "x\n{|\n| y") should not be empty
    told("<table><td>one<td>two</table>", "one" -> "</table>") shouldBe Some("table 1")
  }

  it should "tell of a heading and of a tag" in {
    told("one\n== two ==\n<ref>three</ref>", "one\n" -> "x") shouldBe Some("a heading")
    told("<ref>one</ref> <poem>two</poem>", "one" -> "</ref>", "two" -> "x") should not be empty
  }

  it should "tell of a table's attributes and of a text in no cell" in {
    told("{| one\n| two\n|}", "{| one\n" -> "{|\none\n") should not be empty
    told("{|\none\n| two\n|}", "one\n" -> "|") should not be empty
  }

  /** Marks of bold and italic text and links to the web are read line by line, and so are cells in
    * HTML that stand on one line.
    */
  it should "tell of marks that change in the next cell of a line in HTML" in {
    val page = "<table><tr><td>one</td><td>''two'' three</td></tr></table>"
    told(page, "one" -> "''x") shouldBe Some("a bold or italic text")
    told(page, "one" -> "''x''") shouldBe None
    told("<table><td>one</td><td>a]</td></table>", "one" -> "[https://example.org b") shouldBe
      Some("a link to the web")
    told("<table><td>one</td><td>a</td></table>", "one" -> "[https://example.org b") shouldBe None
    told("<table><td>[//example.org b</td><td>one</td></table>", "one" -> "a]") shouldBe
      Some("a link to the web")
    told("<table><td>one</td><td>two</td></table>", "one" -> "''x") shouldBe None
    told("{|\n| one || ''two'' three\n|}", "one" -> "''x") shouldBe None
  }

  /** MediaWiki ends the outer list where the line of its item ends, and then the HTML does not. */
  it should "tell of the end of a line or a list in a table in HTML in the line of an item" in {
    val page = "* <table><td>one</td></table>"
    Vector(page, s"$page\nz", s"<blockquote>\n$page\nz").foreach: text =>
      withClue(text):
        told(text, "one" -> "\n# x") shouldBe Some("a list")
        told(text, "one" -> "x\ny") shouldBe Some("a list")
        told(text.replace("one", "one\n# b"), "one\n# b" -> "x") shouldBe Some("a list")
        told(text, "one" -> "x") shouldBe None
        // the line's end before the text stays
        told(text.replace("one", "\n* one"), "* one" -> "x") shouldBe Some("a list")
        told(text.replace("one", "\none"), "one" -> "* x") shouldBe Some("a list")
        told(text.replace("one", "\n* one"), "* one" -> "* x") shouldBe None
    val two = page.replace("one", "one\n# b\nc")
    told(two, "one\n# b\nc" -> "x\n# y\nz\nz") shouldBe None
    told("<table><td>\n* a</td><td>one</td></table>", "one" -> "x\n# y") shouldBe None
  }

  it should "tell of a list whose line goes on to a text between the rows" in {
    val page = "<table>\n<tr><td>\n* one</td></tr>\nk\nl\n<tr><td>b</td></tr></table>"
    told(page, "* one" -> "x") shouldBe Some("a text in no cell of table 1")
    told(page.replace("* one", "one"), "one" -> "* x") shouldBe Some("a text in no cell of table 1")
    told(page, "* one" -> "* x") shouldBe None
  }

  /** In the line of the list MediaWiki sees no cell begin, and makes no paragraphs behind it. */
  it should "tell of a cell that parts or joins the line of a list in a caption in HTML" in {
    val page = "<table><caption>\n: a</caption><tr><td>one</td><td>b\nc\nd</td></tr></table>"
    val parted = page.replace("one", "one\ntwo")
    told(page, "one" -> "x\ny") shouldBe Some("a list")
    told(parted, "one\ntwo" -> "x") shouldBe Some("a list")
    told(page, "one" -> "x") shouldBe None
    told(parted, "one\ntwo" -> "x\ny") shouldBe None
    told(page.replace(": a", "a"), "one" -> "x\ny") shouldBe None
  }

  it should "tell of a link to the web whose line a cell between parts or joins" in {
    val page = "<table><td>[//example.org b</td><td>one</td><td>c]</td></table>"
    told(page, "one" -> "\nx") shouldBe Some("a link to the web")
    told(page.replace("one", "one\n"), "one\n" -> "x") shouldBe Some("a link to the web")
    told(page, "one" -> "x") shouldBe None
    told(page.replace("]", ""), "one" -> "\nx") shouldBe None
  }

  /** They are gone from the line when MediaWiki looks for links to the web. */
  it should "look for the end of a link to the web behind links, tags and comments" in {
    val hidden = Vector("[[a]]", "[[a|b\nc]]", "<nowiki>]</nowiki>", "<ref>]</ref>", "<!--]\n-->")
    hidden.foreach: text =>
      withClue(text):
        val open = s"<table><td>[//example.org b</td><td>$text</td><td>one</td></table>"
        told(open, "one" -> "x]") shouldBe Some("a link to the web")
        told(open.replace("one", "one]"), "one]" -> "x") shouldBe Some("a link to the web")
        told(
          s"<table><td>one</td><td>$text</td></table>",
          "one" -> "[//example.org b"
        ) shouldBe None
  }

  it should "look for the end of a link to the web in the texts that go and come" in {
    val open = "<table><td>[//example.org b</td><td>one</td></table>"
    Vector("[[a]]", "<nowiki>]</nowiki>").foreach: hidden =>
      withClue(hidden):
        told(open.replace("one", hidden), hidden -> "x]") shouldBe Some("a link to the web")
        told(open.replace("one", "one]"), "one]" -> hidden) shouldBe Some("a link to the web")
        told(open, "one" -> hidden) shouldBe None
    val page = "<table><td>one</td><td>two</td></table>"
    told(page, "one" -> "[//example.org x", "two" -> "y]") shouldBe Some("a link to the web")
    told(page, "one" -> "[//example.org x]", "two" -> "y]") shouldBe None
    told(page.replace("two", "two]"), "one" -> "[//example.org x", "two]" -> "y") shouldBe None
  }

  it should "look for the beginning of one outside of links, tags and comments" in {
    val link = "[//example.org b"
    Vector(s"<!--$link-->", s"<nowiki>$link</nowiki>", s"[[a|$link]]", s"<ref>$link</ref>").foreach:
      text =>
        val page = s"<table><td>$text</td><td>one</td><td>c</td></table>"
        withClue(text)(told(page, "one" -> "x]") shouldBe None)
  }

  it should "look for the end of a link to the web in its line only" in {
    val page = "<table><td>one</td><td>b</td></table>\nc]"
    told(page, "one" -> "[//example.org x") shouldBe None
    told(page.replace("\n", ""), "one" -> "[//example.org x") shouldBe Some("a link to the web")
  }

  /** What stands in a tag such as `<ref>` is a text of its own. */
  it should "look for both ends of a link to the web in the same tag" in {
    def inTag(tag: String, first: String, second: String): String =
      s"<$tag><table><td>$first</td><td>$second</td></table></$tag>"
    Vector("ref", "poem").foreach: tag =>
      withClue(tag):
        told(inTag(tag, "one", "c]"), "one" -> "[//example.org x") shouldBe
          Some("a link to the web")
        told(inTag(tag, "[//example.org b", "one"), "one" -> "x]") shouldBe
          Some("a link to the web")
        told(s"${inTag(tag, "one", "c")} d]", "one" -> "[//example.org x") shouldBe None
        told(s"[//example.org b ${inTag(tag, "one", "c")}", "one" -> "x]") shouldBe None
    val inTags = s"<poem>${inTag("ref", "one", "c")} d]</poem>"
    told(inTags, "one" -> "[//example.org x") shouldBe None
    told(inTags.replace("<td>c", "<td>c]"), "one" -> "[//example.org x") shouldBe
      Some("a link to the web")
    val behind = "<table><td><ref>a</ref>one</td><td>c]</td></table>"
    told(behind, "one" -> "[//example.org x") shouldBe Some("a link to the web")
  }

  it should "see the beginning of a link to the web with a comment in it" in {
    Vector("[<!--c-->//example.org x", "[ht<!--]-->tps://example.org x").foreach: link =>
      withClue(link):
        told("<table><td>one</td><td>c]</td></table>", "one" -> link) shouldBe
          Some("a link to the web")
        told(s"<table><td>$link</td><td>one</td></table>", "one" -> "x]") shouldBe
          Some("a link to the web")
  }

  it should "take only what the wiki has as the beginning of an address for one" in {
    val page = "<table><td>one</td><td>c]</td></table>"
    told(page, "one" -> "[example:x y") shouldBe None
    told(page, "one" -> "[example://x y") shouldBe None
    told(page, "one" -> "[MAILTO:x@example.org y") shouldBe Some("a link to the web")
  }

  /** MediaWiki reads the caption of a file with the line around it, but not the label of a link. */
  it should "look for both ends of a link to the web in the caption of a file" in {
    val table = "<table><td>one</td><td>c]</td></table>"
    val first = "<table><td>[//example.org b</td><td>one</td></table>"
    Vector("[[File:a.png|thumb|", "[[File:a.png|thumb|d [[File:b.png|thumb|").foreach: file =>
      val end = if file.contains("b.png") then "]]]]" else "]]"
      withClue(file):
        told(s"$file$table$end", "one" -> "[//example.org x") shouldBe Some("a link to the web")
        told(s"$file$first$end", "one" -> "x]") shouldBe Some("a link to the web")
        told(s"$file${table.replace("]", "")}$end d]", "one" -> "[//example.org x") shouldBe
          Some("a link to the web")
    told(s"[[a|$table]]", "one" -> "[//example.org x") shouldBe None
    told(s"[[File:a.png|thumb|link=[//example.org b|$table]]", "c]" -> "c") shouldBe None
  }

  it should "take no protocol without an address for the beginning of a link to the web" in {
    Vector("[https:// x", "[//", "[https://<b>x</b>", "[https://<nowiki>x</nowiki> y").foreach:
      text =>
        withClue(text):
          told("<table><td>one</td><td>c]</td></table>", "one" -> text) shouldBe None
          told(s"<table><td>$text</td><td>one</td></table>", "one" -> "x]") shouldBe None
  }

  /** The template gives it, and MediaWiki pairs the marks of each line. */
  it should "tell of marks in a line that a value of a call in another cell parts" in {
    val page = "<table><tr><td>@</td><td>'''b</td><td>''c</td></tr></table>"
    val lines = "{{t|\nx}}"
    told(page, "@" -> lines) shouldBe Some("a bold or italic text")
    told(page.replace("@", lines), lines -> "x") shouldBe Some("a bold or italic text")
    told(page, "@" -> "{{t|a=\nx\n}}") shouldBe None
    told(page, "@" -> "{{t|a=x\ny}}") shouldBe Some("a bold or italic text")
    told(page.replace("'", ""), "@" -> lines) shouldBe None
    told(page.replace("<td>'", "\n<td>'"), "@" -> lines) shouldBe None
  }

  it should "tell of a new row that reads otherwise than it was made, or in another table" in {
    val before = parse("{|\n| a\n|}")
    val at = before.source.indexOf("|}")
    val change = Edit.Change(Span(at, at), "|-\n| x\n")
    val after = parse(Edit.put(Vector(change), before.source))
    val row = RowShape.of(after.tables.head.rows.last, at)
    def told(table: Int, row: RowShape): Option[String] = TableGuard.damageBy(
      before,
      Vector(Edit.Made(change, Edit.Part.NewRow("the row", table, row))),
      after
    )
    told(0, row) shouldBe None
    told(1, row) shouldBe Some("the row")
    told(0, row.copy(cells = row.cells.map((_, covered) => (true, covered)))) shouldBe
      Some("the row")
    told(0, row.moved(1)) shouldBe Some("the row")
  }

  /** What MediaWiki links behind the end of a link in the label depends on that. */
  it should "tell of a link in the label of one that goes on over the cell" in {
    val row = "<table><tr><td>[//e.org a</td><td>@</td><td>[//e.org b] c</td></tr></table>"
    told(row, "@" -> "[[x]]") shouldBe Some("a link to the web")
    told(row.replace("@", "[[x]]"), "[[x]]" -> "y") shouldBe Some("a link to the web")
    told(row, "@" -> "x") shouldBe None
  }

  it should "look at the line of a cell in HTML that the end of the page ends" in {
    told("<table><td>[//example.org b</td><td>one", "one" -> "x]") shouldBe
      Some("a link to the web")
  }

  /** MediaWiki makes no `<pre>` of lines with a blank after a `<blockquote>`, until one ends. */
  it should "tell of a quotation that goes on behind a cell" in {
    told("{|\n| one\n|}\n\n pre", "one" -> "<blockquote>x") shouldBe Some("a quotation")
    told("{|\n| one\n|}\n\n pre", "one" -> "<blockquote>x</blockquote>") shouldBe None
    told("{|\n| <blockquote>one\n|}\n\n pre", "<blockquote>one" -> "x") shouldBe Some("a quotation")
    told("{|\n| <blockquote>one\n|}\n\n pre", "one" -> "x") shouldBe None
  }

  /** MediaWiki ends a table by the indent of the last `{|` before its `|}`. */
  /** MediaWiki ends the list behind the line, and its `</li>` ends that item as well. */
  it should "tell of a list whose line goes on to an item in HTML without its end" in {
    val page = "<table><tr><td>\n@</td><td><li>b\nc</td></tr></table>"
    told(page, "@" -> "* a") shouldBe Some("a list")
    told(page.replace("@", "* a"), "* a" -> "x") shouldBe Some("a list")
  }

  /** MediaWiki looks for no tags in the line of a list. */
  it should "not see a quotation that begins in the line of a list" in {
    val page = "* <blockquote>\n<table><tr><td>@</td><td>b\n c</td></tr></table>"
    told(page, "@" -> "<blockquote>x") shouldBe Some("a quotation")
    told(page.replace("@", "<blockquote>x"), "<blockquote>x" -> "@") shouldBe Some("a quotation")
    told(page, "@" -> "x") shouldBe None
  }

  it should "tell of a table in a cell that takes the indent of the one around it" in {
    told(":{|\n| one\n|}\nend", "one" -> "\n{|\n| x\n|}") shouldBe Some("the indent of a table")
    told(":{|\n| \n{|\n| x\n|}\n|}\nend", "\n{|\n| x\n|}" -> "one") shouldBe
      Some("the indent of a table")
    told("{|\n| one\n|}\nend", "one" -> "\n{|\n| x\n|}") shouldBe None
    told("{|\n| one\n|}\n:{|\n| two\n|}\n", "one" -> "\n{|\n| x\n|}") shouldBe None
  }

  /** It opens the bold text again behind the italic one that ends in the third cell. */
  it should "tell of a mark without an end when more marks follow in the line" in {
    val page = "<table><td>''a</td><td>one</td><td>b'' c</td></table>"
    told(page, "one" -> "'''x") shouldBe Some("a bold or italic text")
    told(page.replace("one", "'''one"), "'''one" -> "x") shouldBe Some("a bold or italic text")
    told("<table><td>one</td><td>b</td></table>\n''c''", "one" -> "'''x") shouldBe None
    // It ends at the end of the line, and with it the tag there.
    val tag = "<table><td>one</td><td><i>a\nb</td></table>"
    told(tag, "one" -> "''x") shouldBe Some("a bold or italic text")
    told(tag.replace("one", "''one"), "''one" -> "x") shouldBe Some("a bold or italic text")
    told(tag, "one" -> "''x''") shouldBe None
    told(tag, "one" -> "'''x") shouldBe None
    told(tag.replace("<i>", "<b>"), "one" -> "'''x") shouldBe Some("a bold or italic text")
  }

  /** With the text it ends the tag that is open around the table, for the rest of the page. */
  it should "tell of a mark without an end behind a tag without one" in {
    val page = "a <i>b\n<table><td>one</td></table>\nc"
    val (marked, bold) = (page.replace("one", "''one"), page.replace("<i>", "<b>"))
    told(page, "one" -> "''x") shouldBe Some("a bold or italic text")
    told(marked, "''one" -> "x") shouldBe Some("a bold or italic text")
    told(marked, "''one" -> "'''x") shouldBe Some("a bold or italic text")
    told(bold, "one" -> "'''x") shouldBe Some("a bold or italic text")
    told(bold, "one" -> "''x") shouldBe None
    told(page, "one" -> "''x''") shouldBe None
    told(page, "one" -> "''x\ny") shouldBe None
    told(page.replace("b\n", "b</i>\n"), "one" -> "''x") shouldBe None
  }

  /** The lines of a list go on to the end of the line, and its end ends one in HTML around it. */
  it should "tell of a list that ends another one around the table" in {
    val page = "<ul><li>a<ul><li><table><td>one</td></table>\nx</li><li>b</li></ul></li></ul>"
    told(page, "one" -> "\n* x") shouldBe Some("a list")
    told(page, "one" -> "\n* x\n") shouldBe None
    told("<table><td>one</td></table>\n* a\n* b", "one" -> "\n* x") shouldBe Some("a list")
    told("<table><td>one</td></table>\n\n* a\n* b", "one" -> "\n* x") shouldBe None
  }

  /** Its `</dl>` stands behind the line of its last item, so behind the table in HTML. The indent
    * of the first table stays open, as the last `{|` in it has another one.
    */
  it should "tell of a list with : that ends an indent left open before it" in {
    val open = ":{|\n| a\n{|\n| b\n|}\n|}\n"
    val page = s"$open<table><tr><td>one</td></tr></table>\nend"
    for text <- Vector("\n: x", "\n; x", "\n*: x") do
      withClue(text)(told(page, "one" -> text) shouldBe Some("a list"))
    for text <- Vector("\n* x", "\n: x\n", "\n: x\ny", "<dl><dd>x</dd></dl>") do
      withClue(text)(told(page, "one" -> text) shouldBe None)
    told(page.replace("one", "\n: one"), ": one" -> "x") shouldBe Some("a list")
    // one list with the line of the cell before
    val next = page.replace("<td>one", "<td>\n: c</td></tr><tr><td>\none")
    told(next, "one" -> ": x") shouldBe Some("a list")
    told(next.replace("one", ": one"), ": one" -> "x") shouldBe Some("a list")
    told(next, "one" -> "* x") shouldBe None
    // no list, and one whose line ends with the text
    told(page, "one" -> ": x") shouldBe None
    told(page.replace("one", "one\n"), "one" -> "\n: x") shouldBe None
    told(page.replace(open, ":{|\n| a\n|}\n"), "one" -> "\n: x") shouldBe None
    told(page.replace(open, "::{|\n| a\n:{|\n| b\n|}\n|}\n"), "one" -> "\n: x") shouldBe
      Some("a list")
    told(page.replace(open, "::{|\n| a\n</table>\n"), "one" -> "\n: x") shouldBe Some("a list")
  }

  /** In the line of a list it does not see that one begins or ends, and then makes a `<pre>` of
    * lines with a blank where it made none.
    */
  it should "tell of a list in the line of a quotation" in {
    val page = "<table><td>one</td><td><blockquote>b</td></table>\n\n c"
    told(page, "one" -> "\n* x") shouldBe Some("a list")
    told(page.replace("one", "\n* one"), "* one" -> "x") shouldBe Some("a list")
    told(page.replace("<block", "</block"), "one" -> "\n* x") shouldBe Some("a list")
    told(page, "one" -> "\n* x\n") shouldBe None
    told(page.replace("<td><block", "\n<td><block"), "one" -> "\n* x") shouldBe None
  }

  /** In the line of a list it looks for no tag that begins a cell, and makes no paragraphs then. */
  it should "tell of a list that ends in the line of a caption in HTML" in {
    val page = "<table><caption>one</caption><tr><td>\n\nb\n\nc</td></tr></table>"
    told(page, "one" -> "\n* x") shouldBe Some("a list")
    told(page, "one" -> "\n: x") shouldBe Some("a list")
    told(page.replace("one", "\n* one"), "* one" -> "x") shouldBe Some("a list")
    for text <- Vector("\n* x\n", "\n* x\ny", "\nx") do
      withClue(text)(told(page, "one" -> text) shouldBe None)
  }

  /** MediaWiki ends it where it ends the one around it, with an empty row more. */
  it should "tell of a table without its end in the text that goes" in {
    val page = "<table><tr><td>\n{|\n</td><td>x</td></tr></table>"
    told(page, "\n{|\n</td><td>x</td></tr></table>" -> "z") shouldBe Some(
      "a table without its end"
    )
    told("{|\n| a\n{|\n<table><td>b</table>\n|}\nend", "\n{|\n<table><td>b</table>" -> "") shouldBe
      Some("a table without its end")
    told("{|\n|+ <table>\n| b\n|}\nend", "<table>\n| b\n|}\nend" -> "a") shouldBe
      Some("a table without its end")
  }

  /** In the line of a mark it splits the text behind a `</table>` at each `||`, and else not. */
  it should "tell of a new line before the end in HTML of a table of marks" in {
    val page = "{|\n| one</table> || b\n"
    told(page, "one" -> "a\nc") shouldBe Some("a table that ends in HTML")
    told(page, "one" -> "a") shouldBe None
    told("{|\n| one\n</table> || b\n", "one" -> "a\nc") shouldBe None
  }

  /** In lines with a tag of a cell MediaWiki begins or ends the paragraphs of what follows. */
  it should "tell of a new line before a text that is in no cell of a table in HTML" in {
    val page = "<table><tr><td>one</td></tr> b\nc\n<tr><td>two</td></tr></table>"
    told(page, "one" -> "\na") shouldBe Some("a text in no cell of table 1")
    told(page, "one" -> "<div>a</div>") shouldBe Some("a text in no cell of table 1")
    told(page, "one" -> "x") shouldBe None
    told(page, "two" -> "\nd") shouldBe None
    told("<table><td>one</td><caption>a\nb</caption></table>", "one" -> "c\nd") shouldBe
      Some("a caption behind the cells of table 1")
  }
