package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HelpTextSpec extends AnyFlatSpec with Matchers:

  private def doc(wikitext: String): String = HelpText.scaladoc(HelpText.parse(wikitext), _ => None)

  /** How many times longer than plain text of its length a pathological text may take to parse, and
    * the slack added for a short run: far above a linear reading, far below a quadratic one at the
    * sizes of `Pathological`.
    */
  private val PlainRatio = 20.0
  private val SlackSeconds = 1.0
  private val NanosPerSecond = 1e9

  private def seconds(work: => Any): Double =
    val started = System.nanoTime()
    work: Unit
    (System.nanoTime() - started) / NanosPerSecond

  /** Every string of the recorded wikitext help pass (`help/wikitext.json`). */
  private lazy val recordedTexts: Vector[String] =
    val file = Path.of(getClass.getResource("/help/wikitext.json").toURI)
    val modules = ujson.read(Files.readString(file, StandardCharsets.UTF_8))("paraminfo")("modules")
    def texts(value: ujson.Value): Vector[String] = value match
      case ujson.Str(s)  => Vector(s)
      case ujson.Arr(vs) => vs.toVector.flatMap(texts)
      case ujson.Obj(kv) => kv.values.toVector.flatMap(texts)
      case _             => Vector.empty
    texts(modules)

  "parse" should "read code, module links, wiki links, lists and definitions" in {
    HelpText.parse(
      "Which <var>cmprop</var>; see [[Special:ApiHelp/query+info|info]].\n* one\n* two"
    ) shouldBe
      DocText(
        Vector(
          DocBlock.Paragraph(
            Vector(
              Inline.Text("Which "),
              Inline.Code("cmprop"),
              Inline.Text("; see "),
              Inline.ModuleLink("query+info", "info"),
              Inline.Text(".")
            )
          ),
          DocBlock.Item(Vector(Inline.Text("one"))),
          DocBlock.Item(Vector(Inline.Text("two")))
        )
      )
  }
  it should "drop unknown tags and keep their text, and decode entities" in {
    HelpText.parse("<span class=\"x\">a &lt;b&gt;</span>") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("a <b>")))))
  }
  it should "read links, emphasis and definitions" in {
    HelpText.parse("[[mw:Help:X|x]] [https://example.org/a site] '''b''' ''i''") shouldBe
      DocText(
        Vector(
          DocBlock.Paragraph(
            Vector(
              Inline.Link("mw:Help:X", "x"),
              Inline.Text(" "),
              Inline.Link("https://example.org/a", "site"),
              Inline.Text(" "),
              Inline.Emphasis(Vector(Inline.Text("b"))),
              Inline.Text(" "),
              Inline.Emphasis(Vector(Inline.Text("i")))
            )
          )
        )
      )
    HelpText.parse(";<span lang=\"en\">ids</span>:Adds the ID.") shouldBe
      DocText(
        Vector(
          DocBlock.Paragraph(
            Vector(Inline.Code("ids"), Inline.Text(": Adds the ID."))
          )
        )
      )
  }
  it should "keep an unbalanced tag or an entity-escaped tag as harmless text" in {
    HelpText.parse("a <code>b") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("a b")))))
    HelpText.parse("&lt;/code&gt; x") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("</code> x")))))
  }

  "toJson" should "write the contract" in {
    ujson.write(HelpText.toJson(HelpText.parse("<var>x</var> [[Special:ApiHelp/edit|e]]"))) shouldBe
      """[{"p":[{"c":"x"},{"t":" "},{"m":"edit","l":"e"}]}]"""
  }

  "scaladoc" should "make every dangerous character inert" in {
    val s = doc("end */ @param $x `y` \\n /* z")
    s should not include "*/"
    s should not include "/*"
    s should not include "@param"
    s should not include "$x"
  }
  it should "keep decoded entities and unbalanced tags inert" in {
    val s = doc("&lt;/code&gt; &#42;/ a <code>b <var>c *</var>/ [[X|]] {{{ '' __ &#64;x")
    s should not include "*/"
    s should not include "/*"
    s should not include "@"
    s should not include "$"
  }
  it should "link a module of the set to its class" in {
    HelpText.scaladoc(
      HelpText.parse("[[Special:ApiHelp/edit|edit]]"),
      Map("edit" -> "EditParams").get
    ) shouldBe "[[EditParams]]"
    doc("[[Special:ApiHelp/edit|edit]]") shouldBe "`edit`"
  }
  it should "write links, emphasis and items" in {
    doc("[[mw:Help:A b|x]] [https://example.org/a site] [[X|y]] '''e'''\n* one") shouldBe
      "[x](https://www.mediawiki.org/wiki/Help:A_b) [site](https://example.org/a) y *e*\n\n- one"
  }

  it should "break a comment opener or terminator formed across pieces" in {
    val inputs = Vector(
      "a*[[Foo|/b]]",
      "x/[[Bar|*y]]",
      "q*[[/Sub]]",
      "[http://x$y /z]",
      "[[A|x*]][[B|/y]]",
      "'''a*'''/b",
      "<var>a*</var>/b",
      "*<var>/a</var>"
    )
    inputs.foreach { in =>
      val s = doc(in)
      withClue(in) {
        s should not include "*/"
        s should not include "/*"
      }
    }
  }
  it should "write a link that is not to http, mediawiki.org or a module as its text" in {
    HelpText.parse("[[Help:X|text]] [[Category:Y]] [[MW:Z|z]]") shouldBe
      DocText(
        Vector(
          DocBlock.Paragraph(Vector(Inline.Text("text Category:Y "), Inline.Link("mw:Z", "z")))
        )
      )
  }
  it should "decode the table of named entities and keep an unknown one" in {
    HelpText.parse("a&ndash;b &bogus; &hellip;") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("a\u2013b &bogus; \u2026")))))
  }
  it should "handle empty definitions, adjacent code, breaks and comments" in {
    HelpText.parse(";:x") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text(": x")))))
    HelpText.parse("<var>a</var><var>b</var>") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Code("ab")))))
    HelpText.parse("a<br>b<br/>c<br />d") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("a b c d")))))
    HelpText.parse("a<!-- gone -->b") shouldBe
      DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("ab")))))
  }

  it should "decode the entities of a bare local link's target" in {
    HelpText.parse("see [[A&amp;B]] and [[mw:C&amp;D]]") shouldBe DocText(
      Vector(
        DocBlock.Paragraph(
          Vector(Inline.Text("see A&B and "), Inline.Link("mw:C&D", "C&D"))
        )
      )
    )
  }

  it should "drop a comment over several lines, blank ones and list markers included" in {
    HelpText.parse("a<!-- one\n\n* two\nthree -->b\n\nc") shouldBe DocText(
      Vector(
        DocBlock.Paragraph(Vector(Inline.Text("ab"))),
        DocBlock.Paragraph(Vector(Inline.Text("c")))
      )
    )
    HelpText.parse("a <!-- never closed\n\nb").blocks should have size 2
  }

  it should "keep its reading of emphasis runs and code tags" in {
    val read = Vector(
      "''a'''b'''c''" ->
        "Paragraph(Vector(Emphasis(Vector(Text(a), Emphasis(Vector(Text(b))), Text(c)))))",
      "'''''x'''''" -> "Paragraph(Vector(Emphasis(Vector(Emphasis(Vector(Text(x)))))))",
      "''''x''y" -> "Paragraph(Vector(Text(''''x''y)))",
      "''a''''b''" -> "Paragraph(Vector(Emphasis(Vector(Text(a''''b)))))",
      "'''a''b'''''c" -> "Paragraph(Vector(Text('''a''b'''''c)))",
      "x'''''''y'''''z" ->
        "Paragraph(Vector(Text(x''), Emphasis(Vector(Emphasis(Vector(Text(y))))), Text(z)))",
      "''a'''" -> "Paragraph(Vector(Text(''a''')))",
      "<CODE>a</code >b<kbd>c</KBD>" -> "Paragraph(Vector(Code(a), Text(b), Code(c)))",
      "<code>a<code>b</code>" -> "Paragraph(Vector(Code(ab)))",
      "<tt>a</tt\n>b" -> "Paragraph(Vector(Code(a), Text(b)))",
      "<var>a</samp>b</var>" -> "Paragraph(Vector(Code(ab)))",
      "<code>a</code><code>b</code>" -> "Paragraph(Vector(Code(ab)))",
      "a<br>b<br/>c" -> "Paragraph(Vector(Text(a b c)))",
      "''<code>x</code>''" -> "Paragraph(Vector(Emphasis(Vector(Code(x)))))"
    )
    read.foreach { (wikitext, blocks) =>
      withClue(wikitext)(HelpText.parse(wikitext).blocks.mkString shouldBe blocks)
    }
  }

  /** Runs that a scan which searches to the end of the text for each closer, or copies it at each
    * piece, reads in quadratic time; each with whether it reads as one paragraph (else as nothing).
    */
  private val Pathological = Vector(
    ("unclosed comments", "<!--" * 250000, true),
    ("unclosed wiki links", "[[" * 300000, true),
    ("unclosed external links", "[https://" * 200000, true),
    ("apostrophe runs of four", "''''x" * 20000, true),
    ("apostrophe runs of six", "''''''x" * 20000, true),
    ("unclosed code tags", "<code>" * 40000, false),
    ("single apostrophes", "a'" * 200000, true),
    ("line breaks between words", "a<br>" * 200000, true)
  )

  Pathological.foreach { (name, text, paragraph) =>
    it should s"read $name in about the time of plain text of the same length" in {
      val plain = "a" * text.length
      HelpText.parse(plain): Unit
      val plainSeconds = seconds(HelpText.parse(plain))
      val started = System.nanoTime()
      val parsed = HelpText.parse(text)
      val textSeconds = (System.nanoTime() - started) / NanosPerSecond
      parsed.blocks.size shouldBe (if paragraph then 1 else 0)
      withClue(s"$name: $textSeconds s against $plainSeconds s for plain text: ") {
        textSeconds should be < PlainRatio * plainSeconds + SlackSeconds
      }
    }
  }

  "withoutComments" should "drop closed comments left to right, an unclosed one only when asked" in {
    HelpText.withoutComments("a<!-- x\ny -->b<!--c-->d", unclosedToEnd = false) shouldBe "abd"
    HelpText.withoutComments("a<!-- x -->b<!-- open", unclosedToEnd = false) shouldBe "ab<!-- open"
    HelpText.withoutComments("a<!-- x -->b<!-- open", unclosedToEnd = true) shouldBe "ab"
    HelpText.withoutComments("a<!--->b-->c", unclosedToEnd = false) shouldBe "ac"
    HelpText.withoutComments("<!--\n\n" * 3, unclosedToEnd = false) shouldBe "<!--\n\n" * 3
    HelpText.withoutComments("<!--\n\n" * 50000, unclosedToEnd = false).length shouldBe 300000
  }

  "scaladoc" should "percent-encode what a mediawiki.org link target cannot carry, keeping the link" in {
    doc("[[mw:Manual:Foo (bar)|foo]]") shouldBe
      "[foo](https://www.mediawiki.org/wiki/Manual:Foo_%28bar%29)"
    doc("[[mw:Q@$*\"`\\x|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/Q%40%24%2A%22%60%5Cx)"
    doc("[[mw:API:100%|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/API:100%25)"
    doc("[[mw:Manual:Caf\u00e9 \u0410|y]]") shouldBe
      "[y](https://www.mediawiki.org/wiki/Manual:Caf%C3%A9_%D0%90)"
    doc("[[mw:Q\ud83d\ude00|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/Q%F0%9F%98%80)"
    doc("[[mw:Foo%20bar|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/Foo%20bar)"
    doc("[[mw:Caf%c3%a9 100%|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/Caf%C3%A9_100%25)"
    doc("[[mw:A%2|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/A%252)"
    doc("[[mw:A%FF|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/A%FF)"
    doc("[[mw:A%3fb%2Fc|y]]") shouldBe "[y](https://www.mediawiki.org/wiki/A%3Fb/c)"
  }

  it should "escape a paragraph that would read as a list item, and keep a parsed item one" in {
    doc("- not a list") shouldBe "&#45; not a list"
    doc("-") shouldBe "&#45;"
    doc("-1 or more") shouldBe "-1 or more"
    doc("* an item") shouldBe "- an item"
    doc("1. not a list") shouldBe "&#49;. not a list"
    doc("12) not a list") shouldBe "&#49;2) not a list"
    doc("a. not a list") shouldBe "&#97;. not a list"
    doc("I. not a list") shouldBe "&#73;. not a list"
    doc("+ not a list") shouldBe "&#43; not a list"
    doc("1.5 or more") shouldBe "1.5 or more"
    doc("e.g. this") shouldBe "e.g. this"
    HelpText.lineStart("#") shouldBe "&#35;"
    HelpText.lineStart("######") shouldBe "&#35;#####"
    HelpText.lineStart(">quoted") shouldBe "&#62;quoted"
    HelpText.lineStart("#1") shouldBe "#1"
    HelpText.lineStart("#######") shouldBe "#######"
  }

  "ScalaText.doc" should "escape a dash that a wrapped line would start with" in {
    val long = "x" * 95
    ScalaText.doc("", s"$long - b") shouldBe s"/** $long\n  * &#45; b\n  */"
    ScalaText.doc("", s"$long -b") shouldBe s"/** $long\n  * -b\n  */"
  }

  it should "escape an ordered-list marker that a wrapped line would start with" in {
    val long = "x" * 95
    ScalaText.doc("", s"$long 1. b") shouldBe s"/** $long\n  * &#49;. b\n  */"
    ScalaText.doc("", s"$long 2) b") shouldBe s"/** $long\n  * &#50;) b\n  */"
    ScalaText.doc("", s"$long a. b") shouldBe s"/** $long\n  * &#97;. b\n  */"
    ScalaText.doc("", s"$long i. b") shouldBe s"/** $long\n  * &#105;. b\n  */"
    ScalaText.doc("", s"$long + b") shouldBe s"/** $long\n  * &#43; b\n  */"
    ScalaText.doc("", s"$long 1.5 b") shouldBe s"/** $long\n  * 1.5 b\n  */"
    ScalaText.doc("", s"$long b. c") shouldBe s"/** $long\n  * b. c\n  */"
    ScalaText.doc("", s"$long # b") shouldBe s"/** $long\n  * &#35; b\n  */"
    ScalaText.doc("", s"$long >b") shouldBe s"/** $long\n  * &#62;b\n  */"
  }

  "guard" should "break every comment terminator and opener of a whole text" in {
    HelpText.guard("a*" + "/b/" + "*c*" + "/*" + "/d") shouldBe "a*&#47;b&#47;*c*&#47;*&#47;d"
    HelpText.guard("plain text") shouldBe "plain text"
  }

  "every recorded text" should "convert without failing and stay inert" in {
    val all = recordedTexts
    all should not be empty
    all.foreach { t =>
      val s = doc(t)
      ujson.write(HelpText.toJson(HelpText.parse(t))) should not be empty
      s should not include "*/"
      s should not include "/*"
    }
  }
  it should "stay inert for every two recorded texts joined" in {
    val all = recordedTexts.distinct.take(60) ++ Vector("a*", "/b", "*", "/")
    for a <- all; b <- all do
      val s = doc(a + b)
      s should not include "*/"
      s should not include "/*"
  }

  "endingWithFullStop" should "turn a colon that ends the text into a full stop, only there" in {
    def ended(text: String) = HelpText.endingWithFullStop(HelpText.parse(text))
    ended("Which properties to get:") shouldBe HelpText.parse("Which properties to get.")
    ended("First.\n\nThen these: ") shouldBe HelpText.parse("First.\n\nThen these.")
    ended("Values: <code>a</code>, <code>b</code>") shouldBe
      HelpText.parse("Values: <code>a</code>, <code>b</code>")
    ended("No colon here.") shouldBe HelpText.parse("No colon here.")
    ended("* An item:") shouldBe HelpText.parse("* An item.")
  }
