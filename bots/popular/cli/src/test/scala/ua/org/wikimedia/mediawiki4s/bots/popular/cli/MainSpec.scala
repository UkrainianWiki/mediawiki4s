package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.io.{ByteArrayOutputStream, IOException, OutputStream, PrintStream}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.prop.TableDrivenPropertyChecks
import ua.org.wikimedia.mediawiki4s.bots.popular.Outcome
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus

class MainSpec extends AnyFlatSpec with Matchers with TableDrivenPropertyChecks:

  "write" should "fail when the output does" in {
    val full = new OutputStream:
      def write(byte: Int): Unit = throw IOException("no space left")
    an[IOException] should be thrownBy Main.write(PrintStream(full), "list")
    val bytes = ByteArrayOutputStream()
    Main.write(PrintStream(bytes), "list")
    bytes.toString shouldBe "list"
  }

  "status" should "give each outcome its exit status, telling only why a table is unreadable" in {
    val outcomes = Table(
      ("outcome", "status", "told"),
      (Outcome.Done, ExitStatus.Ok, Vector.empty[String]),
      (
        Outcome.Unreadable("t.tsv: the review table cannot be read"),
        ExitStatus.Usage,
        Vector("t.tsv: the review table cannot be read")
      ),
      // The engine has told the conflicts and how short the list is as it ran.
      (Outcome.Conflicts(Vector("One")), ExitStatus.Usage, Vector.empty[String]),
      (Outcome.Short(2), ExitStatus.Failed, Vector.empty[String]),
      (Outcome.Incomplete, ExitStatus.Failed, Vector.empty[String])
    )
    forAll(outcomes) { (outcome, status, told) =>
      val lines = Vector.newBuilder[String]
      Main.status(outcome, line => (lines += line): Unit) shouldBe status
      lines.result() shouldBe told
    }
  }
