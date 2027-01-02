package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.concurrent.Executors

import scala.concurrent.duration.DurationInt
import scala.concurrent.{Await, ExecutionContext, Future}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

/** The tables of a page, cut as MediaWiki cuts them. */
class TableReaderSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(
    TitleCodec(
      Vector(Namespace.File -> "File", Namespace.Category -> "Category").map((id, name) =>
        NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter)
      )
    )
  )

  private def page(text: String): Document = Wikitext.parse(text, syntax)

  /** The texts of the cells of every row of the tables. */
  private def texts(text: String): Vector[Vector[Vector[String]]] =
    page(text).tables.map(_.rows.map(_.cells.map(_.text)))

  private def only(text: String): Vector[Vector[String]] = texts(text) match
    case Vector(table) => table
    case tables        => fail(s"${tables.size} tables")

  private def loose(text: String): Vector[Vector[String]] =
    val read = page(text)
    read.tables.map(_.loose.map(read.text))

  "The tables of a page" should "have their rows, on one line or on several" in {
    val text = """{| class="wikitable"
                 |! Name !! Target || Result
                 |! Comment
                 ||-
                 || One || 1 || 2 !! 3
                 || four
                 ||- style="color: red"
                 || Two
                 ||}""".stripMargin
    only(text) shouldBe Vector(
      Vector("Name", "Target", "Result", "Comment"),
      Vector("One", "1", "2 !! 3", "four"),
      Vector("Two")
    )
    val table = page(text).tables.head
    table.rows.map(_.cells.map(_.isHeader).distinct) shouldBe
      Vector(Vector(true), Vector(false), Vector(false))
    page(text).text(table.attributes) shouldBe "class=\"wikitable\""
    table.rows.map(row => page(text).text(row.attributes)) shouldBe
      Vector("", "", "style=\"color: red\"")
  }

  it should "have a caption and the heading of their section" in {
    val text = """== '''First''' ==
        |{|
        ||+ class="x" | '''Of the first'''
        |goes on
        |! Name
        ||}
        |=== Second ===
        |{|
        || a
        ||}""".stripMargin
    val read = page(text)
    read.tables.map(_.section.map(heading => read.text(heading.span))) shouldBe
      Vector(Some("== '''First''' =="), Some("=== Second ==="))
    read.tables.flatMap(_.section) shouldBe read.nodes.collect { case one: Node.Heading => one }
    read.tables.map(_.caption.map(_.text)) shouldBe
      Vector(Some("'''Of the first'''\ngoes on"), None)
    read.tables.map(_.rows.size) shouldBe Vector(1, 1)
  }

  it should "keep the lines of a cell, and nothing of a comment" in {
    only("""{|
           || a<!-- | b
           ||- --> c
           |* one | two
           |
           |* three || four
           || <!-- 5 -->6
           ||}""".stripMargin) shouldBe Vector(Vector("a c\n* one | two\n\n* three || four", "6"))
  }

  it should "lose the attributes of a cell but none of its marks" in {
    only("""{|
           || align="right" | '''7''' || [[Example|label]] || ''it'' || a | b | c
           ||}""".stripMargin) shouldBe
      Vector(Vector("'''7'''", "[[Example|label]]", "''it''", "b | c"))
  }

  it should "be read one in another, each in its cell" in {
    val text = """{|
            || 12
            |{|
            || inner
            ||} behind
            || after
            ||-
            || next
            ||}""".stripMargin
    texts(text) shouldBe Vector(
      Vector(Vector("12\n{|\n| inner\n|} behind", "after"), Vector("next")),
      Vector(Vector("inner"))
    )
    val tables = page(text).tables
    val read = page(text)
    read.tables.head.rows.map(_.cells.map(_.tables)) shouldBe
      Vector(Vector(Vector(read.tables.last), Vector.empty), Vector(Vector.empty))
    tables.map(table => page(text).text(table.span)).last shouldBe "{|\n| inner\n|}"
  }

  it should "end where MediaWiki ends them" in {
    texts("{|\n| a\n|} || b\n| c") shouldBe Vector(Vector(Vector("a")))
    texts("{|\n| a\n\nb") shouldBe Vector(Vector(Vector("a\n\nb")))
    texts("{|\n| a\n|}\n|}\n|-\n| b\n{|") shouldBe Vector(Vector(Vector("a")), Vector.empty)
    page("a\n{|\n| b").tables.map(_.span) shouldBe Vector(Span(2, 8))
    texts("|-\n| a\n|}") shouldBe Vector.empty
  }

  it should "begin after blanks, colons and what is no text, and after nothing else" in {
    val table = Vector(Vector(Vector("a")))
    texts("  {|\n  | a\n  |}") shouldBe table
    texts(": :{|\n| a\n|}") shouldBe Vector.empty
    texts(" :: {|\n| a\n|}") shouldBe table
    texts("<!-- b -->{|\n| a\n|}") shouldBe table
    texts("{<!-- b -->|\n| a\n|}") shouldBe table
    texts("<div>{|\n| a\n|}</div>") shouldBe Vector.empty
    texts("<nowiki/>{|\n| a\n|}") shouldBe Vector.empty
    texts("{|\r\n| a\r\n|}\r\n") shouldBe table
    texts("<includeonly>\n{|\n| b\n|}</includeonly>\n{|\n| a\n|}") shouldBe table
    texts("<nowiki>\n{|\n| b\n|}</nowiki>\n{|\n| a\n|}") shouldBe table
  }

  it should "be cut at a | that MediaWiki does not see in a link, and at none in other pieces" in {
    only("{|\n| [[a||b]] || c\n|}") shouldBe Vector(Vector("[[a", "b]]", "c"))
    only("{|\n| x [[a|b]] | c || -{d|e}-\n|}") shouldBe Vector(Vector("x [[a|b]] | c", "-{d|e}-"))
    only("{|\n| {{a||b\n|-\n|c}} || {{{a|b||c}}} || d\n|}") shouldBe
      Vector(Vector("{{a||b\n|-\n|c}}", "{{{a|b||c}}}", "d"))
    only("{|\n| <nowiki>a || b\n|-</nowiki> || <math>|x||</math>\n|}") shouldBe
      Vector(Vector("<nowiki>a || b\n|-</nowiki>", "<math>|x||</math>"))
    only("{|\n| a<ref>b || c\n| d</ref> || e\n|}") shouldBe
      Vector(Vector("a<ref>b || c\n| d</ref>", "e"))
    only("{|\n| {{open || 6\n|}") shouldBe Vector(Vector("{{open", "6"))
  }

  it should "not be cut in an HTML tag, which MediaWiki has read by then" in {
    only("{|\n| <span title=\"a||b\n| c\">d</span> || e\n|}") shouldBe
      Vector(Vector("<span title=\"a||b\n| c\">d</span>", "e"))
    only("{|\n| <foo a||b> || c\n|}") shouldBe Vector(Vector("<foo a", "b>", "c"))
    only("{|\n! <foo a!!b> !! c < d !! e\n|}") shouldBe
      Vector(Vector("<foo a", "b>", "c < d", "e"))
    only("{|\n! <b title=\"a!!b\">c</b> !! d\n|}") shouldBe
      Vector(Vector("<b title=\"a!!b\">c</b>", "d"))
  }

  it should "take {{!}} for the | that it gives" in {
    only("{{{!}} class=\"a\"\n{{!}} b {{!}}{{!}} style=\"c\" {{!}} d\n{{!}}-\n| e\n{{!}}}") shouldBe
      Vector(Vector("b", "d"), Vector("e"))
    texts("{{a|\n{{{!}}\n{{!}} b\n{{!}}}\n}}") shouldBe Vector.empty
  }

  it should "have the places of all their parts" in {
    val text = "a\n{| b\n|-  c \n| d | e || f\n|+ g\n! h\ni\n|}"
    val read = page(text)
    val table = read.tables.head
    val cells = table.rows.flatMap(_.cells)
    read.text(table.span) shouldBe text.drop(2)
    read.text(table.attributes) shouldBe "b"
    table.rows.map(row => read.text(row.span)) shouldBe Vector("|-  c \n| d | e || f", "! h\ni")
    table.rows.map(row => read.text(row.attributes)) shouldBe Vector("c", "")
    cells.map(cell => read.text(cell.span)) shouldBe Vector("| d | e ", "|| f", "! h\ni")
    cells.map(cell => read.text(cell.content)) shouldBe Vector(" e ", " f", " h\ni")
    cells.map(cell => read.text(cell.attributes)) shouldBe Vector("d", "", "")
    table.caption.map(cell => read.text(cell.span)) shouldBe Some("|+ g")
    cells(1).attributes shouldBe Span(cells(1).content.start, cells(1).content.start)
  }

  it should "tell which links and calls stand in a cell" in {
    val read = page("[[a]]\n{|\n| [[b]] {{c}} || [[d]]\n|}")
    val cell = read.tables.head.rows.head.cells.head
    read.links.filter(cell.contains).map(link => read.text(link.span)) shouldBe Vector("[[b]]")
    read.templates.filter(call => cell.contains(call.node)) should have size 1
  }

  it should "stand in tags that hold wikitext too, in the order of the text" in {
    texts("{|\n| a<ref>\n{|\n| b\n|}</ref>\n|}\n{|\n| c\n|}").map(_.flatten.last) shouldBe
      Vector("a<ref>\n{|\n| b\n|}</ref>", "b", "c")
    page("== a ==\n<ref>\n{|\n| b\n|}</ref>").tables.map(_.section.isDefined) shouldBe Vector(true)
  }

  it should "have only their first caption, another one in no cell" in {
    val text = "{|\n|+ a || b\n|+ c\nd\n| e\n|}"
    page(text).tables.map(_.caption.map(_.text)) shouldBe Vector(Some("a"))
    loose(text) shouldBe Vector(Vector("|| b", "|+ c\nd"))
    only("{|\n| a\n|+ b\n| c\n|}") shouldBe Vector(Vector("a"), Vector("c"))
  }

  "What is in no cell" should "be told" in {
    loose("{|\na\n|-\n{{Row|One|2}}\n|-\n| Two\n|}") shouldBe Vector(Vector("a", "{{Row|One|2}}"))
    loose("{|\n|+ Caption\ngoes on\n|-\n\n| Two\ngoes on\n|}") shouldBe Vector(Vector.empty)
    loose("{|\n| a\n|-\nb\n\n c \n|}") shouldBe Vector(Vector("b", "c"))
  }

  it should "be a line that begins with a call too, though it is also the text of the cell before" in {
    val text = "{|\n! a !! b\n{{Row|1}}\n{{Row|2}} {{{3}}}\n{{Row}} c\n|}"
    loose(text) shouldBe Vector(Vector("{{Row|1}}", "{{Row|2}} {{{3}}}", "{{Row}} c"))
    only(text) shouldBe Vector(Vector("a", "b\n{{Row|1}}\n{{Row|2}} {{{3}}}\n{{Row}} c"))
    loose("{|\n|+ a\n{{Row}}\n|}") shouldBe Vector(Vector("{{Row}}"))
    loose("{|\n! a\n{{Row|1}} || x\n|}") shouldBe Vector(Vector("{{Row|1}} || x"))
    val data = "{|\n! a !! b\n|-\n| 1 || 2\n{{Row|3|4}}\nc {{d}}\n|-\n| 5 || 6\n|}"
    loose(data) shouldBe Vector(Vector("{{Row|3|4}}"))
    page(data).tables.head.records.map(_.size) shouldBe Some(2)
  }

  "A cell without a text" should "be a cell, though it is the only one" in {
    page("{|\n|\n|}").tables.map(_.rows.map(_.cells.map(_.text))) shouldBe Vector(
      Vector(Vector(""))
    )
  }

  "A table that begins with a call for `|`" should "be found with any blanks in the call" in {
    Vector("{{!}}", "{{ ! }}", "{{\t!}}", "{{\n!\n}}").foreach: bar =>
      withClue(bar)(page(s"{$bar\n| a\n|}").tables should have size 1)
  }

  // Tables in HTML

  "A <table>" should "have the rows and cells of its tags, also where ends are left out" in {
    only("<table><tr><td>a</td><td>b</td></tr><tr><th>c</th></tr></table>") shouldBe
      Vector(Vector("a", "b"), Vector("c"))
    val table = page("<table><caption>x<tr><th>a<td>b<tr><td>c</table>").tables.head
    table.rows.map(_.cells.map(cell => cell.isHeader -> cell.text)) shouldBe
      Vector(Vector(true -> "a", false -> "b"), Vector(false -> "c"))
    table.caption.map(_.text) shouldBe Some("x")
    only("<table><td>a</td></tr><td>b") shouldBe Vector(Vector("a"), Vector("b"))
  }

  it should "be told from a {|" in {
    page("{|\n| <table><tr><td>a</td></tr></table>\n|}").tables.map(_.isHtml) shouldBe
      Vector(false, true)
    page("{|\n<tr><td>a</td></tr>\n|}").tables.map(_.isHtml) shouldBe Vector(false)
  }

  it should "have the places of all its parts, with their ends" in {
    val text = "a <table\nclass=b >\n<caption>c</caption><tr id=\"d\"> <td colspan=2/>e </td>" +
      "<!-- f --><th>g</tr>\n</table > h"
    val read = page(text)
    val table = read.tables.head
    val cells = table.rows.flatMap(_.cells)
    read.text(table.span) shouldBe text.drop(2).dropRight(2)
    read.text(table.attributes) shouldBe "class=b"
    table.rows.map(row => read.text(row.attributes)) shouldBe Vector("id=\"d\"")
    table.rows.map(row => read.text(row.span)) shouldBe
      Vector("<tr id=\"d\"> <td colspan=2/>e </td><!-- f --><th>g</tr>")
    cells.map(cell => read.text(cell.span)) shouldBe Vector("<td colspan=2/>e </td>", "<th>g")
    cells.map(cell => read.text(cell.content)) shouldBe Vector("e ", "g")
    cells.map(cell => read.text(cell.attributes)) shouldBe Vector("colspan=2", "")
    cells.map(_.colspan) shouldBe Vector(2, 1)
    table.caption.map(cell => read.text(cell.span)) shouldBe Some("<caption>c</caption>")
    table.loose shouldBe empty
  }

  it should "stand in a cell of the table around it, whose words have nothing of it" in {
    val text = "<table><tr><td>a <table><tr><td>b</td></tr></table> c</td><td>d</td></tr></table>"
    val tables = page(text).tables
    tables.map(_.rows.map(_.cells.map(_.words))) shouldBe
      Vector(Vector(Vector("a c", "d")), Vector(Vector("b")))
    tables.head.rows.head.cells.map(_.tables) shouldBe Vector(Vector(tables(1)), Vector.empty)
  }

  it should "end a table in which it stands in no cell, as a {| does" in {
    val inner = "<table><tr><td>a</td></tr></table>"
    val one = Vector(Vector.empty, Vector(Vector("a")))
    texts(s"<table><tr>$inner</tr><tr><td>b</td></tr></table>") shouldBe one
    texts(s"{|\n|-\n$inner\n| b\n|}") shouldBe one
    texts("{|\n|-\n{|\n| a\n|} b\n|}\n") shouldBe one
  }

  it should "have a `|` at the beginning of a line as text, but for a cell of a {| around it" in {
    only("<table><tr><td>\n| a\n|-\n</td></tr></table>") shouldBe Vector(Vector("| a\n|-"))
    texts("{|\n| <table><tr><td>a\n| b\n|}\nc") shouldBe
      Vector(Vector(Vector("<table><tr><td>a\n| b\n|}\nc")), Vector(Vector("a", "b")))
  }

  "Rows and cells in HTML" should "be those of the {| in which they stand" in {
    only("{|\n|-\n<tr><td>a</td><td>b</td></tr>\n|-\n| c || d\n|}") shouldBe
      Vector(Vector("a", "b"), Vector("c", "d"))
    only("{|\n| a\n<TD CLASS=\"x\">b</td >\n| c\n|}") shouldBe Vector(Vector("a", "b", "c"))
    only("{|\n|-\n<td>a</td>\n| b\n|}") shouldBe Vector(Vector("a"), Vector("b"))
    only("{|\n|-\n<td>a</td>\n|-\n<td>b</td>\n|}") shouldBe Vector(Vector("a", "b"))
    // A `|-` ends only what a mark has begun. Its line shows nothing, as in MediaWiki.
    val left = page("{|\n<tr><td>a\n|- b\n| c\n|}")
    left.tables.head.rows.map(row => left.text(row.span)) shouldBe Vector("<tr><td>a\n|- b", "| c")
    left.tables.head.rows.flatMap(_.cells).map(_.words) shouldBe Vector("a", "c")
    val headed = page("{|\n! a !! b\n|-\n<tr><td>1</td><td>2</td></tr>\n|}").tables.head
    headed.column("b").map(_.map(_.text)) shouldBe Some(Vector("2"))
    headed.loose shouldBe empty
  }

  /** MediaWiki keeps them for the next cell with a mark, whatever stands between. */
  it should "have the attributes of the last |- before the first cell with a mark" in {
    def attributes(text: String): Vector[String] =
      val read = page(text)
      read.tables.flatMap(_.rows).map(row => read.text(row.attributes))
    attributes("{|\n<tr><td>a\n|- class=x\n| b\n|}") shouldBe Vector("", "class=x")
    attributes("{|\n|- class=x\n|+ c\n| b\n| c\n|-\n| d\n|}") shouldBe Vector("class=x", "")
    attributes("{|\n|- class=x\n<tr class=y><td>a</td></tr>\n| b\n|}") shouldBe
      Vector("class=y", "class=x")
    attributes("{|\n|- class=x\n|-\n|+ c\n| b\n|}") shouldBe Vector("")
    val read = page("{|\n|- class=x\n|+ c\n| b\n|}")
    read.text(read.tables.head.rows.head.span) shouldBe "| b"
  }

  it should "be none in another piece, or among the attributes of a mark" in {
    only("{|\n| a <ref><td></ref> {{a|<td>}} <nowiki><td></nowiki> <tdx>\n|}").map(_.size) shouldBe
      Vector(1)
    only("{|\n|- <td>a</td>\n| <td>b</td> | c<!--<td>-->\n|}") shouldBe Vector(Vector("c"))
    only("{|\n| a <td<!--c--> id=\"||\">b\n|}") shouldBe Vector(Vector("a", "b"))
  }

  "An end tag" should "do nothing where nothing of its kind is open" in {
    only("</table></td><table></tr><tr><td>a</th></caption>b</td></td></tr></table>") shouldBe
      Vector(Vector("a</th></caption>b"))
    only("{|\n| a\n</table>\n| b\n|}") shouldBe Vector(Vector("a"))
    texts("<td>a</td></table>") shouldBe Vector.empty
  }

  "What is in no cell of a <table>" should "be told" in {
    loose("<table>a\n<tr>{{Row}}<td>b</td> {{c}}\n d </tr>\n\n{{Rows|1}}</table>e") shouldBe
      Vector(Vector("a", "{{Row}}", "{{c}}", "d", "{{Rows|1}}"))
    // In a cell a call is a part of its text.
    loose("<table><tr><td>\n{{a}}\n</td></tr></table>") shouldBe Vector(Vector.empty)
    loose("{|\n| <table><tr><td>\n{{a}}\n</table>\n|}") shouldBe
      Vector(Vector("{{a}}"), Vector.empty)
    loose("<table><caption>a</caption><caption>b</caption></table>") shouldBe
      Vector(Vector("<caption>b</caption>"))
  }

  "A page" should "give the same tables to all who ask at once" in {
    val threads = Executors.newFixedThreadPool(4)
    given ExecutionContext = ExecutionContext.fromExecutor(threads)
    try
      val read = page("{|\n| a || b\n|}\n" * 500)
      val all = Await.result(Future.sequence(Vector.fill(4)(Future(read.tables))), 1.minute)
      all.distinct should have size 1
      all.head should have size 500
    finally threads.shutdown()
  }

  it should "read the tables of its transcluded text" in {
    val text = "<noinclude>\n{|\n| a\n|}</noinclude>\n<includeonly>{|\n| b\n|}</includeonly>"
    Wikitext
      .parseTranscluded(text, syntax)
      .tables
      .flatMap(_.rows)
      .flatMap(_.cells)
      .map(_.text) shouldBe
      Vector("b")
  }

  // What a cell says

  private def words(text: String): String =
    page(s"{|\n| $text\n|}").tables.head.rows.flatMap(_.cells).map(_.words).mkString("#")

  "The words of a cell" should "be what a reader sees" in {
    words("[[A|B]]") shouldBe "B"
    words("[[A]]s and [[:Category:C]]") shouldBe "As and Category:C"
    words("'''''x''''' ''y'' l''''z''' o'clock") shouldBe "x y l'z o'clock"
    words("a<ref>b</ref> [[File:A.jpg|thumb|[[b]]]]c<!-- d -->[[Category:E]]") shouldBe "a c"
    words("a&nbsp;b &lt;c&gt; &amp;amp;") shouldBe "a b <c> &amp;"
    words("{{t|a}} '''{{{b|''c''}}}'''") shouldBe "{{t|a}} {{{b|''c''}}}"
    words("a<br>b<br />c <small>d</small>e <foo>") shouldBe "a b c de <foo>"
    words("<nowiki>''a'' [[b]] &lt;</nowiki>") shouldBe "''a'' [[b]] <"
    words("<span title=\"{{a}}\">b</span> {{c}}") shouldBe "b {{c}}"
    words("[[A|''b'' {{c}}]] [[A%20B&amp;C]]") shouldBe "b {{c}} A B&C"
    words("[https://example.org a ''b''] [//example.org] [c]") shouldBe "a b //example.org [c]"
    words("[[a") shouldBe "[[a"
    words("<poem>a [[b|c]]</poem> <math>x^2</math>") shouldBe "a c x^2"
    words("x | a {{!}} b {{ ! }} c") shouldBe "a | b | c"
    words("[https://example.org\u2003a b] [https://example.org\u3000c]") shouldBe "a b c"
    words("&#65532;0&#65532; {{a}} &#xFFFC;") shouldBe "\ufffc0\ufffc {{a}} \ufffc"
    words("[[O%27%27Brien]] [[a''b]]") shouldBe "O''Brien a''b"
    words("{{a}} [[%EF%BF%BC0%EF%BF%BC]] [[b {{c}}%20d]]") shouldBe
      "{{a}} \ufffc0\ufffc b {{c}} d"
  }

  it should "have a line's words without its marks, and nothing of a table in it" in {
    words("a\n* b\n*# c\n== d ==\n----\ne") shouldBe "a b c d e"
    words("* a = b") shouldBe "* a = b"
    words("== a ==") shouldBe "== a =="
    words("a\n{|\n| b\n|}\nc").takeWhile(_ != '#') shouldBe "a c"
    words("a\n :: {|\n| b\n|}").takeWhile(_ != '#') shouldBe "a"
  }

  // Under the headings

  private val results = """{|
      |! '''Name'''<ref>a</ref> !! Edits !! [[Place|City]]
      ||-
      || One || 1 || rowspan=2 | Kyiv
      ||-
      || Two || 2
      ||-
      || Three
      ||}""".stripMargin

  "A column" should "be found by the words of its heading" in {
    val table = page(results).tables.head
    table.column("Name").map(_.map(_.text)) shouldBe Some(Vector("One", "Two", "Three"))
    table.column("Edits").map(_.map(_.text)) shouldBe Some(Vector("1", "2"))
    table.column("City").map(_.map(_.text)) shouldBe Some(Vector("Kyiv", "Kyiv"))
    table.column("Place") shouldBe None
  }

  it should "not be found where two could be meant" in {
    def column(rows: String, name: String) =
      page(s"{|\n$rows\n|}").tables.head.column(name).map(_.map(_.text))
    column("! a !! a\n|-\n| 1 || 2", "a") shouldBe None
    column("! colspan=2 | a !! b\n|-\n| 1 || 2 || 3", "a") shouldBe None
    column("! colspan=2 | a !! b\n|-\n| 1 || 2 || 3", "b") shouldBe Some(Vector("3"))
    column("| a || b\n|-\n| 1 || 2", "a") shouldBe None
    column("! rowspan=2 | a !! colspan=2 | b\n|-\n! c !! d\n|-\n| 1 || 2 || 3", "a") shouldBe
      None
    column("! a !! b\n|-\n! c !! d\n|-\n| 1 || 2", "a") shouldBe None
    column("! rowspan=2 | a !! b\n|-\n| 1\n|-\n| 2 || 3", "a") shouldBe Some(Vector("2"))
    column("! rowspan={{b}} | a\n|-\n| 1", "a") shouldBe None
    column("! a !! b\n|-\n| {{Span}} | 1 || 2", "b") shouldBe None
  }

  it should "not be found where a cell from above stands behind a gap" in {
    val table =
      page("{|\n! a !! b !! c\n|-\n| 1 || 2 || rowspan=2 | 3\n|-\n| 4\n|}").tables.head
    Vector("a", "b", "c").map(table.column) shouldBe Vector(None, None, None)
    table.records shouldBe None
  }

  "The records of a table" should "be its rows by the headings" in {
    page(results).tables.head.records.map(_.map(_.view.mapValues(_.text).toMap)) shouldBe Some(
      Vector(
        Map("Name" -> "One", "Edits" -> "1", "City" -> "Kyiv"),
        Map("Name" -> "Two", "Edits" -> "2", "City" -> "Kyiv"),
        Map("Name" -> "Three")
      )
    )
  }

  it should "not be made where the headings do not tell the columns apart" in {
    def records(rows: String) = page(s"{|\n$rows\n|}").tables.head.records
    records("! a !! a\n|-\n| 1 || 2") shouldBe None
    records("! rowspan=2 | a !! colspan=2 | b\n|-\n! c !! d\n|-\n| 1 || 2 || 3") shouldBe None
    records("! a !! b\n|-\n! c !! d\n|-\n| 1 || 2") shouldBe None
    records("| a || b\n|-\n| 1 || 2") shouldBe None
    records("! a\n| b\n|-\n| 1 || 2") shouldBe None
    records("") shouldBe None
    records("! a !! b").map(_.size) shouldBe Some(0)
    records("! a\n|-\n! 1\n|-\n| 2") shouldBe None
    records("! a !! b\n|-\n! 1 || 2\n|-\n| 3 || 4 || 5").map(_.map(_.size)) shouldBe None
    records("! a !! b\n|-\n! 1\n| 2\n|-\n| 3 || 4 || 5").map(_.map(_.size)) shouldBe
      Some(Vector(2, 2))
  }
