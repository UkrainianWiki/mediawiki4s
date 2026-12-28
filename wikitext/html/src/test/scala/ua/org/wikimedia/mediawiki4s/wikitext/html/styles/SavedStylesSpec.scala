package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares the filter of style sheets with MediaWiki's answers. */
class SavedStylesSpec extends AnyFlatSpec with Matchers:

  "A style sheet" should "be let through as MediaWiki does it, with the same errors" in {
    val cases = StyleCase.saved
    cases.length should be > 500
    cases.flatMap(_.difference) shouldBe empty
  }
