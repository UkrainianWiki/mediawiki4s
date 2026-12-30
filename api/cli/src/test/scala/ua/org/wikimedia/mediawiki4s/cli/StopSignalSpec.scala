package ua.org.wikimedia.mediawiki4s.cli

import java.util.concurrent.{CountDownLatch, LinkedBlockingQueue, TimeUnit}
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

  "A press" should "stop only inside a write window" in {
    val stop = StopSignal()
    stop.stopIfWriting() shouldBe false
    stop.requested shouldBe false
    stop.duringWrites(stop.stopIfWriting()) shouldBe true
    stop.requested shouldBe true
  }

  it should "count once when presses come together" in {
    val stop = StopSignal()
    val presses = 8
    val go = CountDownLatch(1)
    val answers = LinkedBlockingQueue[Boolean]()
    stop.duringWrites {
      val threads = Vector.fill(presses)(Thread.ofVirtual().start { () =>
        go.await(30, TimeUnit.SECONDS)
        answers.put(stop.stopIfWriting())
      })
      go.countDown()
      threads.foreach(_.join())
    }
    val all = Vector.fill(presses)(answers.poll(30, TimeUnit.SECONDS))
    all.count(identity) shouldBe 1
  }

  it should "record the code of the press that stopped, and only of that one" in {
    val stop = StopSignal()
    stop.stopIfWriting(ExitStatus.Terminated) shouldBe false
    stop.stoppedWith shouldBe None
    stop.duringWrites {
      stop.stopIfWriting(ExitStatus.Terminated) shouldBe true
      stop.stopIfWriting(ExitStatus.Interrupted) shouldBe false
    }
    stop.stoppedWith shouldBe Some(ExitStatus.Terminated)
  }

  it should "record no code for a stop requested without one" in {
    val stop = StopSignal()
    stop.duringWrites(stop.stopIfWriting()) shouldBe true
    stop.stoppedWith shouldBe None
  }

  it should "record no code for a press after a stop requested without one" in {
    val stop = StopSignal()
    stop.duringWrites {
      stop.requestStop()
      stop.stopIfWriting(ExitStatus.Terminated) shouldBe false
    }
    stop.requested shouldBe true
    stop.stoppedWith shouldBe None
  }
