package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.Quotes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Soon
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.FilterCase

/** Compares each step of the renderer with MediaWiki's own, whose answers
  * `scripts/wikitext-truth.sh passes` saved.
  */
class PassSpec extends AnyFlatSpec with Matchers:

  for (pass, cases) <- PassCase.saved.groupBy(_.pass).toVector.sortBy(_(0)) do
    s"The step $pass" should "give what MediaWiki's gives" in {
      val wrong = cases.flatMap(_.difference)
      withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong.size shouldBe 0)
    }

  "A line of a style" should "be known by its end, whatever letters it has" in {
    Blocks.read("<style>\u0130</STYLE>") shouldBe "<style>\u0130</STYLE>"
    Blocks.read("<style>\u0130</style>x") shouldBe "<p><style>\u0130</style>x\n</p>"
  }

  private val Many = 200_000
  private val tables = TableMarkup(FilterCase.Filter.attributes, identity)

  for (what, step) <- Vector[(String, () => String)](
      "tables in tables" -> (() => tables.read("{|\n|\n" * Many)),
      "cells" -> (() => tables.read("{|\n" + "| a || b\n" * Many)),
      "cells in a line" -> (() => tables.read("{|\n|" + "||" * Many)),
      "headed cells in tags" -> (() => tables.read("{|\n!" + "<a!!" * Many)),
      "apostrophes" -> (() => Quotes.html("''a'''b" * Many)),
      "apostrophes in a row" -> (() => Quotes.html("'" * Many)),
      "equals signs" -> (() => Headings.read("=" * Many + "a")),
      "headings" -> (() => Headings.read("== a ==\n" * Many)),
      "empty lines after a heading" -> (() => Headings.read("== a ==" + "\n" * Many + "a")),
      "marks of a list" -> (() => Blocks.read((":" * Many + "\n") * 3 + "*" * Many)),
      "terms of a list" -> (() => Blocks.read((";" * 1000 + "a<b\n") * 100)),
      "terms with links" -> (() => Blocks.read(";" + "<a href=\"b:c\">" * Many)),
      "terms before a long text" -> (() => Blocks.read(";" * Many + "a" * Many)),
      "terms with texts" -> (() => Blocks.read(";" * Many + "a:" * Many)),
      "terms with variants" -> (() => Blocks.read(";" + "-{" * Many * 2)),
      "terms with variants that end" -> (() => Blocks.read(";" + "-{" * Many + "}-" * Many + ":a")),
      "links in a line" -> (() => Blocks.read("<link a>" * Many + "a")),
      "styles in a line" -> (() => Blocks.read("<style></style>" * Many + "a")),
      "empty lines" -> (() => Blocks.read("\n" * Many)),
      "quotations" -> (() => Blocks.read("<blockquote>" * Many))
    )
  do
    s"A page of many $what" should "be read soon" in {
      Soon.within(10.seconds)(step().length) should be > 0
    }
