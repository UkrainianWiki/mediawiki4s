package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Locale

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

class TreeReaderSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  /** Wikitext with the tree that MediaWiki 1.47 gives for it, as [[TreeJson]]. */
  private val cases = Vector(
    "templates and parameters" -> Vector(
      "a{{b|c=d|e}}" -> """["a",["template",["b"],[[["c"],["d"]],[null,["e"]]]]]""",
      "{{{a|b}}}" -> """[["tplarg",["a"],[[null,["b"]]]]]""",
      "{{{{a}}|b}}" -> """[["template",[["template",["a"],[]]],[[null,["b"]]]]]""",
      "{{{{{a}}}}}" -> """[["template",[["tplarg",["a"],[]]],[]]]""",
      "{{{{{{a}}}|b}}}" -> """[["tplarg",[["tplarg",["a"],[]]],[[null,["b"]]]]]""",
      "{{{{a}}}}" -> """["{",["tplarg",["a"],[]],"}"]""",
      "{{a|[[b|c]]}}" -> """[["template",["a"],[[null,["[[b|c]]"]]]]]""",
      "{{a|b=c=d}}" -> """[["template",["a"],[[["b"],["c=d"]]]]]""",
      "{{a||=}}" -> """[["template",["a"],[[null,[]],[[],[]]]]]""",
      "{{|}}" -> """[["template",[],[[null,[]]]]]""",
      "{{}}" -> """[["template",[],[]]]""",
      "{{{}}}" -> """[["tplarg",[],[]]]""",
      "{{a]]}}" -> """[["template",["a]]"],[]]]""",
      "{{a|b}}}}" -> """[["template",["a"],[[null,["b"]]]],"}}"]""",
      "{{якщо|а=б}}" -> """[["template",["якщо"],[[["а"],["б"]]]]]""",
      "𝒳{{𝒳|𝒳}}𝒳" -> """["𝒳",["template",["𝒳"],[[null,["𝒳"]]]],"𝒳"]"""
    ),
    "what does not close as text, with what is whole in it" -> Vector(
      "{{a" -> """["{{a"]""",
      "{{a}" -> """["{{a}"]""",
      "{{{a}}" -> """["{",["template",["a"],[]]]""",
      "{{{{a}} b" -> """["{{",["template",["a"],[]]," b"]""",
      "[[a}}" -> """["[[a}}"]""",
      "[[[a]]]" -> """["[[[a]]]"]""",
      "[[a|{{b}}|c]]" -> """["[[a|",["template",["b"],[]],"|c]]"]""",
      "[[a\n==b==\n]]" -> """["[[a\n",["h",2,["==b=="]],"\n]]"]""",
      "{{a|\n==b==\n|c" -> """["{{a|\n",["h",2,["==b=="]],"\n|c"]""",
      "{{a|-{b}}" -> """["{{a|-{b}}"]"""
    ),
    "headings" -> Vector(
      "== a ==" -> """[["h",2,["== a =="]]]""",
      "== a =" -> """[["h",1,["== a ="]]]""",
      "= a ==" -> """[["h",1,["= a =="]]]""",
      "======= a =======" -> """[["h",6,["======= a ======="]]]""",
      "===" -> """[["h",1,["==="]]]""",
      "=====" -> """[["h",2,["====="]]]""",
      "=" -> """["="]""",
      "==" -> """["=="]""",
      "" -> """[]""",
      "== a == b" -> """["== a == b"]""",
      "== a [[b ==\nc" -> """["== a [[b ==\nc"]""",
      "== a == <!--c-->" -> """[["h",2,["== a == ",["comment","<!--c-->"]]]]""",
      "== a ==<!--c-->b" -> """["== a ==",["comment","<!--c-->"],"b"]""",
      "== a <!--c-->==<!--d--> <!--e--> " -> """[["h",2,["== a ",["comment","<!--c-->"],"==",["comment","<!--d-->"]," ",["comment","<!--e-->"]," "]]]""",
      "==a==\r" -> """["==a==\r"]""",
      "== {{a|\n== b ==\n}} ==" -> """[["h",2,["== ",["template",["a"],[[null,["\n",["h",2,["== b =="]],"\n"]]]]," =="]]]"""
    ),
    "a line of an argument that begins with =" -> Vector(
      "{{a|\n=b}}" -> """[["template",["a"],[[["\n"],["b"]]]]]""",
      "{{a|\nb=c}}" -> """[["template",["a"],[[["\nb"],["c"]]]]]""",
      "{{a|b\n=c=\n}}" -> """[["template",["a"],[[["b\n"],["c=\n"]]]]]""",
      "{{a|\n==b}}\n}}" -> """[["template",["a"],[[null,["\n==b}}\n"]]]]]""",
      "{{a|\n== b | c ==\n}}" -> """[["template",["a"],[[null,["\n",["h",2,["== b | c =="]],"\n"]]]]]""",
      "{{a|\n==b==<!--c-->\n<!--d-->\n==e==\n}}" -> """[["template",["a"],[[null,["\n",["h",2,["==b==",["comment","<!--c-->"]]],"\n",["comment","<!--d-->\n"],["h",2,["==e=="]],"\n"]]]]]"""
    ),
    "comments" -> Vector(
      "x\n<!--c-->\ny" -> """["x\n",["comment","<!--c-->\n"],"y"]""",
      "x\n  <!--c--> <!--d--> \n== a ==" -> """["x\n",["comment","  <!--c--> "],["comment","<!--d--> \n"],["h",2,["== a =="]]]""",
      "<!--c-->\ny" -> """[["comment","<!--c-->"],"\ny"]""",
      "x\n<!--c--><!--d\ny" -> """["x\n",["comment","<!--c-->"],["comment","<!--d\ny"]]""",
      "x\n<!--c-->y" -> """["x\n",["comment","<!--c-->"],"y"]""",
      "<!-- a" -> """[["comment","<!-- a"]]""",
      "<!-->a-->b" -> """[["comment","<!-->a-->"],"b"]""",
      "{{a|<!--b}}" -> """["{{a|",["comment","<!--b}}"]]""",
      "{{a|<!--|b}}-->|c}}" -> """[["template",["a"],[[null,[["comment","<!--|b}}-->"]]],[null,["c"]]]]]""",
      "{{a<!--b-->|c<!--d-->=e}}" -> """[["template",["a",["comment","<!--b-->"]],[[["c",["comment","<!--d-->"]],["e"]]]]]"""
    ),
    "extensions' tags" -> Vector(
      "<nowiki>{{a}}</nowiki>" -> """[["ext","nowiki","<nowiki>{{a}}</nowiki>","{{a}}"]]""",
      "<ref>a" -> """["<ref>a"]""",
      "<REF name=x />" -> """[["ext","ref","<REF name=x />",null]]""",
      "<ref/>" -> """[["ext","ref","<ref/>",null]]""",
      "<ref/ >a</ref>" -> """["<ref/ >a</ref>"]""",
      "<ref\n>a</REF\t>b</ref>" -> """[["ext","ref","<ref\n>a</REF\t>","a"],"b</ref>"]""",
      "<ref\u00a0>a</ref>" -> """["<ref\u00a0>a</ref>"]""",
      "<ref name=\"/\">a</ref>" -> """[["ext","ref","<ref name=\"/\">a</ref>","a"]]""",
      "<ref>a<ref>b</ref>" -> """[["ext","ref","<ref>a<ref>b</ref>","a<ref>b"]]""",
      "<ref <ref>a</ref>" -> """[["ext","ref","<ref <ref>a</ref>","a"]]""",
      "<refs>a</refs>" -> """["<refs>a</refs>"]""",
      "<section>a</\u017fection><SECTION>b</SECTION>" -> """[["ext","section","<section>a</\u017fection><SECTION>b</SECTION>","a</\u017fection><SECTION>b"]]""",
      "<page-collection>{{a}}</page-collection>" -> """[["ext","page-collection","<page-collection>{{a}}</page-collection>","{{a}}"]]""",
      "{{a|<ref>|}}</ref>|b}}" -> """[["template",["a"],[[null,[["ext","ref","<ref>|}}</ref>","|}}"]]],[null,["b"]]]]]""",
      "{{a|<nowiki>|b}}" -> """[["template",["a"],[[null,["<nowiki>"]],[null,["b"]]]]]""",
      "a<b" -> """["a<b"]"""
    ),
    "what a page that is viewed leaves out" -> Vector(
      "<includeonly>{{a}}</includeonly>b" -> """[["ignore","<includeonly>{{a}}</includeonly>"],"b"]""",
      "<includeonly>a" -> """[["ignore","<includeonly>a"]]""",
      "<INCLUDEONLY>a" -> """["<INCLUDEONLY>a"]""",
      "<includeonly/>a" -> """[["ignore","<includeonly/>"],"a"]""",
      "</includeonly>a" -> """["</includeonly>a"]""",
      "<noinclude>{{a}}</noinclude>" -> """[["ignore","<noinclude>"],["template",["a"],[]],["ignore","</noinclude>"]]""",
      "</NoInclude >a" -> """[["ignore","</NoInclude >"],"a"]""",
      "<noinclude" -> """["<noinclude"]""",
      "<onlyinclude>a</onlyinclude>" -> """[["ignore","<onlyinclude>"],"a",["ignore","</onlyinclude>"]]"""
    ),
    "variants of a language" -> Vector(
      "-{a|b}-" -> """["-{a|b}-"]""",
      "{{t|-{a|b}-}}" -> """[["template",["t"],[[null,["-{a|b}-"]]]]]""",
      "{{t|-{a|b\n=c=\n}-}}" -> """[["template",["t"],[[null,["-{a|b\n=c=\n}-"]]]]]""",
      "-{{a}}" -> """["-",["template",["a"],[]]]""",
      "-{{{a}}" -> """["-{",["template",["a"],[]]]""",
      "-{{{a}}}-" -> """["-",["tplarg",["a"],[]],"-"]""",
      "-{{{{a}}}}-" -> """["-{",["tplarg",["a"],[]],"}-"]""",
      "-{{{a}}|b\n=c}-" -> """["-{",["template",["a"],[]],"|b\n=c}-"]""",
      "-{a}}-" -> """["-{a}}-"]""",
      "x-{y" -> """["x-{y"]"""
    )
  )

  private val texts = cases.flatMap((_, rows) => rows.map((text, _) => text))

  private def read(text: String): Vector[Node] =
    TreeReader.read(text, Span(0, text.length), syntax)

  private def checkTree(text: String, tree: String) =
    withClue(s"$text: ")(TreeJson.of(text, read(text)) shouldBe ujson.read(tree))

  behavior of "TreeReader"

  cases.foreach: (what, rows) =>
    it should s"read $what as MediaWiki does" in rows.foreach(checkTree)

  it should "lose nothing of the source" in texts.foreach: text =>
    withClue(s"$text: ")(Spans.areWhole(Span(0, text.length), read(text)) shouldBe true)

  /** The same for a page that is transcluded (`DOM_FOR_INCLUSION`). */
  private val transcluded = Vector(
    "a<noinclude>b</noinclude>c" -> """["a",["ignore","<noinclude>b</noinclude>"],"c"]""",
    "<includeonly>{{a}}</includeonly>" ->
      """[["ignore","<includeonly>"],["template",["a"],[]],["ignore","</includeonly>"]]""",
    "a<noinclude>{{b}}" -> """["a",["ignore","<noinclude>{{b}}"]]""",
    "<NOINCLUDE>b" -> """["<NOINCLUDE>b"]""",
    "<noinclude/>b" -> """[["ignore","<noinclude/>"],"b"]""",
    "a<onlyinclude>b</onlyinclude>c<onlyinclude>d</onlyinclude>e" ->
      """[["ignore","a<onlyinclude>"],"b",["ignore","</onlyinclude>c<onlyinclude>"],"d",["ignore","</onlyinclude>e"]]""",
    "<onlyinclude>{{a|</onlyinclude>x<onlyinclude>b}}</onlyinclude>" ->
      """[["ignore","<onlyinclude>"],["template",["a"],[[null,[["ignore","</onlyinclude>x<onlyinclude>"],"b"]]]],["ignore","</onlyinclude>"]]""",
    "x<onlyinclude>== a ==\n</onlyinclude>" ->
      """[["ignore","x<onlyinclude>"],["h",2,["== a =="]],"\n",["ignore","</onlyinclude>"]]""",
    "<onlyinclude>== a </onlyinclude>b==" ->
      """[["ignore","<onlyinclude>"],"== a ",["ignore","</onlyinclude>b=="]]""",
    "<onlyinclude>a\n</onlyinclude>x<onlyinclude>== b ==\nc</onlyinclude>" ->
      """[["ignore","<onlyinclude>"],"a\n",["ignore","</onlyinclude>x<onlyinclude>"],"== b ==\nc",["ignore","</onlyinclude>"]]""",
    "a<onlyinclude>b<onlyinclude>c</onlyinclude>d" ->
      """[["ignore","a<onlyinclude>"],"b<onlyinclude>c",["ignore","</onlyinclude>d"]]""",
    "a<onlyinclude>b" -> """["a<onlyinclude>b"]""",
    "a<onlyinclude >b</onlyinclude>" -> """["a<onlyinclude >b</onlyinclude>"]""",
    "a<ONLYINCLUDE>b</ONLYINCLUDE>" -> """["a<ONLYINCLUDE>b</ONLYINCLUDE>"]"""
  )

  private def readTranscluded(text: String): Vector[Node] =
    TreeReader.read(text, Span(0, text.length), syntax, Reading.Transcluded)

  it should "read a page that is transcluded as MediaWiki does" in transcluded.foreach:
    (text, tree) =>
      withClue(s"$text: "):
        TreeJson.of(text, readTranscluded(text)) shouldBe ujson.read(tree)
        Spans.areWhole(Span(0, text.length), readTranscluded(text)) shouldBe true

  it should "read the content of a tag as transcluded too" in {
    val source = "<ref>a<includeonly>b</includeonly><noinclude>c</noinclude></ref>"
    val content = readTranscluded(source).collect { case tag: Node.Extension => tag.children }
    TreeJson.of(source, content.flatten) shouldBe ujson.read(
      """["a",["ignore","<includeonly>"],"b",["ignore","</includeonly>"],["ignore","<noinclude>c</noinclude>"]]"""
    )
  }

  it should "give neighbouring texts as one node" in {
    read("a [[b|c]] -{d}- {{e") shouldBe Vector(Node.Text(Span(0, 19)))
  }

  it should "tell the spans of a call's parts" in {
    read("{{a|b=c}}") shouldBe Vector(
      Node.Template(
        Span(0, 9),
        Part(Span(2, 3), Vector(Node.Text(Span(2, 3)))),
        Vector(
          Argument(
            Some(Part(Span(4, 5), Vector(Node.Text(Span(4, 5))))),
            Part(Span(6, 7), Vector(Node.Text(Span(6, 7))))
          )
        )
      )
    )
  }

  it should "read a part of a longer text as if it stood alone" in {
    val surroundings =
      Vector("{{x|\n== " -> " ==\n}}", "\n" -> "\n", "=-" -> "=-->{}>", "<" -> "</ref>")
    for
      text <- texts
      (before, after) <- surroundings
    do
      val source = before + text + after
      val within = Span(before.length, before.length + text.length)
      val nodes = TreeReader.read(source, within, syntax)
      withClue(s"$source: "):
        TreeJson.of(source, nodes) shouldBe TreeJson.of(text, read(text))
        Spans.all(nodes) shouldBe Spans
          .all(read(text))
          .map(span => Span(span.start + before.length, span.end + before.length))
  }

  it should "read the same whatever the language of the machine" in {
    val before = Locale.getDefault
    Locale.setDefault(Locale.forLanguageTag("tr"))
    try cases.foreach((_, rows) => rows.foreach(checkTree))
    finally Locale.setDefault(before)
  }

  it should "open no more than 5,000 brackets of a kind, as MediaWiki does" in {
    val most = 5000
    val source = "{{a|" * (most + 1) + "}}" * (most + 1)
    val nodes = read(source)
    nodes.map(_.span) shouldBe Vector(
      Span(0, source.length - 2),
      Span(source.length - 2, source.length)
    )
    Spans.all(nodes) should contain(Span(4 * (most - 1) + 2, 4 * (most + 1)))
  }
