package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.concurrent.TimeLimits
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.SpanSugar.*

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Limits, PageSource, Problem}

class PoemSpec extends AnyFlatSpec with Matchers with TimeLimits:

  "The lines of a poem" should "end at a newline alone" in {
    Poem.lines("a\r:b\u0085:c\u2028:d", "|") shouldBe "a\r:b\u0085:c\u2028:d"
  }

  it should "have a break but at the ends and after a rule" in {
    Poem.lines("\na\n----\nb\n\n", "|") shouldBe "a|\n----\nb|\n"
  }

  it should "stand as far in as they have colons" in {
    Poem.lines("::a", "|") shouldBe
      "<span class=\"mw-poem-indented\" style=\"display: inline-block; " +
      "margin-inline-start: 2em;\">a</span>"
  }

  it should "be no longer than is told before" in {
    val texts =
      Vector("", "\n", "\n:a\n::b\n", ":::", "  a\n b", "a\n----\nb", "::".repeat(20) + "a\n\n")
    for text <- texts do
      val length = Poem.lines(text, "<br />").length.toLong
      Poem.mostLength(text, "<br />") should (be >= length and be <= length + 20 + 2 * text.length)
  }

  it should "be read in linear time" in {
    for one <- Vector("\n", ":", " ", ":a\n", "----\n") do
      failAfter(5.seconds)(Poem.lines(one * 100_000, "|").length should be > 0)
  }

  "A poem" should "be held once in the room of its page" in {
    val wiki = HtmlCases.saved.wiki
    val rules = PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
    val limits = Limits.Default.copy(includeBytes = 50)
    def problems(letters: Int): Vector[Problem.Kind] =
      val text = s"<poem>${"a" * letters}</poem>"
      HtmlRenderer(wiki.site, rules, PageSource.of(Map.empty), limits)
        .render(PageTitle("Приклад"), text, wiki.at)
        .problems
        .map(_.kind)
    problems(letters = 1_000) shouldBe empty
    problems(letters = 1_001) shouldBe Vector(Problem.Kind.OverLimit("includeBytes"))
  }
