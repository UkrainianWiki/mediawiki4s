package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class KeptSpec extends AnyFlatSpec with Matchers:

  private val now = Instant.parse("2026-01-01T00:00:00Z")

  "What is kept" should "be nothing of an answer that failed" in:
    val asked = AtomicInteger()
    val kept = Kept[Int, Int](() => now): keys =>
      if asked.incrementAndGet() == 1 then throw IllegalStateException()
      keys.map(key => key -> key).toMap
    an[IllegalStateException] should be thrownBy kept(Vector(1))
    kept(Vector(1)) shouldBe Map(1 -> 1)
    kept(Vector(1)) shouldBe Map(1 -> 1)
    asked.get shouldBe 2

  it should "be the newest when there is more than it may hold" in:
    val time = AtomicInteger()
    val kept = Kept[Int, Int](() => now.plusSeconds(time.get), most = 3)(_.map(k => k -> k).toMap)
    for key <- 1 to 5 do
      time.incrementAndGet(): Unit
      kept(Vector(key)) shouldBe Map(key -> key)
    kept.lacks((1 to 5).toVector) shouldBe Vector(1, 2)

  it should "be no heavier than it may be, but for what was asked last" in:
    val time = AtomicInteger()
    val kept =
      Kept[Int, String](() => now.plusSeconds(time.get), most = 10, weight = _.length.toLong):
        _.map(key => key -> "x" * key).toMap
    for key <- Vector(3, 4, 5) do
      time.incrementAndGet(): Unit
      kept(Vector(key)).values.map(_.length).toVector shouldBe Vector(key)
    kept.lacks(Vector(3, 4, 5)) shouldBe Vector(3)
    time.incrementAndGet(): Unit
    kept(Vector(11)).keySet shouldBe Set(11)
    kept.lacks(Vector(4, 5, 11)) shouldBe Vector(4, 5)
    // it stays until something newer needs the room
    time.incrementAndGet(): Unit
    kept(Vector(1)).keySet shouldBe Set(1)
    kept.lacks(Vector(1, 11)) shouldBe Vector(11)

  it should "be also what was told beside what was asked" in:
    val kept = Kept[Int, Int](() => now)(_ => Map(1 -> 1, 2 -> 2))
    kept(Vector(1, 3)) shouldBe Map(1 -> 1)
    kept.here(Vector(2)) shouldBe Map(2 -> 2)
    kept.lacks(Vector(1, 2, 3)) shouldBe empty
