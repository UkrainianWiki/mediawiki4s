package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ChangeSpec extends AnyFlatSpec with Matchers:

  "A change" should "be the mean over the topics, with the interval of the means of draws" in {
    // Of five draws none is a changed topic in 8% of the cases, four or more are in 9% and all
    // five in 1%.
    Change.of(Vector(0.0, 1.0, 0.0, 1.0, 0.0)) shouldBe Some(Change(0.4, Some(Interval(0.0, 0.8))))
  }

  it should "have no width when every topic changes alike, and be none without topics" in {
    Change.of(Vector.fill(8)(-0.25)) shouldBe Some(Change(-0.25, Some(Interval(-0.25, -0.25))))
    Change.of(Vector.empty) shouldBe None
  }

  it should "have no interval for fewer than five topics" in {
    Change.of(Vector(-0.25, -0.25, -0.25, -0.25)) shouldBe Some(Change(-0.25, None))
  }

  it should "have the same interval on every machine" in {
    val changes = Vector(0.01, -0.02, 0.003, 0.0, 0.04)
    // The 5% and 95% points of the means of all 3,125 ways to draw five of them.
    val interval = Change.of(changes).flatMap(_.interval).get
    interval.low shouldBe (-0.0068 +- 0.0000001)
    interval.high shouldBe (0.0206 +- 0.0000001)
  }

  it should "fall or rise only when the whole interval lies on one side of 0" in {
    def change(mean: Double, low: Double, high: Double) = Change(mean, Some(Interval(low, high)))
    (change(-0.1, -0.2, -0.01).falls, change(-0.1, -0.2, 0.0).falls) shouldBe ((true, false))
    (change(0.1, 0.01, 0.2).rises, change(0.1, 0.0, 0.2).rises) shouldBe ((true, false))
    (Change(-0.2, None).falls, Change(0.2, None).rises) shouldBe ((false, false))
  }

  it should "fall or rise only by 0.002 or more, however sure it is" in {
    def sure(by: Double) = Change(by, Some(Interval(by, by)))
    Vector(-0.0021, -0.002, -0.0019).map(sure(_).falls) shouldBe Vector(true, true, false)
    Vector(0.0021, 0.002, 0.0019).map(sure(_).rises) shouldBe Vector(true, true, false)
    // As the numbers of two rulebooks give it: a little under 0.002 as a Double.
    val computed = 0.022 - 0.02
    computed should be < 0.002
    (sure(computed).rises, sure(-computed).falls) shouldBe ((true, true))
  }

  it should "not fall or rise when an end of the interval is 0 but for a rounding" in {
    val rounded = 0.1 + 0.2 - 0.3
    rounded should be > 0.0
    Change(-0.1, Some(Interval(-0.2, -rounded))).falls shouldBe false
    Change(0.1, Some(Interval(rounded, 0.2))).rises shouldBe false
  }
