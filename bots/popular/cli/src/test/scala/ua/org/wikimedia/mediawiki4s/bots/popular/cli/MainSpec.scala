package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.io.{ByteArrayOutputStream, IOException, OutputStream, PrintStream}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class MainSpec extends AnyFlatSpec with Matchers:

  "write" should "fail when the output does" in {
    val full = new OutputStream:
      def write(byte: Int): Unit = throw IOException("no space left")
    an[IOException] should be thrownBy Main.write(PrintStream(full), "list")
    val bytes = ByteArrayOutputStream()
    Main.write(PrintStream(bytes), "list")
    bytes.toString shouldBe "list"
  }
