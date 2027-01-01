package ua.org.wikimedia.mediawiki4s.wikitext.lua.value

import java.nio.charset.StandardCharsets.ISO_8859_1

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class NumberTextSpec extends AnyFlatSpec with Matchers:
  import NumberText.*

  "A number" should "be written as Lua 5.1 does" in {
    Vector(1.0 / 3, 1e14, 1e15, 100.0, -0.0, 0.1).map(written) shouldBe
      Vector("0.33333333333333", "1e+14", "1e+15", "100", "-0", "0.1")
    Vector(1e-5, 0.0001, 5e-324, 123456789012345.0, -12345.678).map(written) shouldBe
      Vector("1e-05", "0.0001", "4.9406564584125e-324", "1.2345678901234e+14", "-12345.678")
    Vector(Double.PositiveInfinity, Double.NegativeInfinity).map(written) shouldBe
      Vector("inf", "-inf")
  }

  it should "tell the two NaNs of C apart" in {
    written(Num.NegativeNaN) shouldBe "-nan"
    written(Num.PositiveNaN) shouldBe "nan"
  }

  private def number(text: String) = read(LuaString(text.getBytes(ISO_8859_1))).map(written)

  "A text" should "be read as strtod does" in {
    Vector("0x10", "0x1p4", " 10 ", ".5", "5.", "1e2", "-0x10", "0x.8", "1e400").map(
      number
    ) shouldBe
      Vector("16", "16", "10", "0.5", "5", "100", "-16", "0.5", "inf").map(Some(_))
    Vector("inf", "-INFINITY", "nan", "-nan", "nan(12)").map(number) shouldBe
      Vector("inf", "-inf", "nan", "-nan", "nan").map(Some(_))
  }

  it should "end at a zero byte, as a text of C" in {
    number("10\u0000 20") shouldBe Some("10")
    number("\u0000") shouldBe None
  }

  it should "be no number with anything else" in {
    Vector("", " ", ".", "0x", "1e", "1d", "1f", "- 1", "--1", "1 2", "a", "infinit", "\u00a01")
      .foreach(text => withClue(text)(number(text) shouldBe None))
  }
