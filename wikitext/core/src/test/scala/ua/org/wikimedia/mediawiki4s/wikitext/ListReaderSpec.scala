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

  /** Each list as [[shown]] has it, one in HTML with a `<` before its mark. */
  private def html(text: String): Vector[String] =
    def of(list: WikiList): String =
      val items = list.items.map(item => item.words + item.lists.map(of).mkString)
      val mark =
        shown(WikiList(list.span, list.kind, Vector.empty, list.isHtml)).takeWhile(_ != '[')
      items.mkString(s"${if list.isHtml then "<" else ""}$mark[", ", ", "]")
    page(text).lists.map(of)

  "A list in HTML" should "have its items, whose ends may be missing" in {
    html("<ul><li>a</li>\n<li>b</li></ul>") shouldBe Vector("<*[a, b]")
    html("<OL class=c><LI value=3>a<li>b</OL>") shouldBe Vector("<#[a, b]")
    html("<dl><dt>a<dd>b<dd>c</dl>") shouldBe Vector("<:[a, b, c]")
    page("<dl><dt>a<dd>b</dl>").lists.head.items.map(_.isTerm) shouldBe Vector(true, false)
    html("<ul><li>a") shouldBe Vector("<*[a]")
    html("<ul><li/>a</ul>") shouldBe Vector("<*[]")
    page("<ul><li/>a</ul>").lists.head.items.map(_.text) shouldBe Vector("")
  }

  it should "stand in items of marks, and lists of marks in its items" in {
    html("* a <ul><li>b</li></ul> c\n* d") shouldBe Vector("*[a c<*[b], d]")
    html("<ul><li>a\n* b\n* c\n</li><li>d</ul>") shouldBe Vector("<*[a*[b, c], d]")
    html("<ol><li>a<ul><li>b</ul>c</ol>") shouldBe Vector("<#[a c<*[b]]")
    html("* a <ul><li>b\n* c</li></ul>\n* d") shouldBe Vector("*[a<*[b, c], d]")
  }

  it should "be given by itself when it stands right in another one" in {
    html("<ul><li>a</li><ul><li>b</li></ul></ul>") shouldBe Vector("<*[a]", "<*[b]")
    html("<ul>\n* a\n</ul>") shouldBe Vector("<*[]", "*[a]")
    html("<ul><li>a<ul>x<ul><li>b</ul></ul></ul>") shouldBe Vector("<*[a<*[]]", "<*[b]")
    html("<ul></ul>") shouldBe Vector("<*[]")
  }

  it should "end with the cell in which it began" in {
    html("{|\n| <ul><li>a\n| b</li>\n* c\n|}") shouldBe Vector("<*[a]", "*[c]")
    html("<table><tr><td><ul><li>a<td>b</table>") shouldBe Vector("<*[a]")
    html("<ul><li><table><tr><td><ul><li>a</ul></ul>b</table>c<li>d</ul>") shouldBe
      Vector("<*[c<*[a], d]")
    html("<ul><table><tr><td><li>a</table><li>b</ul>") shouldBe Vector("<*[b]")
  }

  it should "end with the <div> in which it began, and keep no item open for one in it" in {
    html("<ul><li><div>a<li>b</div></ul>") shouldBe Vector("<*[a, b]")
    html("<ul><li><div><ul><li>a</div>b</ul>") shouldBe Vector("<*[b<*[a]]")
    html("<div><ul><li>a</div>\n* b") shouldBe Vector("<*[a]", "*[b]")
    html("<span><ul><li>a</span>b</ul>") shouldBe Vector("<*[ab]")
  }

  it should "not mind ends that end nothing" in {
    html("</ul></li>\n* a\n* b") shouldBe Vector("*[a, b]")
    html("<ol><li>a</ul><li>b</ol>") shouldBe Vector("<#[a, b]")
    html("<ul><li>a</li></li><li>b</ul></ul>\n* c") shouldBe Vector("<*[a, b]", "*[c]")
  }

  it should "end a list of marks as MediaWiki does" in {
    html("* a</ul>\n* b") shouldBe Vector("*[a]")
    html("<div>\n* a</div>\n* b") shouldBe Vector("*[a]")
    html("<div>\n* a\n* b\n</div>\n* c") shouldBe Vector("*[a, b]", "*[c]")
    html("* a</li>b\n* c") shouldBe Vector("*[a, c]")
  }

  it should "have items in it alone, each where a tag may stand" in {
    html("<li>a</li>") shouldBe empty
    html("*<li>a</li>") shouldBe Vector("*[, a]")
    html("<dl><li>a</dl><ul><dd>b</ul>") shouldBe Vector("<:[a]", "<*[b]")
    html("<menu><li>a</li></menu>") shouldBe empty
    html("<nowiki><ul><li>a</ul></nowiki><!--<ul>--><ul") shouldBe empty
    html("{{a|<ul><li>b</ul>}}") shouldBe empty
    html("{| title=\"b\" <ul>\n| <li>a\n|}") shouldBe empty
    html("a<ref><ul><li>b</ul></ref>") shouldBe Vector("<*[b]")
  }

  it should "go from its tag to its end" in {
    val text = "a <ul class=b>\n<li>c <!--d--></li>\n<li> e\n</ul> f <ol><li>g<ol><li>h\n\n"
    val read = page(text)
    read.lists.map(list => read.text(list.span)) shouldBe
      Vector("<ul class=b>\n<li>c <!--d--></li>\n<li> e\n</ul>", "<ol><li>g<ol><li>h")
    val items = read.lists.head.items
    items.map(item => read.text(item.span)) shouldBe Vector("<li>c <!--d--></li>", "<li> e")
    items.map(item => read.text(item.content)) shouldBe Vector("c", " e")
    items.map(_.text) shouldBe Vector("c", "e")
  }

  it should "stand in its item's text when more of it follows" in {
    val item = page("* a <ul><li>b</ul> c\n** d").lists.head.items.head
    item.text shouldBe "a <ul><li>b</ul> c"
    item.words shouldBe "a c"
    item.lists.map(_.isHtml) shouldBe Vector(true, false)
    page("* a <ul><li>b</ul>").lists.head.items.head.text shouldBe "a"
  }

  it should "be found with a comment in the name of its tag" in {
    html("<u<!--a-->l><li>b</ul>") shouldBe Vector("<*[b]")
    html("<<!--a-->ol><l<!--b-->i>c</ol>") shouldBe Vector("<#[c]")
    page("<ta<!--a-->ble><tr><td>b</table>").tables should have size 1
  }

  it should "not end with a heading that another one has ended" in {
    html("<h1><h2>a</h2><ul><li>b</h1>c</ul>") shouldBe Vector("<*[b c]")
  }

  "The words of an item" should "have nothing of the tables in it" in {
    val text = "<ul><li>a\n{| class=b\n| c\n* d\n|}\ne</li></ul>"
    html(text) shouldBe Vector("<*[a e*[d]]")
    html("* a <table><tr><td>b</table> c") shouldBe Vector("*[a c]")
  }

  /** Of the first item of the first list. */
  private def words(text: String): String = page(text).lists.head.items.head.words

  it should "be those of a link whose label has a list or a table in it" in {
    words("<ul><li>[[A|x<ul><li>b</ul>y]]</ul>") shouldBe "x y"
    words("<ul><li>[https://example.org x<ul><li>b</ul>y]</ul>") shouldBe "x y"
    words("* [[A|x <table><tr><td>b</table> y]] c") shouldBe "x y c"
  }

  it should "have nothing of a file whose caption has a list or a table" in {
    words("* [[File:A.png|thumb|x <ul><li>y</li></ul>]] b") shouldBe "b"
    words("* [[File:A.png|thumb|x <table><tr><td>y</td></tr></table>]] b") shouldBe "b"
  }

  it should "be those of a heading with a list in it" in {
    words("<ul><li>a\n== H <ul><li>q</li></ul> ==\nb</li></ul>") shouldBe "a H b"
  }

  it should "keep a mark that stands behind a list or a table, and not at the beginning of a line" in {
    words("* a <ul><li>b</li></ul>: c") shouldBe "a : c"
    words("* a <ul><li>b</li></ul>---- c") shouldBe "a ---- c"
    words("<ul><li>a\n{|\n| b\n|}* c\n</ul>") shouldBe "a * c"
    words("<ul><li>a <ul><li>b</ul>\n----c</ul>") shouldBe "a c"
  }
