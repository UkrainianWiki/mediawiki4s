package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class IoLinesSpec extends AnyFlatSpec with Matchers:

  "IoLines" should "give io.out a line at each line end, and the rest on close" in {
    val io = RecordingIo(terminal = false, 80)
    val lines = IoLines(io, false)
    lines.write("a\nb")
    io.outText shouldBe Vector("a")
    lines.write("c\n\nd")
    io.outText shouldBe Vector("a", "bc", "")
    lines.close()
    io.outText shouldBe Vector("a", "bc", "", "d")
  }

  it should "keep a line break inside a quoted CSV field in its line" in {
    val io = RecordingIo(terminal = false, 80)
    val lines = IoLines(io, true)
    lines.write("\"a\nb\",\"c\"\"\r\nd\"\ne\n")
    io.outText shouldBe Vector("\"a\nb\",\"c\"\"\r\nd\"", "e")
  }
