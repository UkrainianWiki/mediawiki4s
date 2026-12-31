package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainTree

/** The text for reading, which has no judge: cases by hand. */
class ReadingTextSpec extends AnyFlatSpec with Matchers:

  private def of(html: String, rules: TextRules): String = article(html, rules).text

  private def of(html: String): String = of(html, TextRules.Reading)

  private def article(html: String, rules: TextRules): ArticleText =
    TextWriter.written(PlainTree.of(html), rules)

  "Paragraphs" should "stand apart, with their blanks as a browser shows them" in {
    of("<p>a\nb  c\n</p>\n<p>d</p>") shouldBe "a b c\n\nd"
    of("<p>a</p><p>b</p>") shouldBe "a\n\nb"
    of("<p> a&#160;&#160;b <b> c</b> </p>") shouldBe "a b c"
    of("a<p>b</p>c") shouldBe "a\n\nb\n\nc"
  }

  "Words" should "neither run together nor fall apart" in {
    of("<p>a<b>b</b>c <i>d</i>e</p>") shouldBe "abc de"
    of("a<div>b</div>c") shouldBe "a\nb\nc"
    of("a<div class=\"navbox\">b</div>c") shouldBe "a\nc"
    of(
      "<p>a <span class=\"noprint\">b</span> c<sup class=\"reference\">1</sup>.</p>"
    ) shouldBe "a c."
    of("<p>a<table><tr><td>b</td></tr></table>c</p>") shouldBe "a\n\nc"
  }

  "<br />" should "begin a line, two of them leave one empty" in {
    of("a<br />b") shouldBe "a\nb"
    of("a<br />\nb") shouldBe "a\nb"
    of("a<br /><br />b<br /><br /><br />c") shouldBe "a\n\nb\n\nc"
    of("<p>a<br /></p><p>b</p>") shouldBe "a\n\nb"
    of("<ul><li>a<br />b</li></ul>") shouldBe "- a\n  b"
  }

  "Lists" should "have their marks, and their depth as two blanks" in {
    of("<p>x</p><ul><li>a</li>\n<li>b</li></ul><p>y</p>") shouldBe "x\n\n- a\n- b\n\ny"
    of("<ul><li>a\n<ul><li>b</li></ul></li><li>c</li></ul>") shouldBe "- a\n  - b\n- c"
    of("<ul><li>a<ol><li>b</li><li>c<ul><li>d</li></ul></li></ol></li></ul>") shouldBe
      "- a\n  1. b\n  2. c\n    - d"
    of("<ul><li><ul><li>a</li></ul></li></ul>") shouldBe "  - a"
    of("<ul><li>b</li><li><ul><li>a</li></ul></li></ul>") shouldBe "- b\n  - a"
    of("<ul><li>a</li><li><span class=\"noprint\">b</span></li><li>c</li></ul>") shouldBe "- a\n- c"
    of("<ul><li><p>a</p><p>b</p></li><li>c</li></ul>") shouldBe "- a\n  b\n- c"
    of("<li>a</li>") shouldBe "- a"
    of("<ul><li></li></ul><p>x</p>") shouldBe "x"
    val deep = "<ul><li>a" * 6 + "</li></ul>" * 6
    of(deep) shouldBe "- a\n  - a\n    - a\n      - a\n        - a\n          - a"
  }

  "Numbered lists" should "count as a browser does" in {
    of("<ol><li>a</li><li>b</li></ol>") shouldBe "1. a\n2. b"
    of("<ol start=\"5\"><li>a</li><li>b</li></ol>") shouldBe "5. a\n6. b"
    of("<ol start=\"100\"><li>a</li><li>b</li></ol>") shouldBe "100. a\n101. b"
    of("<ol start=\"-1\"><li>a</li><li>b</li></ol>") shouldBe "-1. a\n0. b"
    of("<ol reversed=\"\"><li>a</li><li>b</li></ol>") shouldBe "2. a\n1. b"
    of("<ol reversed=\"\" start=\"9\"><li>a</li><li>b</li></ol>") shouldBe "9. a\n8. b"
    of("<ol><li>a</li><li value=\"7\">b</li><li>c</li></ol>") shouldBe "1. a\n7. b\n8. c"
    of("<ol start=\"x\"><li>a</li></ol>") shouldBe "1. a"
    of("<ol start=\"99999999999999\"><li>a</li></ol>") shouldBe "1. a"
    of("<ol start=\"0000000002\"><li>a</li></ol>") shouldBe "2. a"
    of("<ol start=\"-0000000002\"><li>a</li></ol>") shouldBe "-2. a"
    of("<ol><li></li><li>b</li></ol>") shouldBe "2. b"
  }

  "Definitions" should "stand under their words" in {
    of("<dl><dt>a</dt><dd>b</dd><dd>c</dd></dl><p>d</p>") shouldBe "a\n  b\n  c\n\nd"
    of("<p>x</p><dl><dd>a<dl><dd>b</dd></dl></dd></dl>") shouldBe "x\n\n  a\n    b"
    of("<p>x</p><dl><dd><ul><li>a</li></ul></dd></dl>") shouldBe "x\n\n  - a"
    of("<dl><dd>a</dd><dd>b</dd></dl>") shouldBe "  a\n  b"
  }

  "Quotations" should "stand apart, and have their marks in a line" in {
    of("<p>a</p><blockquote><p>b</p><p>c</p></blockquote><p>d</p>") shouldBe "a\n\nb\n\nc\n\nd"
    of("<p>a <q>b</q>, c</p>") shouldBe "a \"b\", c"
  }

  "Preformatted text" should "stay as it stands" in {
    of("<p>x</p><pre>a  b\n  c\n\n d \n</pre><p>e</p>") shouldBe "x\n\na  b\n  c\n\n d\n\ne"
    of("<p>x</p><pre>\ta\n\n\n\n\nb</pre>") shouldBe "x\n\n\ta\n\nb"
    of("<pre>  a\n  b</pre>") shouldBe "  a\n  b"
  }

  "Tables" should "be there when they are asked for, a line for each row" in {
    val table = "<table><caption>t</caption><tbody><tr><th>a</th><th> b\n</th></tr>" +
      "<tr><td>c<br />d</td><td><ul><li>e</li><li>f</li></ul></td></tr>" +
      "<tr><td></td><td>g</td><td></td></tr><tr><td></td></tr></tbody></table>"
    of(s"<p>x</p>$table<p>y</p>") shouldBe "x\n\ny"
    of(s"<p>x</p>$table<p>y</p>", TextRules.Reading.withTables) shouldBe
      "x\n\nt\na\tb\nc d\te f\n\tg\n\ny"
    of(
      "<table><tr><td>a<table><tr><td>b</td><td>c</td></tr></table>d</td><td>e</td></tr></table>",
      TextRules.Reading.withTables
    ) shouldBe "a b c d\te"
    of("<table><tr><td><h2>a</h2>b</td></tr></table>", TextRules.Reading.withTables) shouldBe "a b"
    of(
      "<table class=\"infobox\"><tr><td>a</td></tr></table>",
      TextRules.Reading.withTables
    ) shouldBe
      ""
  }

  it should "have an empty cell for each place that a wide or a high cell covers" in {
    def table(rows: String*) =
      of(rows.mkString("<table><tr>", "</tr><tr>", "</tr></table>"), TextRules.Reading.withTables)
    table("<td>a</td><td></td><td></td><td>d</td>") shouldBe "a\t\t\td"
    table("<th rowspan=\"2\">a</th><th>b</th>", "<td>c</td>", "<td>d</td>") shouldBe
      "a\tb\n\tc\nd"
    table("<th colspan=\"2\">a</th><th>b</th>", "<td>c</td><td>d</td><td>e</td>") shouldBe
      "a\t\tb\nc\td\te"
    table(
      "<td>a</td><td rowspan=\"3\" colspan=\"2\">b</td><td>c</td>",
      "<td>d</td><td>e</td>"
    ) shouldBe
      "a\tb\t\tc\nd\t\t\te"
    // to the end of the rows, but not into the next part of the table
    of(
      "<table><tbody><tr><td rowspan=\"0\">a</td><td>b</td></tr><tr><td>c</td></tr></tbody>" +
        "<tbody><tr><td>d</td></tr></tbody></table>",
      TextRules.Reading.withTables
    ) shouldBe "a\tb\n\tc\nd"
    // a cell that is left out keeps its place, and one that is not shown has none
    table("<td>a</td><td class=\"noprint\">b</td><td>c</td>") shouldBe "a\t\tc"
    table("<td>a</td><td style=\"display:none\">b</td><td>c</td>") shouldBe "a\tc"
    // a table in a cell does not move the cells after it
    table(
      "<td>a<table><tr><td rowspan=\"2\">b</td></tr></table></td><td>c</td>",
      "<td>d</td><td>e</td>"
    ) shouldBe "a b\tc\nd\te"
    for one <- Vector("x", "-1", "0", "1") do
      table(s"<td colspan=\"$one\">a</td><td>b</td>") shouldBe "a\tb"
    table("<td colspan=\"0000000002\">a</td><td>b</td>") shouldBe "a\t\tb"
  }

  it should "stand under its headings after a row that is left out" in {
    def table(row: String) = of(
      s"<table><tr><td rowspan=\"2\">a</td><td>b</td></tr>$row<tr><td>d</td><td>e</td></tr></table>",
      TextRules.Reading.withTables
    )
    table("<tr class=\"noprint\"><td>c</td></tr>") shouldBe "a\tb\nd\te"
    // its cells cover places under it too
    table("<tr class=\"noprint\"><td rowspan=\"2\">c</td></tr>") shouldBe "a\tb\nd\t\te"
    table("<tr class=\"noprint\"><td style=\"display:none\" rowspan=\"2\">c</td></tr>") shouldBe
      "a\tb\nd\te"
  }

  "Captions" should "be there when they are asked for" in {
    val picture =
      "<figure typeof=\"mw:File/Thumb\"><a href=\"a\"><span class=\"mw-broken-media\">" +
        "Файл:A.jpg</span></a><figcaption>b <b>c</b></figcaption></figure>"
    val gallery =
      "<ul class=\"gallery\"><li class=\"gallerycaption\">d</li><li class=\"gallerybox\">" +
        "<div class=\"thumb\">Файл:B.jpg</div><div class=\"gallerytext\">e</div></li></ul>"
    val captions = TextRules.Reading.withCaptions
    of(s"<p>x</p>$picture<p>y</p>$gallery") shouldBe "x\n\ny"
    of(s"<p>x</p>$picture<p>y</p>$gallery", captions) shouldBe "x\n\nb c\n\ny\n\nd\ne"
    of(
      "<div class=\"thumb\"><div class=\"thumbinner\">a<div class=\"thumbcaption\">b</div></div></div>",
      captions
    ) shouldBe "b"
    of(s"<ul><li>a$picture</li></ul>", captions) shouldBe "- a\n  b c"
    def figure(kind: String) =
      of(s"<figure typeof=\"$kind\"><figcaption>a</figcaption></figure>", captions)
    figure("mw:File/Frame") shouldBe "a"
    figure("mw:Error mw:File/Thumb") shouldBe "a"
    // the styles of MediaWiki do not show these
    figure("mw:File") shouldBe ""
    figure("mw:File/Frameless") shouldBe ""
    of(
      s"<div class=\"thumb\"><figure typeof=\"mw:File\"><figcaption>a</figcaption></figure></div>",
      captions
    ) shouldBe ""
  }

  it should "be left out when they are named, or hidden" in {
    def caption(rules: TextRules, style: String = "") = of(
      s"<div class=\"thumb\"><div class=\"mine\"><div class=\"thumbcaption\"$style>a</div></div></div>",
      rules
    )
    for rules <- Vector(TextRules.Reading.withCaptions, TextRules.Extract.withCaptions) do
      caption(rules) shouldBe "a"
      caption(rules.without(".thumbcaption")) shouldBe ""
      caption(rules.without(".mine")) shouldBe ""
    caption(TextRules.Reading.withCaptions, " style=\"display:none\"") shouldBe ""
  }

  "A picture that is not there" should "say nothing" in {
    of(
      "<p>a <span class=\"mw-default-size\" typeof=\"mw:Error mw:File\"><a href=\"a\">" +
        "<span class=\"mw-file-element mw-broken-media\">Файл:A.jpg</span></a></span> b</p>"
    ) shouldBe
      "a b"
  }

  "A heading" should "go when nothing is under it, and stay above other sections" in {
    val page = "<p>x</p><h2>a</h2><h2>b</h2><h3>c</h3><p>d</p><h3>e</h3>" +
      "<table><tr><td>f</td></tr></table><h2>g</h2><h4>h</h4>"
    val read = article(page, TextRules.Reading)
    read.text shouldBe "x\n\n== b ==\n\n=== c ===\nd"
    read.introduction shouldBe "x"
    read.sections shouldBe Vector(TextSection(2, "b", ""), TextSection(3, "c", "d"))
    of(page, TextRules.Reading.withTables.headings(HeadingForm.Plain)) shouldBe
      "x\n\nb\n\nc\nd\n\ne\nf"
  }

  it should "have a line of its own, whatever stands beside it" in {
    of("a<h2>b</h2>c") shouldBe "a\n\n== b ==\nc"
    of("<h2> a<br />b <span class=\"noprint\">c</span></h2>d") shouldBe "== a b ==\nd"
    of("<ul><li>a<h2>b</h2>c</li></ul>") shouldBe "- a\n\n== b ==\n  c"
    of("<p>a</p><h2><span class=\"noprint\">b</span></h2><p>c</p>") shouldBe "a\n\nc"
    of("a<h2><span class=\"noprint\">b</span></h2>c") shouldBe "a\n\nc"
    of("<h2><span>a<h3>b</h3>c</span></h2>d") shouldBe "== a b c ==\nd"
    of("<div><h2>a</h2><p>b</p></div>") shouldBe "== a ==\nb"
    of(
      "<div class=\"mw-heading mw-heading2\"><h2 id=\"a\">a</h2></div><p>b</p>"
    ) shouldBe "== a ==\nb"
  }

  "What a reader does not see" should "not be read" in {
    of("<p>a<span style=\"display:none\">b</span> c</p>") shouldBe "a c"
    of("<p>a<span style=\"color:red; DISPLAY : none;\">b</span> c</p>") shouldBe "a c"
    of("<p>a <span style=\"visibility:hidden;color:red\">0</span>5</p>") shouldBe "a 5"
    of("<p>a<span style=\"display:inline\">b</span></p>") shouldBe "ab"
    // of two values the last holds, unless a browser does not know it or the other is important
    of("<p>a<span style=\"display:none;display:inline\">b</span></p>") shouldBe "ab"
    of("<p>a<span style=\"display:inline;display:none\">b</span></p>") shouldBe "a"
    of("<p>a<span style=\"display:none;display:no\">b</span></p>") shouldBe "a"
    of("<p>a<span style=\"display:none ! important;display:inline\">b</span></p>") shouldBe "a"
    of("<p>a<span style=\"visibility:hidden;visibility:visible\">b</span></p>") shouldBe "ab"
    // hidden by the style sheets of the wikis' own templates
    of("<p>a<span class=\"cs1-maint citation-comment\">b</span></p>") shouldBe "a"
    of("<p>1°N<span class=\"geo-multi-punct\"> / </span></p>") shouldBe "1°N"
    of("<p>a <span class=\"cs1-visible-error citation-comment\">b</span></p>") shouldBe "a"
    of("<p>a<sup class=\"noexcerpt need_ref_tag\">b</sup></p>") shouldBe "a"
  }

  "Boxes" should "not be read, and a <div> with the article in it is" in {
    of("<div class=\"columns\"><p>a</p><div>b</div></div>") shouldBe "a\n\nb"
    of(
      "<div class=\"hatnote\">a</div><p>b</p><ul class=\"bandeau-portail\"><li>c</li></ul>"
    ) shouldBe
      "b"
    of("<div class=\"hatnote\">a</div>b", TextRules.Reading.keeping(".hatnote")) shouldBe "a\nb"
    of("<p>a</p><div class=\"mine\">b</div>", TextRules.Reading.without(".mine")) shouldBe "a"
  }

  "Words that only an extract goes without" should "be read" in {
    of("<p>a<span class=\"IPA noexcerpt\">[b]</span>, c</p>") shouldBe "a[b], c"
    of("<div class=\"nomobile\">a</div>") shouldBe "a"
  }

  "Powers" should "have raised digits and signs" in {
    of("<p>10<sup>6</sup> m<sup>2</sup></p>") shouldBe "10⁶ m²"
    of("<p>10<sup>−3</sup> 10<sup>-45</sup> Na<sup>+</sup></p>") shouldBe "10⁻³ 10⁻⁴⁵ Na⁺"
    of("<p><sup><b>1</b>789</sup><sup>0</sup></p>") shouldBe "¹⁷⁸⁹⁰"
    of("<p>XIX<sup>e</sup> a<sup>1,5</sup> H<sub>2</sub>O</p>") shouldBe "XIXe a1,5 H2O"
    // no character stands higher than a raised one
    of("<p>2<sup>2<sup>3</sup></sup></p>") shouldBe "223"
    of("<p>a<sup class=\"reference\">1</sup> b<sup></sup>1</p>") shouldBe "a b1"
    of("<p>10<sup>6</sup></p>", TextRules.Extract) shouldBe "106"
  }

  "The reading of a word" should "stand in brackets after it" in {
    of("<ruby>漢<rt>a</rt></ruby>字") shouldBe "漢(a)字"
    of("<ruby>漢<rt> a\n</rt>字<rt>b</rt></ruby>") shouldBe "漢(a)字(b)"
    of("<ruby>漢<rp>（</rp><rt>a</rt><rp>）</rp></ruby>") shouldBe "漢（a）"
    of("<ruby>漢<rt></rt></ruby>字") shouldBe "漢字"
    of("<ruby>漢<rt><span class=\"noprint\">a</span></rt></ruby>字") shouldBe "漢字"
  }

  "An element that its style makes a block" should "have lines of its own" in {
    of("<blockquote>a<cite style=\"display:block\">b</cite></blockquote>c") shouldBe "a\nb\n\nc"
    of("a<span style=\"color:red; Display: block\">b</span>c") shouldBe "a\nb\nc"
    of("a<span style=\"display:inline-block\">b</span>c") shouldBe "abc"
    of("a<span style=\"display:block;display:inline\">b</span>c") shouldBe "abc"
  }

  "The list of what is left out" should "be seen, and refuse to give what it has not" in {
    TextRules.Reading.leftOut should contain allOf ("table", ".noprint", "sup.reference", ".navbox")
    TextRules.Reading.leftOut should contain noneOf ("div", ".noexcerpt", ".nomobile")
    TextRules.Extract.leftOut should contain allOf ("div", ".noexcerpt", "mw\\:editsection")
    TextRules.Extract.without(".a").keeping("div").leftOut shouldBe
      TextRules.Extract.leftOut.filterNot(_ == "div") :+ ".a"
    val error = the[IllegalArgumentException] thrownBy TextRules.Extract.keeping("DIV", ".navbox")
    error.getMessage should include("\".navbox\"")
    error.getMessage should not include "div"
    TextRules.Reading.withTables.withTables.leftOut should not contain "table"
  }

  "A page without words" should "have no text" in {
    for html <- Vector(
        "",
        " \n ",
        "<p><br /></p>",
        "<ul><li></li></ul>",
        "<pre> \n </pre>",
        "<h2>a</h2>"
      )
    do
      val read = article(html, TextRules.Reading)
      withClue(html)((read.text, read.introduction, read.sections) shouldBe ("", "", Vector.empty))
  }
