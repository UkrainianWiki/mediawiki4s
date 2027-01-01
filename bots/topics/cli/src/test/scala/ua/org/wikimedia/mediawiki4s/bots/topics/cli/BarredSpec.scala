package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Verdict

class BarredSpec extends AnyFlatSpec with Matchers:

  private val Reason = Some("a person has looked")

  "accept" should "be barred by a refusal, whatever the reason" in {
    val refused = Verdict.Refuse("a new loop", Vector.empty)
    Barred.by(refused, None, 0, None, Reason) shouldBe
      Some("the numbers refuse it: a new loop. No reason changes that, and yours is not taken")
    Barred.by(refused, None, 0, None, None) shouldBe Some("the numbers refuse it: a new loop")
  }

  it should "be barred by a rejection only without a reason" in {
    val rejected = Verdict.Reject("the score falls", Vector.empty, None)
    Barred.by(rejected, None, 0, None, None) shouldBe Some(
      "the numbers reject it: the score falls. To accept it all the same, say why with --reason"
    )
    Barred.by(rejected, None, 0, None, Reason) shouldBe None
  }

  it should "be barred by no gain only without a reason" in {
    val idle = Verdict.LeaveOut("reach does not rise", Vector.empty, None)
    Barred.by(idle, None, 0, None, None) shouldBe Some(
      "the numbers would leave it out: reach does not rise. To accept it all the same, say why " +
        "with --reason"
    )
    Barred.by(idle, None, 0, None, Reason) shouldBe None
  }

  it should "be barred by what it replaces only without a reason" in {
    val good = Verdict.Accept("reach rises", Vector.empty, None)
    Barred.by(good, None, 0, Some("lock Light"), None) shouldBe
      Some("it replaces lock Light. To accept it all the same, say why with --reason")
    Barred.by(good, None, 0, Some("lock Light"), Reason) shouldBe None
    val idle = Verdict.LeaveOut("no gain", Vector.empty, None)
    Barred.by(idle, None, 0, Some("lock Light"), None).get should startWith(
      "the numbers would leave it out: no gain; and it replaces lock Light. To accept"
    )
  }

  it should "be barred by statements that are not fetched, whatever the numbers say" in {
    val good = Verdict.Accept("reach rises", Vector.empty, None)
    val unknown = Some("nothing is known of it")
    Barred.by(good, unknown, 0, None, None) shouldBe
      Some("nothing is known of it. To accept it all the same, say why with --reason")
    Barred.by(good, unknown, 0, None, Reason) shouldBe None
    val refused = Verdict.Refuse("a new loop", Vector.empty)
    Barred.by(refused, unknown, 0, None, None) shouldBe Some("the numbers refuse it: a new loop")
  }

  it should "be barred by articles that nobody judges only without a reason" in {
    val good = Verdict.Accept("reach rises", Vector.empty, None)
    Barred.by(good, None, 1234, None, None) shouldBe Some(
      "1,234 of the articles that come or go are behind links to discuss, so the numbers do not " +
        "judge them. To accept it all the same, say why with --reason"
    )
    Barred.by(good, None, 1234, None, Reason) shouldBe None
  }

  it should "take every other verdict" in {
    val others = Vector(
      Verdict.Accept("reach rises", Vector.empty, Some("warning: Physics")),
      Verdict.Unjudged("no finding of the subjects changes"),
      Verdict.ToDiscuss
    )
    others.map(Barred.by(_, None, 0, None, None)) shouldBe others.map(_ => None)
  }
