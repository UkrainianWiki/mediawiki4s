package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares the sections of a page and what a skin adds to it with MediaWiki's, whose answers
  * `scripts/wikitext-truth.sh boxes` saved.
  */
class PageViewSpec extends AnyFlatSpec with Matchers:

  for
    (of, cases) <- Vector("" -> ViewCases.saved, " with parts of others" -> ViewCases.sections)
    one <- cases.pages
  do
    s"The page ${one.page.id}$of" should "have the sections, the box and the links of MediaWiki" in {
      cases
        .differences(one)
        .foreach: (what, theirs, ours) =>
          withClue(s"$what: ")(ours shouldBe theirs)
    }
