package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, SiteInfo, TitleCodec}

import Node.*

class LinkReaderSpec extends AnyFlatSpec with Matchers:

  private def namespace(id: Namespace, name: String, canonical: String): NamespaceInfo =
    NamespaceInfo(
      id,
      name,
      Some(canonical),
      NamespaceInfo.Case.FirstLetter,
      content = false,
      subpages = true
    )

  private val titles = TitleCodec(
    Vector(
      namespace(Namespace.Talk, "Обговорення", "Talk"),
      namespace(Namespace.File, "Файл", "File"),
      namespace(Namespace.Category, "Категорія", "Category")
    ),
    Vector.empty,
    Vector(SiteInfo.Interwiki("w", "https://example.org/$1", local = false, language = None))
  )

  private val syntax = WikiSyntax.wikimedia(titles)

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  /** Each link's target and parts, as they are written. */
  private def links(source: String): Vector[Vector[String]] =
    val page = parse(source)
    page.links.map(link => (link.target +: link.parts).map(part => page.text(part.span)))

  private def link(target: String, parts: String*): Vector[String] = target +: parts.toVector

  /** Wikitext with the links that MediaWiki 1.47 finds in it. */
  private val cases = Vector(
    "a link, with a label or without one" -> Vector(
      "[[a]]" -> Vector(link("a")),
      "x [[a]] y [[b]]" -> Vector(link("a"), link("b")),
      "[[a|b]]" -> Vector(link("a", "b")),
      "[[a|b|c]]" -> Vector(link("a", "b|c")),
      "[[a|b\nc]]" -> Vector(link("a", "b\nc")),
      "[[a#b|c]]" -> Vector(link("a#b", "c")),
      "[[ a |b]]" -> Vector(link(" a ", "b")),
      "[[:Category:A]] [[Category:A|b]]" ->
        Vector(link(":Category:A"), link("Category:A", "b"))
    ),
    "a label of at least one character" -> Vector(
      "[[a|]]" -> Vector.empty,
      "[[a|]] b]]" -> Vector(link("a", "]] b")),
      "[[a|]]]" -> Vector(link("a", "]")),
      "[[a|<!--b-->]]" -> Vector.empty
    ),
    "a ] after a label with a [ as its last character" -> Vector(
      "[[a|[https://example.org b]]]" -> Vector(link("a", "[https://example.org b]")),
      "[[a|b]]]" -> Vector(link("a", "b")),
      "[[a|b]] [c]]]" -> Vector(link("a", "b"))
    ),
    "no link where the brackets hold none" -> Vector(
      "[[]]" -> Vector.empty,
      "[[|]]" -> Vector.empty,
      "[[|a]]" -> Vector.empty,
      "[[a" -> Vector.empty,
      "[[a|b" -> Vector.empty,
      "[[a]b]]" -> Vector.empty,
      "[[a\nb]]" -> Vector.empty,
      "[[a{b]]" -> Vector.empty,
      "[[a}b]]" -> Vector.empty,
      "[[a<b]]" -> Vector.empty,
      "[[a>b]]" -> Vector.empty
    ),
    "the innermost of links in links" -> Vector(
      "[[a|b [[c]] d]]" -> Vector(link("c")),
      "[[a [[b]] c]]" -> Vector(link("b")),
      "[[[a]]]" -> Vector.empty,
      "[[[[a]]]]" -> Vector(link("a")),
      "[[[[[a|b]]" -> Vector.empty
    ),
    "a file's parts" -> Vector(
      "[[File:a.jpg]]" -> Vector(link("File:a.jpg")),
      "[[File:a.jpg|thumb|b]]" -> Vector(link("File:a.jpg", "thumb", "b")),
      "[[File:a.jpg||b|]]" -> Vector(link("File:a.jpg", "", "b", "")),
      "[[File:a.jpg|-{b|c}-|d]]" -> Vector(link("File:a.jpg", "-{b|c}-", "d")),
      "[[File:a.jpg|b}-|c]]" -> Vector(link("File:a.jpg", "b}-|c")),
      "[[:File:a.jpg|b|c]]" -> Vector(link(":File:a.jpg", "b|c")),
      "[[w:File:a.jpg|b|c]]" -> Vector(link("w:File:a.jpg", "b|c"))
    ),
    "links in a file's caption" -> Vector(
      "[[File:a.jpg|thumb|b [[c]] d]]" ->
        Vector(link("File:a.jpg", "thumb", "b [[c]] d"), link("c")),
      "[[Файл:a.jpg|[[c]]]]" -> Vector(link("Файл:a.jpg", "[[c]]"), link("c")),
      "[[File:a.jpg|[[b|c]]|[[d|e]]]] [[f]]" ->
        Vector(
          link("File:a.jpg", "[[b|c]]", "[[d|e]]"),
          link("b", "c"),
          link("d", "e"),
          link("f")
        ),
      "[[File:a.jpg|b [[c{|d]] e]]" -> Vector(link("File:a.jpg", "b [[c{", "d]] e")),
      "[[File:a.jpg|]] b [[c]] d]]" -> Vector(link("File:a.jpg", "]] b [[c]] d"), link("c")),
      "[[File:a.jpg|b [[c|]] d]] e]]" -> Vector(link("File:a.jpg", "b [[c", "]] d")),
      "[[File:a.jpg|b [[c|[d]]]]]" ->
        Vector(link("File:a.jpg", "b [[c|[d]]"), link("c", "[d")),
      "[[:File:a.jpg|b [[c]] d]]" -> Vector(link("c"))
    ),
    // By then a caption's marks of italic and bold are tags, those of other texts are not.
    "a link to a name with the marks of italic, but for one in a caption" -> Vector(
      "[[''a'']]" -> Vector(link("''a''")),
      "[[File:a.jpg|b [[''c'']]]]" -> Vector(link("File:a.jpg", "b [[''c'']]")),
      "[[File:a.jpg|[[b'<!--x-->'c]]]]" -> Vector(link("File:a.jpg", "[[b'<!--x-->'c]]")),
      "[[File:a.jpg|[[''b''|c]]]]" -> Vector(link("File:a.jpg", "[[''b''", "c]]")),
      "[[File:a.jpg|''[[b]]'' [[c|''d'']]]]" ->
        Vector(link("File:a.jpg", "''[[b]]'' [[c|''d'']]"), link("b"), link("c", "''d''")),
      "[[File:a.jpg|[[b'c]]]]" -> Vector(link("File:a.jpg", "[[b'c]]"), link("b'c"))
    ),
    "a file whose caption does not end as text" -> Vector(
      "[[File:a.jpg|b [[c]] d" -> Vector(link("c")),
      "[[File:a.jpg|b [[c d" -> Vector.empty,
      "[[File:a.jpg|x [[File:b.jpg|y [[c]] z]] w]]" -> Vector(link("c")),
      "[[File:a.jpg|x [[File:b.jpg|y]] [[c]] z" ->
        Vector(link("File:b.jpg", "y"), link("c")),
      "[[File:a.jpg|x [[b [[File:c.jpg|y [[d]] z]]" ->
        Vector(link("File:c.jpg", "y [[d]] z"), link("d"))
    ),
    "no link to what no page can be called" -> Vector(
      "[[https://example.org]]" -> Vector.empty,
      "[[HTTPS://example.org|a]]" -> Vector.empty,
      "[[ //example.org]]" -> Vector.empty,
      "[[:https://example.org]]" -> Vector(link(":https://example.org")),
      "[[ ]]" -> Vector.empty,
      "[[:]]" -> Vector.empty,
      "[[::a]]" -> Vector.empty,
      "[[File:]]" -> Vector.empty,
      "[[File:#a]]" -> Vector.empty,
      "[[Talk:File:a.jpg]]" -> Vector.empty,
      "[[Talk:w:a]]" -> Vector.empty,
      "[[Talk:File:]]" -> Vector.empty,
      "[[~~~]]" -> Vector.empty,
      "[[a/../b]]" -> Vector.empty,
      "[[.]]" -> Vector.empty,
      s"[[${"a" * 256}]]" -> Vector.empty
    ),
    "a link within the page or to one beside it" -> Vector(
      "[[#a]]" -> Vector(link("#a")),
      "[[&nbsp;#a]]" -> Vector(link("&nbsp;#a")),
      "[[:#a|b]]" -> Vector(link(":#a", "b")),
      "[[/a]]" -> Vector(link("/a")),
      "[[../a]]" -> Vector(link("../a")),
      "[[../]]" -> Vector(link("../")),
      "[[../../a#b|c]]" -> Vector(link("../../a#b", "c")),
      "[[../File:a.jpg|b|c]]" -> Vector(link("../File:a.jpg", "b|c"))
    ),
    "the codes in a target" -> Vector(
      "[[a%20b]]" -> Vector(link("a%20b")),
      "[[100%]]" -> Vector(link("100%")),
      "[[%D0%B0]]" -> Vector(link("%D0%B0")),
      "[[%D0]]" -> Vector.empty,
      "[[a%5Bb]]" -> Vector.empty,
      "[[a%0Ab]]" -> Vector.empty,
      "[[a%2541]]" -> Vector.empty,
      "[[https%3A//example.org]]" -> Vector.empty,
      "[[File%3Aa.jpg|b|c]]" -> Vector(link("File%3Aa.jpg", "b", "c")),
      "[[a&amp;b]]" -> Vector(link("a&amp;b")),
      "[[a&copy;b]]" -> Vector(link("a&copy;b")),
      "[[a&amp;amp;b]]" -> Vector.empty,
      "[[a&ї;b]]" -> Vector.empty,
      "[[a#b > c]]" -> Vector(link("a#b > c")),
      "[[a#b < c]]" -> Vector(link("a#b < c")),
      "[[a#<b>c</b>]]" -> Vector.empty,
      "[[a#%D0]]" -> Vector.empty,
      "[[a&#124;b]]" -> Vector.empty,
      "[[a&#x7C;b]]" -> Vector.empty,
      "[[a&vert;b]]" -> Vector.empty,
      "[[a&#0;b]]" -> Vector.empty,
      s"[[a&#${"9" * 30};b]]" -> Vector.empty,
      "[[&nbsp;]]" -> Vector.empty,
      "[[File&#58;a.jpg|b|c]]" -> Vector(link("File&#58;a.jpg", "b", "c")),
      "[[\u200eFile:a.jpg|b|c]]" -> Vector(link("\u200eFile:a.jpg", "b", "c"))
    ),
    // MediaWiki begins its own marks with U+007F, so it reads one of the page as a `?`.
    "a link with U+007F, but for one written as a code" -> Vector(
      "[[a\u007f|b]]" -> Vector(link("a\u007f", "b")),
      "[[File:a\u007f.jpg|b [[c]]]]" ->
        Vector(link("File:a\u007f.jpg", "b [[c]]"), link("c")),
      "[[a%7Fb]]" -> Vector.empty,
      "[[a&#127;b]]" -> Vector.empty
    ),
    "a link to a section with what looks like a tag, but none with a tag of HTML" -> Vector(
      "[[a#<maplink>|b <code><maplink></code>]]" ->
        Vector(link("a#<maplink>", "b <code><maplink></code>")),
      "[[a#</maplink>]]" -> Vector(link("a#</maplink>")),
      "[[a#<b|c]]" -> Vector(link("a#<b", "c")),
      "[[a#<b |c<]] >" -> Vector(link("a#<b ", "c<")),
      "[[File:a.jpg|b [[c#<maplink>]]]]" ->
        Vector(link("File:a.jpg", "b [[c#<maplink>]]"), link("c#<maplink>")),
      "[[a<maplink>]]" -> Vector.empty,
      "[[a#<B>]]" -> Vector.empty,
      "[[a#</b>]]" -> Vector.empty,
      "[[a#<b/>]]" -> Vector.empty,
      "[[a#<b |c]] d>" -> Vector.empty
    ),
    "a link around other nodes" -> Vector(
      "[[a|{{b}}]]" -> Vector(link("a", "{{b}}")),
      "[[a|{{b|c}}|{{{d|e}}}]]" -> Vector(link("a", "{{b|c}}|{{{d|e}}}")),
      "[[{{a}}|b]]" -> Vector(link("{{a}}", "b")),
      "[[File:{{a}}.jpg|b|c]]" -> Vector(link("File:{{a}}.jpg", "b", "c")),
      "[[https://{{a}}]]" -> Vector.empty,
      "[[a|<nowiki>]]</nowiki>b]]" -> Vector(link("a", "<nowiki>]]</nowiki>b")),
      "[[a<nowiki/>|b]]" -> Vector.empty,
      "[[a|b\n== c ==\nd]]" -> Vector(link("a", "b\n== c ==\nd"))
    ),
    // The wiki shows such a call as text, with its braces.
    "no target with a call whose name no page can have" -> Vector(
      "[[a{{[b}}]]" -> Vector.empty,
      "[[a{{[b}}|c]]" -> Vector.empty,
      "[[File:a{{[b}}|c [[d]]]]" -> Vector(link("d")),
      "[[a{{[[b]]}}c]]" -> Vector(link("b")),
      "[[a|{{[b}}]]" -> Vector(link("a", "{{[b}}")),
      "[[a{{b<nowiki/>}}]]" -> Vector.empty,
      "[[a{{b#<nowiki/>}}]]" -> Vector(link("a{{b#<nowiki/>}}")),
      "[[a{{b#[[c]]}}]]" -> Vector(link("a{{b#[[c]]}}"), link("c")),
      "[[a{{b#\n==[[c]]==\n}}]]" -> Vector(link("a{{b#\n==[[c]]==\n}}"), link("c")),
      "[[a{{#if:b}}{{PAGENAME}}{{c{{d}}}}]]" -> Vector(link("a{{#if:b}}{{PAGENAME}}{{c{{d}}}}"))
    ),
    "a link as if it had no comments and no ignored marks" -> Vector(
      "[[a<!--x-->b]]" -> Vector(link("a<!--x-->b")),
      "[<!--x-->[a]<!--y-->]" -> Vector(link("a")),
      "[[a<!--x-->|<!--y-->b<!--z-->]]" -> Vector(link("a<!--x-->", "<!--y-->b<!--z-->")),
      "[[Fi<!--x-->le:a.jpg|b|c]]" -> Vector(link("Fi<!--x-->le:a.jpg", "b", "c")),
      "[[a<noinclude>b</noinclude>]]" -> Vector(link("a<noinclude>b</noinclude>")),
      "[[a|<includeonly>b</includeonly>]]" -> Vector.empty
    ),
    "links in each list of siblings alone" -> Vector(
      "<nowiki>[[a]]</nowiki>" -> Vector.empty,
      "<!--[[a]]-->" -> Vector.empty,
      "<ref>[[a]]</ref>" -> Vector(link("a")),
      "[[a|<ref>[[b]]</ref>]]" -> Vector(link("a", "<ref>[[b]]</ref>"), link("b")),
      "{{a|[[b}}]]" -> Vector.empty,
      "{{a|b=[[c|d=e]]|[[f]]}}" -> Vector(link("c", "d=e"), link("f")),
      "{{{a|[[b]]}}}" -> Vector(link("b")),
      "== [[a]] ==" -> Vector(link("a")),
      "[[a|b\n== [[c]] ==\nd]]" -> Vector(link("c")),
      "[[a|b\n== c]] ==\n[[d]]" -> Vector(link("d"))
    )
  )

  behavior of "Document.links"

  cases.foreach: (what, rows) =>
    it should s"give $what" in rows.foreach: (source, expected) =>
      withClue(s"$source: ")(links(source) shouldBe expected)

  it should "put a link where it stands in a file's caption" in {
    parse("[[File:a.jpg|b [[c]] d]]").nodes shouldBe Vector(
      Link(
        Span(0, 24),
        Part(Span(2, 12), Vector(Text(Span(2, 12)))),
        Vector(
          Part(
            Span(13, 22),
            Vector(
              Text(Span(13, 15)),
              Link(Span(15, 20), Part(Span(17, 18), Vector(Text(Span(17, 18)))), Vector.empty),
              Text(Span(20, 22))
            )
          )
        )
      )
    )
  }

  it should "keep a template in the part it stands in" in {
    val nodes = parse("x[[a|b{{c}}]]").links.flatMap(_.parts).flatMap(_.nodes)
    nodes.map(_.span) shouldBe Vector(Span(5, 6), Span(6, 11))
  }

  it should "keep a comment among the nodes of the target" in {
    parse("[[a<!--x-->b]]").links.map(_.target.nodes) shouldBe Vector(
      Vector(Text(Span(2, 3)), Comment(Span(3, 11)), Text(Span(11, 12)))
    )
  }

  it should "lose nothing of the source" in
    cases
      .flatMap((_, rows) => rows)
      .foreach: (source, _) =>
        withClue(s"$source: "):
          Spans.areWhole(Span(0, source.length), parse(source).nodes) shouldBe true

  "LinkReader" should "give back the same nodes where there is no link" in {
    val source = "a {{b}} [[c"
    val nodes = TreeReader.read(source, Span(0, source.length), syntax)
    LinkReader.read(source, nodes, syntax) shouldBe nodes
  }
