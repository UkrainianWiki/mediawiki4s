package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ChangeSpec extends AnyFlatSpec with Matchers:

  "A change" should "be the mean over the topics, with the interval of the means of draws" in {
    // Both topics drawn the same way in a quarter of the draws each: 0, 0.5 and 1.
    Change.of(Vector(0.0, 1.0)) shouldBe Some(Change(0.5, 0.0, 1.0))
    // Of three draws two or more are the changed topic in 26% and all three in 4%.
    Change.of(Vector(0.0, 0.0, 1.0)) shouldBe Some(Change(1.0 / 3, 0.0, 2.0 / 3))
  }

  it should "have no width when every topic changes alike, and be none without topics" in {
    Change.of(Vector(-0.25, -0.25)) shouldBe Some(Change(-0.25, -0.25, -0.25))
    Change.of(Vector.empty) shouldBe None
  }

  it should "be the same for the same changes" in {
    val changes = Vector(0.01, -0.02, 0.003, 0.0, 0.04)
    Change.of(changes) shouldBe Change.of(changes)
  }

  it should "fall only when the whole interval lies below 0" in {
    Change(-0.1, -0.2, -0.01).falls shouldBe true
    Change(-0.1, -0.2, 0.0).falls shouldBe false
  }
