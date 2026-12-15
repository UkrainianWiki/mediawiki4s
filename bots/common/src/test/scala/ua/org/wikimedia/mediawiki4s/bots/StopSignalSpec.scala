package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class StopSignalSpec extends AnyFlatSpec with Matchers:

  "A StopSignal" should "not be requested at first" in {
    StopSignal().requested shouldBe false
  }

  it should "be requested after requestStop()" in {
    val stop = StopSignal()
    stop.requestStop()
    stop.requested shouldBe true
  }

  it should "be in a write window only inside duringWrites, also when the body throws" in {
    val stop = StopSignal()
    stop.inWriteWindow shouldBe false
    stop.duringWrites(stop.inWriteWindow) shouldBe true
    stop.inWriteWindow shouldBe false
    an[IllegalStateException] should be thrownBy stop.duringWrites(throw IllegalStateException("x"))
    stop.inWriteWindow shouldBe false
  }

  it should "refuse a nested window" in {
    val stop = StopSignal()
    an[IllegalArgumentException] should be thrownBy stop.duringWrites(stop.duringWrites(()))
    stop.inWriteWindow shouldBe false
  }
