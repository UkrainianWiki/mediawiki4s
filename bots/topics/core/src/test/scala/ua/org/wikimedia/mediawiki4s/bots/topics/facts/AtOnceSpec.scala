package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class AtOnceSpec extends AnyFlatSpec with Matchers:

  "Many at once" should "come in the order of the items" in {
    AtOnce((0 until 100).toVector)(_ + 1) shouldBe (1 to 100).toVector
  }

  it should "fail with the failure itself, not with one that wraps it" in {
    val failure = IllegalStateException("made up")
    the[IllegalStateException] thrownBy
      AtOnce(Vector(1, 2))(at => if at == 2 then throw failure else at) shouldBe failure
  }

  "Two at once" should "give both, or fail with the first one's failure" in {
    AtOnce.both(1, "one") shouldBe ((1, "one"))
    val first = IllegalStateException("made up")
    the[IllegalStateException] thrownBy
      AtOnce.both(throw first, throw IllegalArgumentException("other")) shouldBe first
  }
