package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Soon

import FilterCase.Filter

/** Compares what the filter of tags lets through with MediaWiki's own, which
  * `scripts/wikitext-truth.sh filter` saved.
  */
class FilterSpec extends AnyFlatSpec with Matchers:

  for (group, cases) <- FilterCase.saved
      .groupBy(_.id.replaceFirst("-\\d+$", ""))
      .toVector
      .sortBy(_(0))
  do
    s"The texts $group" should "be filtered as MediaWiki does" in {
      val wrong = cases.flatMap(_.difference)
      withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong.size shouldBe 0)
    }

  "What stands behind a mark" should "be checked before it is let through" in {
    def filtered(text: String) =
      Filter.filtered(text, _.replace("MARK", "x\" onclick=\"a\" style=\"width:expression(b)"))
    filtered("<b title=\"MARK\">MARK</b>") shouldBe
      "<b title=\"x\" style=\"/* insecure input */\">MARK</b>"
    Filter.filtered("<b title=\"MARK\">", _.replace("MARK", "<i>'")) shouldBe
      "<b title=\"&lt;i&gt;&#039;\">"
  }

  private val Many = 300_000

  for (what, text) <- Vector(
      "tags" -> "<b>" * Many,
      "no tags" -> "<" * Many,
      "a tag that is not closed" -> ("<b " + "a=b " * Many),
      "attributes of many names" -> ("<b" + (1 to Many).map(n => s" data-$n=a").mkString + ">"),
      "comments" -> "<!-- --> " * Many,
      "comments that are not closed" -> "<!-- " * Many,
      "comments made by others" -> "<!<!---->" * Many,
      "blanks" -> (" " * Many + "<!---->") * 5,
      "styles with calls" -> ("<b style=\"" + "attr( a" * Many + "\">"),
      "styles with comments" -> ("<b style=\"" + "/*" * Many + "\">"),
      "styles with codes" -> ("<b style=\"" + "\\61 " * Many + "\">"),
      "scripts" -> ("<b itemprop=\"" + " */" * Many + "\">"),
      "codes" -> "&" * Many
    )
  do
    s"A text of many $what" should "be filtered soon" in {
      Soon.within(10.seconds)(Filter.filtered(text).length) should be > 0
    }
