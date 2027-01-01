package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

import FaultKind.*
import PairedMark.{Call, Comment, Link, Tag}

/** What is told to be broken in a page. */
class FaultsSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  /** Each fault of `text` with the text of its span. */
  private def faults(text: String): Vector[(FaultKind, String)] =
    val page = Wikitext.parse(text, syntax)
    page.faults.map(fault => fault.kind -> page.text(fault.span))

  private def sound(texts: String*): Unit = texts.foreach: text =>
    withClue(s"$text: ")(faults(text) shouldBe empty)

  behavior of "A bracket"

  it should "be told when nothing ends it" in {
    faults("{{a|b") shouldBe Vector(UnclosedCall -> "{{")
    faults("{{{a") shouldBe Vector(UnclosedCall -> "{{{")
    faults("[[a") shouldBe Vector(UnclosedLink -> "[[")
  }

  it should "be told when it ends nothing" in {
    faults("a}}") shouldBe Vector(StrayEnd(Call) -> "}}")
    faults("a]]") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("{{a}}}}") shouldBe Vector(StrayEnd(Call) -> "}}")
    faults("[[a]] b]]") shouldBe Vector(StrayEnd(Link) -> "]]")
  }

  it should "be told when one of its two ends is missing" in {
    faults("{{a|b}") shouldBe Vector(UnclosedCall -> "{{")
    faults("[[a] b") shouldBe Vector(UnclosedLink -> "[[")
    faults("[[a]b]") shouldBe Vector(UnclosedLink -> "[[")
    faults("[a]]") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("[[[a]], b]]") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("{a|b}}") shouldBe Vector(StrayEnd(Call) -> "}}")
  }

  it should "be told when a link keeps a call open" in {
    faults("{{a|[[b}}") shouldBe Vector(UnclosedCall -> "{{", UnclosedLink -> "[[")
    faults("{{a|[[b}} c]]") shouldBe Vector(UnclosedCall -> "{{")
  }

  it should "be looked for in each part of the page by itself" in {
    faults("{{a|[[b|c=d]]}} {{a|b]]=c}}") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("{{a|b|c]]|d=e]]}}") shouldBe Vector(StrayEnd(Link) -> "]]", StrayEnd(Link) -> "]]")
    faults("{{{a|b]]}}}") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("== a]] ==\nb") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("<ref>[[a</ref> b]]") shouldBe Vector(UnclosedLink -> "[[", StrayEnd(Link) -> "]]")
  }

  it should "be told where the lists of monuments have them" in {
    faults("{{Row|photo=A.jpg|100px]]}}") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("{{Row{{Row|a=b}}") shouldBe Vector(UnclosedCall -> "{{")
    faults("{{Row|a=b}}\n|gallery=\n}}") shouldBe Vector(StrayEnd(Call) -> "}}")
    // A call may hold its like, so only who knows that rows never do can tell this one.
    sound("{{Row|a=b\n{{Row|a=c}}\n}}")
  }

  it should "be told for a bracket that is meant to be alone" in {
    faults("[[a|[0, 1)]]") shouldBe Vector(UnclosedLink -> "[[")
    faults("<nowiki>[[</nowiki>1, 2]]") shouldBe Vector(StrayEnd(Link) -> "]]")
  }

  it should "be told in the order of the text" in {
    faults("a]] {{b|c]]}} [[d") shouldBe
      Vector(StrayEnd(Link) -> "]]", StrayEnd(Link) -> "]]", UnclosedLink -> "[[")
  }

  it should "be sound in pairs" in {
    sound("{{a}}", "[[a]]", "{a}", "[a]", "{{{1|}}}", "-{a}-", "[[File:A.jpg|thumb|[[b]] c]]")
    sound("[https://example.org a [b]]", "[[https://example.org 1]]", "[[https://example.org a] b]")
    sound("[[a|(0; 1]]]", "[[a|(0; 1] b]]", "[[[a]]]", "[[a] b]]", "[[a]]]", "{{a}}}", "a[b[1]]")
  }

  it should "be sound in a table" in {
    sound(
      "{{a|\n{|\n| b\n|}}",
      "{{a|\n{|\n| b\n|}}}",
      "{{a|\n{|\n| b\n|}\n}}",
      "{|\n| a\n|}}",
      "{{b}}\n| a\n |}}"
    )
    faults("{|\n| a\n|}\nb}}") shouldBe Vector(StrayEnd(Call) -> "}}")
  }

  it should "be sound around a link that is none for its name" in {
    sound("[[a<b]]", "[[a{{b}}<c]]", "[[]]", "[[a|]]")
  }

  it should "be sound in what is no wikitext, and in comments" in {
    val broken = "{{a [[b }} ]] }} c]]"
    sound(
      s"<nowiki>$broken</nowiki>",
      s"<pre>$broken</pre>",
      s"<syntaxhighlight>$broken</syntaxhighlight>",
      s"<math>$broken</math>",
      s"<!-- $broken -->",
      s"<includeonly>$broken</includeonly>",
      "[<!--a-->[b]]"
    )
  }

  it should "be one with its like behind a comment, as MediaWiki reads it" in {
    sound("[[a|b]<!-- c -->]", "[[a|b]<!-- c --><!-- d -->]", "[[a|[b]<!-- c -->]]")
    faults("a]<!-- c -->]") shouldBe Vector(StrayEnd(Link) -> "]<!-- c -->]")
    faults("[[a|b]<!-- c --> ]") shouldBe Vector(UnclosedLink -> "[[")
    faults("[[a] <!-- c -->]") shouldBe Vector(UnclosedLink -> "[[")
    faults("[[a]<!-- c --> [[b]] <!-- d -->]") shouldBe Vector(UnclosedLink -> "[[")
  }

  it should "be told of a call whose name ends a link, which MediaWiki shows as text" in {
    faults("[[a|{{b]]}}") shouldBe Vector(UnclosedCall -> "{{", StrayEnd(Call) -> "}}")
    faults("[[a|{{b]] c|d=e]]}}") shouldBe
      Vector(UnclosedCall -> "{{", StrayEnd(Link) -> "]]", StrayEnd(Call) -> "}}")
    faults("{{b]]}}") shouldBe Vector(StrayEnd(Link) -> "]]")
    faults("[[a]] {{b]]}}") shouldBe Vector(StrayEnd(Link) -> "]]")
  }

  it should "be told without other pieces" in {
    Wikitext.parse("{{a|[[b}}", syntax).faults.flatMap(_.related) shouldBe empty
  }

  behavior of "A tag or a comment"

  it should "be told when nothing ends it" in {
    faults("<ref>a") shouldBe Vector(UnclosedTag("ref") -> "<ref>")
    faults("a <REF name=x>b\n== c ==") shouldBe Vector(UnclosedTag("ref") -> "<REF name=x>")
    faults("<nowiki>a") shouldBe Vector(UnclosedTag("nowiki") -> "<nowiki>")
    faults("<!-- a") shouldBe Vector(UnclosedComment -> "<!--")
    faults("a\n <!-- b\n\nc") shouldBe Vector(UnclosedComment -> "<!--")
    faults("<ref>a<!-- b</ref>c") shouldBe Vector(UnclosedComment -> "<!--")
  }

  it should "be told when it lacks its own angle" in {
    faults("<ref name=\"a\"") shouldBe Vector(UnclosedTag("ref") -> "<ref name=\"a\"")
    faults("<ref name=\"a\" \nb") shouldBe Vector(UnclosedTag("ref") -> "<ref name=\"a\"")
    faults("<ref name=\"a\" <b>c</b>") shouldBe Vector(UnclosedTag("ref") -> "<ref name=\"a\"")
    faults("<ref name=\"a\"\nb <ref>c</ref>") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name=\"a\"")
    faults("<ref name=\"a\"/\nb <ref name=\"c\"/>") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name=\"a\"/")
    sound(
      "<ref name=\"a<b\">c</ref>",
      "<ref name='a<b'/>",
      "<gallery\nmode=\"packed\">\n</gallery>"
    )
  }

  it should "be told without what stands behind its text" in {
    faults("{{a|b=<ref name=\"c\"}}") shouldBe Vector(UnclosedTag("ref") -> "<ref name=\"c\"")
    faults("{{a|b=<ref name=\"c\"|d=1}}") shouldBe Vector(UnclosedTag("ref") -> "<ref name=\"c\"")
    faults("{{a|b=<ref name=\"c\"}} {{d|b=<ref name=\"e\"/>}}") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name=\"c\"")
    faults("<ref name={{a|b}} c <ref name=\"e\"/>") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name={{a|b}} c")
  }

  it should "be told when its content is no wikitext and it takes the end of the next" in {
    faults("{{a|b=<math>x|c=1}}\n{{d|b=<math>y</math>}}") shouldBe
      Vector(UnclosedTag("math") -> "<math>")
    faults("<Gallery>a <GALLERY mode=\"b\">c</gallery>") shouldBe
      Vector(UnclosedTag("gallery") -> "<Gallery>")
    sound("<math>a <b> <mathx> <math/></math>", "<gallery>\na.jpg|<ref>b</ref>\n</gallery>")
  }

  it should "be sound when it shows markup" in {
    sound("<nowiki>a <nowiki> b</nowiki>", "<pre><pre></pre>")
    sound("{{a|b=<nowiki><nowiki> {{c}}</nowiki>}}")
  }

  it should "be told when it ends nothing" in {
    faults("a</ref>") shouldBe Vector(StrayEnd(Tag("ref")) -> "</ref>")
    faults("<ref>a</ref>b</REF >") shouldBe Vector(StrayEnd(Tag("ref")) -> "</REF >")
    faults("a -->") shouldBe Vector(StrayEnd(Comment) -> "-->")
    faults("<!-- a --> b -->") shouldBe Vector(StrayEnd(Comment) -> "-->")
    faults("a <!-- <!-- b --> --> c") shouldBe Vector(StrayEnd(Comment) -> "-->")
    faults("a\n --> b") shouldBe Vector(StrayEnd(Comment) -> "-->")
    faults("{{a|b=c --> |d=e -->}}") shouldBe Vector(
      StrayEnd(Comment) -> "-->",
      StrayEnd(Comment) -> "-->"
    )
    faults("[[a|b -->]]") shouldBe Vector(StrayEnd(Comment) -> "-->")
  }

  it should "be told at the first of two when it takes the end of the next" in {
    faults("<ref name=\"a\">b <ref>c</ref>") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name=\"a\">")
    faults("<ref>a {{b|<ref>c}} <ref>d</ref>") shouldBe Vector(UnclosedTag("ref") -> "<ref>")
    faults("<poem><ref>a <ref>b</ref></poem>") shouldBe Vector(UnclosedTag("ref") -> "<ref>")
    faults("<ref>a <poem>b</ref>") shouldBe Vector(UnclosedTag("poem") -> "<poem>")
    val rows = "{{a|<ref name=b>c}} {{d|<ref>e</ref>}}"
    faults(s"$rows {{f|<ref name=g>h}} {{i|<ref>j}} {{k|<ref>l</ref>}}") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name=b>", UnclosedTag("ref") -> "<ref name=g>")
  }

  it should "be sound when it is whole" in {
    sound(
      "<ref name=\"a\" />",
      "<ref>a</ref>",
      "<ref>a<ref name=\"b\" /></ref>",
      "<br>",
      "a</div>",
      "<unknown>",
      "<nowiki><ref></nowiki>",
      "<nowiki></ref> --></nowiki>",
      "{{#tag:ref|a}}",
      "<math>a --> b</math>",
      "a --> b",
      "[[a]] --> [[b]], c<sub>d</sub>--> e",
      "{{a|1 --> 2}}",
      "<!-- a --> b --> c",
      "<!-- a -->",
      "a\n <!-- b --> <!-- c --> \nd",
      "<!-- <!-- a -->"
    )
  }

  it should "be sound when it only marks what other pages get" in {
    sound("<noinclude>a", "<onlyinclude>a", "a</includeonly>", "</noinclude>", "<includeonly>a")
  }

  /** The same with the texts of `related`. */
  private def related(text: String): Vector[(FaultKind, String, Vector[String])] =
    val page = Wikitext.parse(text, syntax)
    page.faults.map(fault =>
      (fault.kind, page.text(fault.span), fault.related.map(span => page.text(span)))
    )

  behavior of "A value with other calls of its template"

  private val swallowing =
    "{{Row|a=<ref name=\"x\">b}}\n{{Row|a=c}}\n{{Row|a=<ref>d</ref>}} {{Row|a=e}}"

  it should "be told at the tag that took them, and nothing else of what this tag holds" in {
    related("{{Row|a=<ref name=\"x\">b}}\n{{Row|a=<ref>c</ref>}}") shouldBe Vector(
      (UnclosedTag("ref"), "<ref name=\"x\">", Vector.empty),
      (SwallowedCalls, "<ref name=\"x\">", Vector("{{"))
    )
  }

  it should "be told with each call, a whole one and one that is cut" in {
    val second = swallowing.indexOf("{{Row", 1)
    val third = swallowing.indexOf("{{Row", second + 1)
    Wikitext.parse(swallowing, syntax).faults.last shouldBe Fault(
      SwallowedCalls,
      Span("{{Row|a=".length, "{{Row|a=<ref name=\"x\">".length),
      Vector(Span(second, second + 2), Span(third, third + 2))
    )
  }

  it should "be told when the tag lacks its angle" in {
    related("{{Row|a=<ref name=\"x\"/\n|b=1}}\n{{Row|a=<ref name=\"y\"/>}}") shouldBe Vector(
      (UnclosedTag("ref"), "<ref name=\"x\"/", Vector.empty),
      (SwallowedCalls, "<ref name=\"x\"/", Vector("{{"))
    )
  }

  it should "be told when the tag has no wikitext" in {
    Vector("math", "nowiki", "pre", "gallery").foreach: tag =>
      related(s"{{Row|a=<$tag>x|b=1}}\n{{Row|a=<$tag>y</$tag>}}") shouldBe Vector(
        (UnclosedTag(tag), s"<$tag>", Vector.empty),
        (SwallowedCalls, s"<$tag>", Vector("{{"))
      )
  }

  it should "be told when the tag stands in a call or a tag in the value" in {
    related(
      "{{Row|a={{c|t=<ref name=\"x\">b}}}}\n{{Row|a={{d|t=<ref>e</ref>}}}}"
    ) shouldBe Vector(
      (UnclosedTag("ref"), "<ref name=\"x\">", Vector.empty),
      (SwallowedCalls, "<ref name=\"x\">", Vector("{{"))
    )
    faults("{{Row|a=<poem><ref name=\"x\">{{Row}}<ref>e</ref></poem>}}").map(_(0)) should contain(
      SwallowedCalls
    )
  }

  it should "be told behind a tag that took the end of the call" in {
    val text = "{{Row|a={{c|t=<ref name=\"x\">b}}}}\n{{Row|a=<ref>d</ref>|b={{c}}}}}}"
    val page = Wikitext.parse(text, syntax)
    page.faults.filter(_.kind == SwallowedCalls).flatMap(_.related).map(_.start) shouldBe
      Vector(text.indexOf("{{Row", 1), text.indexOf("{{c}}"))
  }

  it should "be told when the end that the tag took has lost its beginning" in {
    Vector("math", "nowiki", "ref").foreach: tag =>
      related(s"{{Row|a=<$tag>x}}\n{{Row|a=y</$tag>}}").take(2) shouldBe Vector(
        (UnclosedTag(tag), s"<$tag>", Vector.empty),
        (SwallowedCalls, s"<$tag>", Vector("{{"))
      )
  }

  it should "be told when a quote is open too" in {
    related("{{Row|a=<ref name=\"x}}\n{{Row|a=<ref name=\"y\">c</ref>}}") shouldBe Vector(
      (UnclosedTag("ref"), "<ref name=\"x", Vector.empty),
      (SwallowedCalls, "<ref name=\"x", Vector("{{"))
    )
  }

  it should "be told when nothing ends the tag that has calls in itself" in {
    related("{{Row|a=<ref name=\"x\"}}\n{{Row|a=b<br>}}") shouldBe Vector(
      (UnclosedTag("ref"), "<ref name=\"x\"", Vector.empty),
      (SwallowedCalls, "<ref name=\"x\"", Vector("{{")),
      (StrayEnd(Call), "}}", Vector.empty),
      (UnclosedCall, "{{", Vector.empty)
    )
  }

  it should "be told of its own template only" in {
    faults("{{Row|a=<ref name=\"x\">b {{c}} <ref>d</ref>}}") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name=\"x\">")
    faults("{{#if:a|<ref name=\"x\">{{#if:b|c}} <ref>d</ref>}}") shouldBe
      Vector(UnclosedTag("ref") -> "<ref name=\"x\">")
  }

  it should "be sound when the tag is whole or the call stands there rightly" in {
    sound(
      "{{Row|a=<nowiki>{{Row|b=1}}</nowiki>}}",
      "{{Row|a=<ref>{{Row|b=1}}</ref>}}",
      "{{Row|a={{Row|b=1}}}}",
      // The braces of a formula end no call.
      "{{Row|a=<math>\\frac{a}{b^{c}}</math> {{Row|b=1}}}}",
      "{{Row|a={{c|<nowiki>}}</nowiki>}} {{Row|b=1}}}}"
    )
  }

  behavior of "A parameter given twice"

  it should "be told at the last one, with the earlier ones and whether the values are the same" in {
    related("{{a|b=1|b=2}}") shouldBe
      Vector((DoubledParameter("b", isSame = false), "b=2", Vector("b=1")))
    related("{{a|b|1=b}}") shouldBe
      Vector((DoubledParameter("1", isSame = true), "1=b", Vector("b")))
    related("{{a| b = 1 |c|b=1| b=1}}") shouldBe
      Vector((DoubledParameter("b", isSame = true), " b=1", Vector(" b = 1 ", "b=1")))
    related("{{a|b=1|<!--c-->b=1|b=}}") shouldBe
      Vector((DoubledParameter("b", isSame = false), "b=", Vector("b=1", "<!--c-->b=1")))
  }

  it should "be told with its mark when nothing else is there" in {
    related("{{a|1=b|}}") shouldBe Vector(
      (DoubledParameter("1", isSame = false), "|", Vector("1=b"))
    )
    related("{{a||1=b}}") shouldBe Vector(
      (DoubledParameter("1", isSame = false), "1=b", Vector("|"))
    )
  }

  it should "be told in a call at any depth" in {
    faults("{{a|<ref>{{b|c=1|c=1}}</ref>}}") shouldBe
      Vector(DoubledParameter("c", isSame = true) -> "c=1")
  }

  it should "be told in a call of a page that is known only on the wiki" in {
    Vector("{{/a|b=1|b=2}}", "{{../a|b=1|b=2}}", "{{w:a|b=1|b=2}}", "{{a#[[c]]|b=1|b=2}}").foreach:
      source =>
        withClue(source):
          faults(source) shouldBe Vector(DoubledParameter("b", isSame = false) -> "b=2")
  }

  it should "be told for each name" in {
    faults("{{a|b=1|c=1|c=2|b=1}}") shouldBe Vector(
      DoubledParameter("c", isSame = false) -> "c=2",
      DoubledParameter("b", isSame = true) -> "b=1"
    )
  }

  it should "be sound where the names differ, or only the wiki can tell" in {
    sound(
      "{{a|b=1|B=2}}",
      "{{a|b|c}}",
      "{{#switch:a|b=1|b=2}}",
      "{{a|{{{x}}}=1|{{{x}}}=2}}",
      "{{a|{{b}}=1|{{b}}=2}}",
      "{{a{{b}}|c=1|c=2}}",
      "{{/a{{b}}|c=1|c=2}}",
      "{{#a|c=1|c=2}}"
    )
  }
