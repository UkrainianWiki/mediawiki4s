package ua.org.wikimedia.mediawiki4s.bots.oversight

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.collection.mutable

/** The console's edge: whatever leaves the run is printed masked, never by the JVM's handler. */
class MainSpec extends AnyFlatSpec with Matchers:

  "Main's edge" should "print a fatal error as its class only and exit 1" in {
    val lines = mutable.Buffer.empty[String]
    val code = Main.guarded(throw StackOverflowError("1 Example Street"), lines += _)
    code shouldBe ExitCode.SomethingLeft
    lines.toVector shouldBe Vector("stopped: StackOverflowError")
  }

  it should "print any other error that leaves the run the same way" in {
    val lines = mutable.Buffer.empty[String]
    val code = Main.guarded(throw IllegalStateException("1 Example Street"), lines += _)
    code shouldBe ExitCode.SomethingLeft
    lines.toVector shouldBe Vector("stopped: IllegalStateException")
  }

  it should "pass a run's own exit code through and print nothing" in {
    val lines = mutable.Buffer.empty[String]
    Main.guarded(ExitCode.Usage, lines += _) shouldBe ExitCode.Usage
    lines shouldBe empty
  }
