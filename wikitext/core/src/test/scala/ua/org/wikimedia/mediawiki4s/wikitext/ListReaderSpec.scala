package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

/** The lists of a page, made as MediaWiki makes them. */
class ListReaderSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(
    TitleCodec(
      Vector(Namespace.File -> "File", Namespace.Category -> "Category").map((id, name) =>
        NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter)
      )
    )
  )

  private def page(text: String): Document = Wikitext.parse(text, syntax)

  /** Each list as `*[a, b*[c]]`: its mark, the texts of its items and the lists under them, a term
    * with a `;` before it.
    */
  private def shown(text: String): Vector[String] = page(text).lists.map(shown)

  private def shown(list: WikiList): String =
    val mark = list.kind match
      case ListKind.Bullets     => "*"
      case ListKind.Numbers     => "#"
      case ListKind.Definitions => ":"
    list.items
      .map(item => (if item.isTerm then ";" else "") + item.text + item.lists.map(shown).mkString)
      .mkString(s"$mark[", ", ", "]")

  "The lists of a page" should "have their items" in {
    shown("a\n* b\n*c \n\n# d\nb") shouldBe Vector("*[b, c]", "#[d]")
    shown("* a\n# b\n: c") shouldBe Vector("*[a]", "#[b]", ":[c]")
    shown("a * b\n * c") shouldBe empty
  }

  it should "stand under the item before them" in {
    shown("* a\n** b\n*** c\n** d\n* e") shouldBe Vector("*[a*[b*[c], d], e]")
    shown("* a\n*# b\n*# c\n*: d") shouldBe Vector("*[a#[b, c]:[d]]")
    shown("# a\n#* b\n# c") shouldBe Vector("#[a*[b], c]")
    shown("# a\n* b") shouldBe Vector("#[a]", "*[b]")
  }

  it should "have an item without text for a mark too many" in {
    shown("** a") shouldBe Vector("*[*[a]]")
    shown("* a\n*** b") shouldBe Vector("*[a*[*[b]]]")
    shown(":* a\n:* b") shouldBe Vector(":[*[a, b]]")
  }

  it should "have terms and what is said of them" in {
    shown("; a : b\n: c") shouldBe Vector(":[;a, b, c]")
    shown(";a:b") shouldBe Vector(":[;a, b]")
    shown("; a") shouldBe Vector(":[;a]")
    shown("; a :") shouldBe Vector(":[;a, ]")
    shown("; : b") shouldBe Vector(":[;, b]")
    shown(":;a:b") shouldBe Vector(":[:[;a, b]]")
    shown(";; a : b : c") shouldBe Vector(":[;a, :[;b, c]]")
    shown("; a : b : c") shouldBe Vector(":[;a, b : c]")
  }

  it should "end a term at no mark in a link, a tag or bold text" in {
    shown("; a [[b:c]] : d") shouldBe Vector(":[;a [[b:c]], d]")
    shown("; http://example.org/a : b") shouldBe Vector(":[;http://example.org/a, b]")
    shown("; http://example.org: b") shouldBe Vector(":[;http://example.org, b]")
    shown("; [//example.org a:b] : c") shouldBe Vector(":[;[//example.org a:b], c]")
    shown("; <span title=\"a:b\">c:d</span> : e") shouldBe
      Vector(":[;<span title=\"a:b\">c:d</span>, e]")
    shown("; ''a:b'' : c") shouldBe Vector(":[;''a:b'', c]")
    shown("; {{a|b:c}} : d") shouldBe Vector(":[;{{a|b:c}}, d]")
    shown("; <!-- a:b -->c : d") shouldBe Vector(":[;c, d]")
    shown("; -{a:b") shouldBe Vector(":[;-{a:b]")
  }

  it should "go on behind a call, a link or a comment over several lines" in {
    shown("* a {{b\n|c=1\n* d}} e\n* f") shouldBe Vector("*[a {{b\n|c=1\n* d}} e, f]")
    shown("* [[a|b\nc]]\n* d") shouldBe Vector("*[[[a|b\nc]], d]")
    shown("* a<!--\n* b\n-->\n* c") shouldBe Vector("*[a, c]")
    shown("* a\n<!-- b -->\n* c") shouldBe Vector("*[a, c]")
  }

  it should "end at a line without a mark, also at a call alone" in {
    shown("* a\n{{b}}\n* c") shouldBe Vector("*[a]", "*[c]")
    shown("* a\n== b ==\n* c") shouldBe Vector("*[a]", "*[c]")
    shown("* a\n b\n* c") shouldBe Vector("*[a]", "*[c]")
    shown("{{b}}* a") shouldBe empty
  }

  it should "not end at categories" in {
    val read = page("* a\n\n[[Category:B]]\n[[Category:C]]\n* d").lists
    read.map(_.items.map(_.words)) shouldBe Vector(Vector("a", "d"))
    page("* a\n[[Category:B]] c").lists.flatMap(_.items).map(_.words) shouldBe Vector("a c")
    page("[[Category:B]]* a").lists.flatMap(_.items).map(_.words) shouldBe Vector("a")
  }

  it should "stand in cells and in tags that hold wikitext, but not in arguments" in {
    shown("* a\n{|\n|\n* b\n* c\n|}\n* d") shouldBe Vector("*[a]", "*[b, c]", "*[d]")
    shown("a<ref>* b\n* c</ref>\n# d") shouldBe Vector("*[c]", "#[d]")
    shown("{{a|\n* b}}") shouldBe empty
    shown(":{|\n| a\n|}") shouldBe empty
  }

  it should "not be looked for in <pre>, <nowiki> and what the wiki shows as it is" in {
    shown("<pre>\n* a\n</pre>\n* b") shouldBe Vector("*[b]")
    shown("<nowiki>\n* a</nowiki>") shouldBe empty
    shown("* a <nowiki>b\nc</nowiki>\n* d") shouldBe Vector("*[a <nowiki>b\nc</nowiki>, d]")
    shown("* a <gallery>\nA.png\n</gallery>\n* b") shouldBe
      Vector("*[a <gallery>\nA.png\n</gallery>]", "*[b]")
  }

  "The spans" should "have an item with what is under it, and its own text" in {
    val text = "a\n* b \n** c\n* ; d\n; e : f\n"
    val read = page(text).lists
    def in(span: Span) = span.in(text)
    read.map(list => in(list.span)) shouldBe Vector("* b \n** c\n* ; d", "; e : f")
    val bullets = read.head.items
    bullets.map(item => in(item.span)) shouldBe Vector("* b \n** c", "* ; d")
    bullets.map(item => in(item.content)) shouldBe Vector(" b", " ; d")
    bullets.head.lists.map(list => in(list.span)) shouldBe Vector("* c")
    read.last.items.map(item => in(item.span)) shouldBe Vector("; e", ": f")
  }

  it should "end before the categories of the page" in {
    val text = "* a\n* b [[Category:C]] \n\n[[Category:D]]\n [[Category:E]]\n"
    val list = page(text).lists.head
    list.span.in(text) shouldBe "* a\n* b"
    list.items.map(_.span.in(text)) shouldBe Vector("* a", "* b")
    list.items.map(_.content.in(text)) shouldBe Vector(" a", " b")
    list.items.map(_.text) shouldBe Vector("a", "b")
    shown("** a\n[[Category:B]]\n") shouldBe Vector("*[*[a]]")
    shown("* a <!-- b -->\n") shouldBe Vector("*[a]")
  }

  it should "go on when a text stands behind a category" in {
    val text = "* a\n[[Category:B]] c\n* d"
    page(text).lists.head.items.map(_.span.in(text)) shouldBe
      Vector("* a\n[[Category:B]] c", "* d")
    shown(text) shouldBe Vector("*[a\n[[Category:B]] c, d]")
  }

  it should "have an empty text right behind the mark" in {
    val text = "** a\n*\n;: b"
    def spans(list: WikiList): Vector[(Int, Int)] =
      list.items.flatMap(item =>
        (item.content.start, item.content.end) +: item.lists.flatMap(spans)
      )
    page(text).lists.flatMap(spans) shouldBe
      Vector((1, 1), (2, 4), (6, 6), (8, 8), (9, 11))
  }

  "What is not on the page" should "hide no mark" in {
    shown("<section begin=a/>* b\n<section end=a/>* c") shouldBe Vector("*[b, c]")
    shown("<abschnitt Anfang=a/>* b") shouldBe Vector("*[b]")
    shown("<indicator name=a>b</indicator>* c") shouldBe Vector("*[c]")
    shown("* a\n<section end=b/>\n* c") shouldBe Vector("*[a]", "*[c]")
    shown("<nowiki/>* a") shouldBe empty
  }

  it should "part no marks" in {
    shown("* a\n*[[Category:B]]* c") shouldBe Vector("*[a*[c]]")
    val text = "[[Category:A]];[[Category:B]]: c"
    val outer = page(text).lists.head.items.head
    outer.span.in(text) shouldBe ";[[Category:B]]: c"
    outer.lists.map(_.span.in(text)) shouldBe Vector(": c")
  }

  it should "be a category with a call in its name too" in {
    shown("* a\n[[Category:{{B}}]]\n* c") shouldBe Vector("*[a, c]")
  }

  it should "leave the lines before a category's own" in {
    page("* a [[Category:B]] c\n* d").lists.head.items.map(_.words) shouldBe Vector("a c", "d")
    shown("a [[Category:B]]* c") shouldBe empty
    shown(" [[Category:B]]* c") shouldBe empty
  }

  "The lines of a poem" should "make no lists of their colons" in {
    shown("<poem>\n: a\n* b\n:* c\n; d\n</poem>") shouldBe Vector("*[b]", ":[;d]")
    shown("<poem>\n:\n</poem>") shouldBe Vector(":[]")
    shown("<poem>* a\n* b</poem>") shouldBe Vector("*[a, b]")
    shown("<poem>[[Category:A]]:c</poem>") shouldBe Vector(":[c]")
  }

  "A poem in an item" should "end the list but when it is compact and one line" in {
    shown("* a <poem>b</poem>\n* c") shouldBe Vector("*[a <poem>b</poem>]", "*[c]")
    shown("* a <poem compact>b</poem>\n* c") shouldBe Vector("*[a <poem compact>b</poem>, c]")
    shown("* a <poem compact>b\nc</poem>\n* d") should have size 2
    shown("* a <poem title=compact>b</poem>\n* c") should have size 2
  }

  "An address in a term" should "end where MediaWiki ends it" in {
    shown("; http://example.org<nowiki/>:a : b") shouldBe
      Vector(":[;http://example.org<nowiki/>, a : b]")
    shown("; HTTP://EXAMPLE.ORG/a:b : c") shouldBe Vector(":[;HTTP://EXAMPLE.ORG/a:b, c]")
    shown("; ahttp://example.org : b") shouldBe Vector(":[;ahttp, //example.org : b]")
    shown("; http://example.org/a.: b") shouldBe Vector(":[;http://example.org/a., b]")
    shown("; http://example.org/a.:b : c") shouldBe Vector(":[;http://example.org/a.:b, c]")
    shown("; http://example.org/a:. b") shouldBe Vector(":[;http://example.org/a, . b]")
    shown("; http://example.org/a:) b") shouldBe Vector(":[;http://example.org/a, ) b]")
    shown("; http://example.org/(a:) b") shouldBe Vector(":[;http://example.org/(a:) b]")
  }

  "The words of an item" should "have no address for a link that is a picture" in {
    val words = page("* [http://example.org [[File:A.png]]] a\n* [http://example.org]").lists
      .flatMap(_.items)
      .map(_.words)
    words shouldBe Vector("a", "http://example.org")
  }

  it should "be what a reader sees of it, without the lists under it" in {
    val item = page("* '''a''' [[b|c]]<ref>d</ref> &amp; <!-- e -->f\n** g").lists.head.items.head
    item.words shouldBe "a c & f"
    item.lists.head.items.head.words shouldBe "g"
  }

  "An item" should "tell which nodes stand in it" in {
    val read = page("* [[a]]\n** [[b]]\n* [[c]]")
    val items = read.lists.head.items
    read.links.map(link => items.map(_.contains(link))) shouldBe
      Vector(Vector(true, false), Vector(true, false), Vector(false, true))
  }
