package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LongSetSpec extends AnyFlatSpec with Matchers:

  "A set of numbers" should "hold each number once, in the order they came, as it grows" in {
    val random = Random(1)
    val numbers = Vector.fill(50000)(random.nextLong(40000) - 1) ++ Vector(Long.MinValue, 1L << 40)
    val set = LongSet()
    numbers.count(set.add) shouldBe numbers.distinct.size
    Vector.tabulate(set.size)(set(_)) shouldBe numbers.distinct
    numbers.forall(set.contains) shouldBe true
    Vector(-2L, 40000L, Long.MaxValue).exists(set.contains) shouldBe false
  }

  it should "ask about its numbers until one is accepted" in {
    val set = LongSet()
    Vector(5L, 7L, 9L).foreach(set.add)
    set.exists(_ > 5) shouldBe true
    set.exists(_ > 9) shouldBe false
    LongSet().exists(_ => true) shouldBe false
  }

  it should "tell the place of a number" in {
    val set = LongSet()
    (0L until 100L).foreach(number => set.add(number * 3))
    set.place(27) shouldBe Some(9)
    set.place(28) shouldBe None
  }
