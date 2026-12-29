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
