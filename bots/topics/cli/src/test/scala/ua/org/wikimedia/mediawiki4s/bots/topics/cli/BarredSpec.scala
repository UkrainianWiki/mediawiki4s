package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Verdict

class BarredSpec extends AnyFlatSpec with Matchers:

  private val Reason = Some("a person has looked")

  "accept" should "be barred by a refusal, whatever the reason" in {
    val refused = Verdict.Refuse("a new loop", Vector.empty)
    Barred.by(refused, Reason) shouldBe Some("the numbers refuse it: a new loop")
    Barred.by(refused, None) shouldBe Some("the numbers refuse it: a new loop")
  }

  it should "be barred by a rejection only without a reason" in {
    val rejected = Verdict.Reject("the score falls", Vector.empty, None)
    Barred.by(rejected, None) shouldBe Some(
      "the numbers reject it: the score falls. To accept it all the same, say why with --reason"
    )
    Barred.by(rejected, Reason) shouldBe None
  }

  it should "take every other verdict" in {
    val others = Vector(
      Verdict.Accept("reach rises", Vector.empty, Some("warning: Physics")),
      Verdict.LeaveOut("reach does not rise", Vector.empty, None),
      Verdict.Unjudged("no finding of the subjects changes")
    )
    others.map(Barred.by(_, None)) shouldBe others.map(_ => None)
  }
