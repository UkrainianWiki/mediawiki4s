package ua.org.wikimedia.mediawiki4s.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.collection.mutable

/** The handler's rule, driven by hand: no real signal is raised. */
class CtrlCSpec extends AnyFlatSpec with Matchers:

  private final class Recorded:
    val exits: mutable.Buffer[Int] = mutable.Buffer.empty
    val told: mutable.Buffer[String] = mutable.Buffer.empty

  private def press(
      stop: StopSignal,
      seen: Recorded,
      status: ExitStatus = ExitStatus.Interrupted
  ): Unit =
    CtrlC.handler(stop, () => seen.told += "stopping", exit => seen.exits += exit, status)()

  "The Ctrl-C handler" should "exit with 130 outside a window" in {
    val stop = StopSignal()
    val seen = Recorded()
    press(stop, seen)
    seen.exits.toVector shouldBe Vector(130)
    seen.told shouldBe empty
    stop.requested shouldBe false
  }

  it should "call onFirst on the first press inside a window" in {
    val stop = StopSignal()
    val seen = Recorded()
    stop.duringWrites {
      press(stop, seen)
      // Told before the handler returned, not when the window closes.
      seen.told.toVector shouldBe Vector("stopping")
    }
    stop.requested shouldBe true
    seen.exits shouldBe empty
  }

  it should "exit with 130 on the second press inside a window" in {
    val stop = StopSignal()
    val seen = Recorded()
    stop.duringWrites {
      press(stop, seen)
      press(stop, seen)
    }
    seen.told.toVector shouldBe Vector("stopping")
    seen.exits.toVector shouldBe Vector(130)
  }

  it should "quit with the code it was given: 143 for SIGTERM" in {
    CtrlC.TermCode shouldBe 143
    CtrlC.QuitCode shouldBe ExitStatus.Interrupted.code
    CtrlC.TermCode shouldBe ExitStatus.Terminated.code
    val stop = StopSignal()
    val seen = Recorded()
    press(stop, seen, ExitStatus.Terminated)
    stop.duringWrites {
      press(stop, seen, ExitStatus.Terminated)
      press(stop, seen, ExitStatus.Terminated)
    }
    // Outside the window it quits; inside, the first press stops as Ctrl-C does, the second quits.
    seen.exits.toVector shouldBe Vector(143, 143)
    seen.told.toVector shouldBe Vector("stopping")
  }

  it should "record on the signal the code of the first press inside a window" in {
    Vector(ExitStatus.Interrupted, ExitStatus.Terminated).foreach { status =>
      val stop = StopSignal()
      stop.duringWrites(press(stop, Recorded(), status))
      stop.stoppedWith shouldBe Some(status)
    }
  }
