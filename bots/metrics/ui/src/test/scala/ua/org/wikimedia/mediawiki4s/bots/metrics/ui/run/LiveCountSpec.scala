package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.LiveReports

/** What a count has so far, where no thread can be had to make its report. */
class LiveCountSpec extends AnyFlatSpec with Matchers with LiveReports:

  "A thread that cannot be started" should "never reach the count, and be tried again" in {
    val (numbers, isFull) = (AtomicInteger(), AtomicBoolean(true))
    val live = LiveCount(
      () => numbers.incrementAndGet(),
      make => if isFull.get then throw OutOfMemoryError("example") else make()
    )
    // Such an error would end the whole suite.
    try live.add(soFar(1)(report(1, _)))
    catch case error: OutOfMemoryError => fail("the error reached the count", error)
    live.report shouldBe None
    live.problem shouldBe Some("OutOfMemoryError")
    live.skipped("two")
    live.problem shouldBe Some("OutOfMemoryError")
    isFull.set(false)
    live.add(soFar(2)(report(2, _)))
    live.problem shouldBe None
    live.report.map(_.data) shouldBe Some(report(2, Set("two")))
    live.end()
    live.report shouldBe None
  }
