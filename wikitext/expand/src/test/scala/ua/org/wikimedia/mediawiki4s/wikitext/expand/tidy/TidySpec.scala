package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Soon

import Tidy.tidied

/** Compares the repair of badly nested tags with MediaWiki's own, which
  * `scripts/wikitext-truth.sh tidy` saved.
  */
class TidySpec extends AnyFlatSpec with Matchers:

  "Tidy" should "repair what crosses" in {
    tidied("<b>a<i>b</b>c</i>") shouldBe "<p><b>a<i>b</i></b><i>c</i></p>"
    tidied("<table>a<tr><td>b") shouldBe "a<table><tbody><tr><td>b</td></tr></tbody></table>"
  }

  for (group, cases) <- TidyCase.saved
      .groupBy(_.id.replaceFirst("-\\d+$", ""))
      .toVector
      .sortBy(_(0))
  do
    s"The texts $group" should "be repaired as MediaWiki does" in {
      val wrong = cases.flatMap(_.difference)
      withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong.size shouldBe 0)
    }

  private val Many = 200_000

  "A page made to be slow" should "take 200,000 open tags" in {
    Soon.within(20.seconds)(tidied("<div>" * Many)) should endWith("</div>")
  }

  for (what, html) <- Vector(
      "blocks and items" -> ("<div>" * Many + "<dd></dd>" * Many),
      "tags closed that are not open" -> ("<span>" * Many + "</cite>" * Many),
      "tables in blocks" -> ("<div>" * Many + "<table></table>" * Many),
      "blocks in formatted text" -> ("<b><div>" * (Many / 2) + "</b>" * (Many / 2)),
      "other tags between" -> ("<b><span><div>" * (Many / 4) + "</b>" * (Many / 4)),
      "formatted text of many kinds" ->
        ("<i><table>" + (1 to Many / 4).map(n => s"<b id=$n>").mkString + "</i>" * Many),
      "links in links" -> ("<a><div>" * (Many / 2)),
      "tables in tables" -> ("<table><tr><td>" * (Many / 4)),
      "text before a table" -> ("<table>" + "a<tr>" * (Many / 4)),
      "texts that begin with a line's end" -> ("<pre>\n\n" * (Many / 4)),
      "formatted text begun again and again" ->
        ((1 to Many / 8).map(n => s"<b id=$n>").mkString + "<p>x" * (Many / 8)),
      "comments" -> "<!--a-->" * (4 * Many),
      "comments that end otherwise" -> "<!--a--!>" * (4 * Many)
    )
  do it should s"take $what" in { Soon.within(20.seconds)(tidied(html).length) should be > 0 }
