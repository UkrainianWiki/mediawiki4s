package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.bots.oversight.run.{ExitCode, Options}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.collection.mutable
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.user.UserName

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

  "Main's options" should "print a usage error with its suggestion and the usage, and exit 2" in {
    val lines = mutable.Buffer.empty[String]
    val read = Main.options(Vector("--acount", "1 Example Street"), lines += _)
    read.left.map(_.code) shouldBe Left(ExitStatus.Usage.code)
    lines.head shouldBe "unknown option --acount, did you mean --account?"
    lines.tail shouldBe Seq(Options.Usage)
    lines.mkString("\n") should not include "Example Street"
  }

  it should "give the options and print nothing when they are well formed" in {
    val lines = mutable.Buffer.empty[String]
    val args = Vector("--account", "ExampleVandal", "--site", "a=http://localhost:8080/api.php")
    Main.options(args, lines += _).map(_.account) shouldBe Right(UserName("ExampleVandal"))
    lines shouldBe empty
  }
