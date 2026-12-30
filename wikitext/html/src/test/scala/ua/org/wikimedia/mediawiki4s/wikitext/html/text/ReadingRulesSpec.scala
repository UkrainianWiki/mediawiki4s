package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import scala.annotation.tailrec

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainTree
import ua.org.wikimedia.mediawiki4s.wikitext.html.{HtmlCases, RandomPages}

/** What holds for the text of every page by [[TextRules.Reading]]. */
class ReadingRulesSpec extends AnyFlatSpec with Matchers:

  private val Seed = 20261230L

  private def random: Iterator[(String, String)] =
    val saved = HtmlCases.saved
    val pictures = HtmlCases.pictures
    RandomPages
      .pages(Seed, 1_000)
      .iterator
      .map(page => page.text -> saved.ours(page, false).html) ++
      RandomPages
        .pictures(Seed, 500)
        .iterator
        .map(page => page.text -> pictures.ours(page, false).html) ++
      RandomPages
        .footnotes(Seed, 500)
        .iterator
        .map(page => page.text -> saved.ours(page, false).html)

  private def saved: Iterator[(String, String)] =
    Iterator(HtmlCases.saved, HtmlCases.pictures, HtmlCases.footnotes, HtmlCases.extracts)
      .flatMap(_.pages)
      .map(one => one.page.text -> one.html)

  private val rules = Vector(
    TextRules.Reading,
    TextRules.Reading.withTables.withCaptions
  )

  /** The marks that this form writes and the page has not: of items and of quotations. */
  private val Marks = "-.\"()0123456789".toSet

  /** What `written` has beside `shown`, or `None` where it does not have all of that in order. */
  private def added(shown: String, written: String): Option[Set[Char]] =
    @tailrec def from(at: Int, in: Int, more: Set[Char]): Option[Set[Char]] =
      if in == written.length then Option.when(at == shown.length)(more)
      else if at < shown.length && shown(at) == written(in) then from(at + 1, in + 1, more)
      else from(at, in + 1, more + written(in))
    from(0, 0, Set.empty)

  /** Raised digits and signs as the page has them. */
  private def lowered(text: String): String =
    text.map: one =>
      "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻−".indexOf(one) match
        case -1 => one
        case at => "0123456789+--".charAt(at)

  private def isBlank(one: Char) = one.isWhitespace || one == '\u00a0'

  private def check(pages: Iterator[(String, String)]): Unit =
    for
      (page, html) <- pages
      one <- rules
    do
      val tree = PlainTree.of(html)
      val read = TextWriter.written(tree, one)
      withClue(s"$page\n--- HTML\n$html\n--- text\n${read.text}\n"):
        // The same choice of what is read, in the order of the HTML.
        val source = SourceForm(HeadingForm.Plain)
        PlainTree.read(tree, Selection(one, source))
        val form = ReadingForm(HeadingForm.Plain)
        PlainTree.read(tree, Selection(one, form))
        val shown = lowered(source.result.text).filterNot(isBlank)
        added(shown, lowered(form.whole.text).filterNot(isBlank)).map(_ -- Marks) shouldBe Some(
          Set.empty
        )
        read.text should not include "\n\n\n"
        read.text should not startWith "\n"
        read.text.lastOption.exists(isBlank) shouldBe false
        read.text.linesIterator.exists(_.lastOption.exists(isBlank)) shouldBe false
        val parts = read.introduction +: read.sections.flatMap: section =>
          Vector(HeadingForm.Wiki.written(section.level, section.heading), section.text)
        parts.mkString.filterNot(isBlank) shouldBe read.text.filterNot(isBlank)

  "The text of a random page" should "have its words in order, and nothing else" in check(random)

  "The text of a saved page" should "have its words in order, and nothing else" in check(saved)

  it should "have every word that TextExtracts gives, but those of boxes and what is hidden" in {
    val fewer = TextRules.Extract.without(NotText.selectors :+ ".mw-broken-media"*)
    for (page, html) <- saved do
      val tree = PlainTree.of(html)
      val source = SourceForm(HeadingForm.Plain)
      PlainTree.read(tree, Selection(TextRules.Reading, source))
      val extract = TextWriter.written(tree, fewer.headings(HeadingForm.Plain)).text
      if !html.contains("display:none") && !html.contains("visibility:hidden") then
        withClue(page):
          added(
            extract.filterNot(isBlank),
            source.result.text.filterNot(isBlank)
          ) should not be empty
  }
