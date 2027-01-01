package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

import FaultKind.*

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
    faults("a}}") shouldBe Vector(StrayEnd -> "}}")
    faults("a]]") shouldBe Vector(StrayEnd -> "]]")
    faults("{{a}}}}") shouldBe Vector(StrayEnd -> "}}")
    faults("[[a]] b]]") shouldBe Vector(StrayEnd -> "]]")
  }

  it should "be told when one of its two ends is missing" in {
    faults("{{a|b}") shouldBe Vector(UnclosedCall -> "{{")
    faults("[[a] b") shouldBe Vector(UnclosedLink -> "[[")
  }

  it should "be told when a link keeps a call open" in {
    faults("{{a|[[b}}") shouldBe Vector(UnclosedCall -> "{{", UnclosedLink -> "[[")
    faults("{{a|[[b}} c]]") shouldBe Vector(UnclosedCall -> "{{")
  }

  it should "be looked for in each part of the page by itself" in {
    faults("{{a|[[b|c=d]]}} {{a|b]]=c}}") shouldBe Vector(StrayEnd -> "]]")
    faults("{{a|b|c]]|d=e]]}}") shouldBe Vector(StrayEnd -> "]]", StrayEnd -> "]]")
    faults("{{{a|b]]}}}") shouldBe Vector(StrayEnd -> "]]")
    faults("== a]] ==\nb") shouldBe Vector(StrayEnd -> "]]")
    faults("<ref>[[a</ref> b]]") shouldBe Vector(UnclosedLink -> "[[", StrayEnd -> "]]")
  }

  it should "be told in the order of the text" in {
    faults("a]] {{b|c]]}} [[d") shouldBe
      Vector(StrayEnd -> "]]", StrayEnd -> "]]", UnclosedLink -> "[[")
  }

  it should "be sound in pairs" in {
    sound("{{a}}", "[[a]]", "{a}", "[a]", "{{{1|}}}", "-{a}-", "[[File:A.jpg|thumb|[[b]] c]]")
    sound("[https://example.org a [b]]", "[[https://example.org 1]]", "[[https://example.org a] b]")
  }

  it should "be sound in a table" in {
    sound(
      "{{a|\n{|\n| b\n|}}",
      "{{a|\n{|\n| b\n|}}}",
      "{{a|\n{|\n| b\n|}\n}}",
      "{|\n| a\n|}}",
      "{{b}}\n| a\n |}}"
    )
    faults("{|\n| a\n|}\nb}}") shouldBe Vector(StrayEnd -> "}}")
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

  it should "be told without other pieces" in {
    Wikitext.parse("{{a|[[b}}", syntax).faults.flatMap(_.related) shouldBe empty
  }
