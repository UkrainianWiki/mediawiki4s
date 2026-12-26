package ua.org.wikimedia.mediawiki4s.bots.popular.review

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class VerdictSpec extends AnyFlatSpec with Matchers:

  "chosen" should "keep a flagged article that is unticked, and leave the others open" in {
    Verdict.chosen(Verdict.Flagged, false, None, true) shouldBe Verdict.Keep
    Verdict.chosen(Verdict.Out(Some("x")), false, Some("x"), true) shouldBe Verdict.Keep
    Verdict.chosen(Verdict.Open, false, None, false) shouldBe Verdict.Open
    Verdict.chosen(Verdict.Out(None), false, None, false) shouldBe Verdict.Open
    // Kept while it was flagged: other limits do not take the decision back.
    Verdict.chosen(Verdict.Keep, false, None, false) shouldBe Verdict.Keep
  }

  it should "leave a ticked article out, with a reason or without" in {
    Verdict.chosen(Verdict.Open, true, None, false) shouldBe Verdict.Out(None)
    Verdict.chosen(Verdict.Keep, true, None, true) shouldBe Verdict.Out(None)
    Verdict.chosen(Verdict.Flagged, true, Some("a bot"), true) shouldBe Verdict.Out(Some("a bot"))
    Verdict.chosen(Verdict.Out(Some("a bot")), true, None, true) shouldBe Verdict.Out(None)
  }

  it should "leave to the limits what they ticked and the person did not touch" in {
    Verdict.chosen(Verdict.Flagged, true, None, true) shouldBe Verdict.Open
  }

  it should "take no word of the table for a reason, which would be read back as another verdict" in {
    Vector("no", "Yes", "perhaps not readers").foreach { word =>
      Verdict.chosen(Verdict.Open, true, Some(word), false) shouldBe Verdict.Out(None)
    }
  }
