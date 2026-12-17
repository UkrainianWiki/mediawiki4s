package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.collection.mutable

/** The handler's rule, driven by hand: no real signal is raised. */
class CtrlCSpec extends AnyFlatSpec with Matchers:

  private final class Recorded:
    val exits: mutable.Buffer[Int] = mutable.Buffer.empty
    val told: mutable.Buffer[String] = mutable.Buffer.empty

  private def press(stop: StopSignal, seen: Recorded): Unit =
    CtrlC.handler(stop, () => seen.told += "stopping", code => seen.exits += code)()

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
