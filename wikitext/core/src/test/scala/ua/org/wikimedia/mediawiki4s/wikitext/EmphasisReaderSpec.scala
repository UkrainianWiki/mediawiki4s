package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

/** The bold and italic texts that the apostrophes of a page's source make. */
class EmphasisReaderSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(
    TitleCodec(
      Vector(Namespace.File -> "File", Namespace.Category -> "Category").map((id, name) =>
        NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter)
      )
    )
  )

  /** What each is, its source and its content. */
  private def found(text: String): Vector[(String, String, String)] =
    val page = Wikitext.parse(text, syntax)
    page.emphasis.map: it =>
      val kind = (if it.isBold then "b" else "") + (if it.isItalic then "i" else "")
      (kind, page.text(it.span), page.text(it.content))

  "Bold and italic" should "be what stands between two marks" in {
    found("''a'' '''b''' '''''c'''''") shouldBe
      Vector(("i", "''a''", "a"), ("b", "'''b'''", "b"), ("bi", "'''''c'''''", "c"))
  }

  it should "stand in one another" in {
    found("'''a ''b'' c'''") shouldBe
      Vector(("b", "'''a ''b'' c'''", "a ''b'' c"), ("i", "''b''", "b"))
    found("''a '''b'''''") shouldBe
      Vector(("i", "''a '''b'''''", "a '''b'''"), ("b", "'''b'''", "b"))
  }

  it should "share five apostrophes, the one that ends first inside" in {
    found("'''''a'' b'''") shouldBe
      Vector(("b", "'''''a'' b'''", "''a'' b"), ("i", "''a''", "a"))
    found("'''''a''' b''") shouldBe
      Vector(("i", "'''''a''' b''", "'''a''' b"), ("b", "'''a'''", "a"))
    found("'''a'''''b''") shouldBe Vector(("b", "'''a'''", "a"), ("i", "''b''", "b"))
    found("''a'''''b'''") shouldBe Vector(("i", "''a''", "a"), ("b", "'''b'''", "b"))
  }

  it should "cross as they are written" in {
    found("'''a ''b''' c''") shouldBe
      Vector(("b", "'''a ''b'''", "a ''b"), ("i", "''b''' c''", "b''' c"))
    found("''a '''b'' c'''") shouldBe
      Vector(("i", "''a '''b''", "a '''b"), ("b", "'''b'' c'''", "b'' c"))
  }

  it should "go to the end of the line without an end" in {
    found("''a\nb''") shouldBe Vector(("i", "''a", "a"), ("i", "''", ""))
    found("'''''a\n") shouldBe Vector(("bi", "'''''a", "a"))
    found("'''a ''b'' c") shouldBe
      Vector(("b", "'''a ''b'' c", "a ''b'' c"), ("i", "''b''", "b"))
    found("'''a ''b") shouldBe Vector(("i", "''a ''", "a "))
    found("'''''") shouldBe Vector(("bi", "'''''", ""))
    found("== ''a ==\nb") shouldBe Vector(("i", "''a ", "a "))
  }

  it should "have apostrophes that are text" in {
    found("''''a''''") shouldBe Vector(("b", "'''a''''", "a'"))
    found("l'''a''") shouldBe Vector(("i", "''a''", "a"))
  }

  it should "choose an apostrophe as MediaWiki does" in {
    found("'''a [[b]]'''c''d '''e").map((kind, _, content) => kind -> content) shouldBe
      Vector("i" -> "a [[b]]'''c", "b" -> "c''d ")
    found("== '''a''b '''c d'''e ==").map((kind, _, content) => kind -> content) shouldBe
      Vector("b" -> "a''b ", "i" -> "b '''c d'")
  }

  it should "choose it in a cell without the blanks before its text" in {
    def contents(text: String) = found(text).map((kind, _, content) => kind -> content)
    val chosen = Vector("i" -> "a bb'''c", "b" -> "c''d ")
    for cell <- Vector("| ", "|\t", "! ", "|+  ", "| x || ", "| class=x | ") do
      contents(s"{|\n$cell'''a bb'''c''d '''e\n|}") shouldBe chosen
    contents("{|\n|\n '''bb''' cc'''dd ''e\n|}") shouldBe
      Vector("b" -> "bb''' cc", "i" -> " cc'''dd ")
    contents("<table><tr><td> '''a bb'''c''d '''e</td></tr></table>") shouldBe
      Vector("b" -> "a bb'''c''d ", "i" -> "c")
  }

  it should "choose it behind an angle that is no tag as behind a longer word" in {
    for angle <- Vector("<", ">") do
      found(s"'''aa $angle'''c''d '''e").map((_, _, content) => content) shouldBe
        Vector(s"aa $angle'''c", "c''d ")
    found("'''aa &'''c''d '''e").map((_, _, content) => content) shouldBe
      Vector("aa &'''c''d ", "c")
  }

  it should "be read by themselves in a label and in a caption, whose ends of lines are blanks" in {
    found("''a [[b|c'' d]] e") shouldBe
      Vector(("i", "''a [[b|c'' d]] e", "a [[b|c'' d]] e"), ("i", "'' d", " d"))
    found("[[a|''b|c\nd'' e]]") shouldBe Vector(("i", "''b|c\nd''", "b|c\nd"))
    found("''a [[File:a.jpg|thumb|b\nc'' d]] e''").map((_, _, content) => content) shouldBe
      Vector("a [[File:a.jpg|thumb|b\nc'' d]] e", " d")
  }

  it should "be read over all that a file is given, before the links in it" in {
    found("[[File:a.jpg|thumb|a [[b|''c]] d'' e]] ''f").map((_, _, content) => content) shouldBe
      Vector("c]] d", "f")
    found("[[File:a.jpg|''b|c'' d]]").map((_, _, content) => content) shouldBe Vector("b|c")
    found("[[File:a.jpg|alt=''b''|link=''c''|'''d''']]")
      .map((_, _, content) => content)
      .shouldBe(Vector("d"))
    found("[[File:a.jpg|[[File:b.jpg|alt=''c''|link=''d''|''e'']] [[f|alt=''g'']]]]")
      .map((_, _, content) => content) shouldBe Vector("e", "g")
    found("[[File:a.jpg|[[File:b.jpg|''c<ref>'''d'''</ref>'']]]]")
      .map((_, _, content) => content) shouldBe Vector("c<ref>'''d'''</ref>", "d")
  }

  it should "be read by themselves in a cell, a footnote and a value" in {
    found("{|\n| ''a || b''\n| class=\"''x''\" | '''c'''\n|}") shouldBe
      Vector(("i", "''a ", "a "), ("i", "''", ""), ("b", "'''c'''", "c"))
    found("''a<ref>b'' c</ref> d''").map((_, _, content) => content) shouldBe
      Vector("a<ref>b'' c</ref> d", " c")
    found("''a {{t|b'' c}} d''").map((_, _, content) => content) shouldBe
      Vector("a {{t|b'' c}} d", " c")
    found("{{#if:a|''b''}}") shouldBe Vector(("i", "''b''", "b"))
  }

  it should "go over cells in HTML, which MediaWiki has in one line" in {
    found("<table><tr><td>''a</td><td>b''</td></tr></table>").map((_, _, content) =>
      content
    ) shouldBe
      Vector("a</td><td>b")
  }

  it should "go over cells in HTML of a table with marks too, and end at its marks" in {
    def contents(text: String) = found(text).map((_, _, content) => content)
    contents("{|\n|-\n<td>''a</td><td>b''</td>\n|}") shouldBe Vector("a</td><td>b")
    contents("{|\n|-\n<tr class=x><td>''a</td></tr><tr class=y><td>b''</td></tr>\n|}") shouldBe
      Vector("a</td></tr><tr class=y><td>b")
    contents("{|\n| ''a <td>b''</td>\n| ''c\n|}") shouldBe Vector("a <td>b", "c")
  }

  it should "not end at the ends of lines in a call or a footnote" in {
    found("''a {{b|\n}} c'' <ref>\n</ref> '''d<ref>e\n</ref>'''")
      .map((_, _, content) => content)
      .shouldBe(Vector("a {{b|\n}} c", "d<ref>e\n</ref>"))
  }

  it should "have comments in them and in their marks" in {
    found("'<!--a-->''b'''") shouldBe Vector(("b", "'<!--a-->''b'''", "b"))
    found("''a<!--\n--> b''") shouldBe Vector(("i", "''a<!--\n--> b''", "a<!--\n--> b"))
  }

  it should "not be made where the page shows apostrophes or nothing" in {
    found("<nowiki>''a''</nowiki><pre>''b''</pre><!--''c''-->") shouldBe empty
    found("<span title=\"''a''\">b</span> [[''c'']] [[Category:D|''e'']]") shouldBe empty
    found("<b>a</b>'b'") shouldBe empty
  }

  it should "end an address, and begin right behind it" in {
    val page = Wikitext.parse("https://example.org/a''b''", syntax)
    page.webLinks.map(_.target) shouldBe Vector("https://example.org/a")
    page.emphasis.map(it => page.text(it.content)) shouldBe Vector("b")
  }
