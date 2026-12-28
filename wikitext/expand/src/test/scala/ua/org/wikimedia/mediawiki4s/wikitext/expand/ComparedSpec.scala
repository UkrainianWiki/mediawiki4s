package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What the comparison with MediaWiki lets pass. */
class ComparedSpec extends AnyFlatSpec with Matchers:

  private val Mark = "\u007f'\"`UNIQ--ref-00000000-QINU`\"'\u007f"

  private def isSame(ours: String): Boolean =
    val answer = Answer(Answers.saved.pages.head.page, s"<nowiki>$Mark</nowiki>", None, None)
    Compared(answer, Expanding.expand(ours), identity).difference.isEmpty

  "A tag that MediaWiki leaves as a mark" should "stand for one tag" in {
    for tag <- Vector("<ref/>", "<ref name=a />", "<ref>a</ref>", "<ref a=b>a<b/>c</ref>") do
      withClue(tag)(isSame(s"<nowiki>$tag</nowiki>") shouldBe true)
    for text <- Vector("<ref/>EXTRA<b/>", "<ref>a</ref>EXTRA<ref>b</ref>", "<ref/>EXTRA", "") do
      withClue(text)(isSame(s"<nowiki>$text</nowiki>") shouldBe false)
  }
