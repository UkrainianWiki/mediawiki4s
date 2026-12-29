package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.immutable.VectorMap

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import PhpJson.*
import PhpJson.Fault.*

/** What PHP 8.3 answers, most of it seen in the ids of maps that MediaWiki gave. */
class PhpJsonSpec extends AnyFlatSpec with Matchers:

  private def again(text: String): Either[Fault, String] = read(text).map(write)

  "A number" should "be written as PHP writes it" in:
    val numbers = Vector(
      "1.0" -> "1",
      "2.50" -> "2.5",
      "1e2" -> "100",
      "1E2" -> "100",
      "-0" -> "0",
      "-0.0" -> "-0",
      "1e-7" -> "1.0e-7",
      "1e15" -> "1000000000000000",
      "1e17" -> "1.0e+17",
      "30.523333333333333" -> "30.523333333333333",
      "0.30000000000000004" -> "0.30000000000000004",
      "12345678901234567" -> "12345678901234567",
      "9223372036854775807" -> "9223372036854775807",
      "9223372036854775808" -> "9.223372036854776e+18"
    )
    numbers.map((text, _) => again(text)) shouldBe numbers.map((_, written) => Right(written))

  it should "have no text when it has no end" in:
    again("[1e400,2]") shouldBe Right("")

  it should "be a whole one or a real one" in:
    read("[1,1.0]") shouldBe Right(Items(Vector(Whole(1), Real(1))))

  it should "not be read when JSON has no such form" in:
    Vector("01", "+1", ".5", "1.", "1e", "0x1", "-", "NaN").map(read).toSet shouldBe
      Set(Left(Syntax))

  "A string" should "keep a slash and any letter, and codes only where PHP writes them" in:
    val strings = Vector(
      "\"\\u0404\\/\"" -> "\"Є/\"",
      "\"\\u2028\\u2029\"" -> "\"\\u2028\\u2029\"",
      "\"\u2028\"" -> "\"\\u2028\"",
      "\"\\u007f\\u0080\"" -> "\"\u007f\u0080\"",
      "\"\\u0001\\b\\f\\n\\r\\t\"" -> "\"\\u0001\\b\\f\\n\\r\\t\"",
      "\"\\\"\\\\\"" -> "\"\\\"\\\\\"",
      "\"\\ud83d\\ude00\"" -> "\"\ud83d\ude00\"",
      "\"<>&'\"" -> "\"<>&'\"",
      "\"\\u0000\"" -> "\"\\u0000\""
    )
    strings.map((text, _) => again(text)) shouldBe strings.map((_, written) => Right(written))

  it should "not be half a character" in:
    Vector("\"\\ud83d\"", "\"\\ude00\"", "\"\\ud83d\\u0041\"").map(read).toSet shouldBe
      Set(Left(Utf16))

  it should "hold no control character as it is" in:
    read("\"a\tb\"") shouldBe Left(Control)

  "An object" should "keep the first place and the last value of a key" in:
    read("""{"a":1,"b":2,"a":3}""") shouldBe
      Right(Record(VectorMap("a" -> Whole(3), "b" -> Whole(2))))

  it should "stay an object when it is empty or has numbers as keys" in:
    val texts = Vector("{}", "[]", """{"":1}""", """{"0":1,"1":2}""", """[{},[]]""")
    texts.map(again) shouldBe texts.map(Right(_))

  it should "have no key that begins with a zero character" in:
    read("""{"\u0000a":1}""") shouldBe Left(PropertyName)
    read("""{"a\u0000":1}""").isRight shouldBe true

  "Blanks and words" should "be read as JSON has them" in:
    again(" \t\r\n[ null , true,false ] ") shouldBe Right("[null,true,false]")
    Vector("", " ", "nul", "[1 2]", "{1:2}", "{\"a\" 1}", "[1]x", "\u00a0[]")
      .map(read)
      .toSet shouldBe
      Set(Left(Syntax))
    Vector("[1}", "{\"a\":1]").map(read).toSet shouldBe Set(Left(Mismatch))

  "Depth" should "be that of PHP" in:
    val most = 511
    def nested(depth: Int) = "[" * depth + "]" * depth
    again(nested(most)) shouldBe Right(nested(most))
    read(nested(most + 1)) shouldBe Left(Depth)
    read("[" * 100_000) shouldBe Left(Depth)
    read("{\"a\":" * 100_000) shouldBe Left(Depth)

  "A last comma" should "be left out where a line ends after it" in:
    val fixed = Vector("[1,]", "[1,\n]", "[1,\n\n ]\n", "[\n{\"a\":1,}\n]", "[1, ] // x")
    fixed.take(4).map(readFixing(_).isRight).toSet shouldBe Set(true)
    readFixing("[1,]").map(write) shouldBe Right("[1]")

  it should "stay a fault elsewhere" in:
    Vector("[1,],", "[1,,]", "[[1,],\"a\"]").map(readFixing).toSet shouldBe Set(Left(Syntax))
    readFixing("[1,\n],[") shouldBe Left(Syntax)

  it should "stay in a string" in:
    readFixing("""["a, ]"]""") shouldBe Right(Items(Vector(Text("a, ]"))))

  "A comment" should "be left out but in a string" in:
    val texts = Vector(
      "[1] // x" -> "[1] ",
      "/* a\n*/[1]/* b" -> "[1]",
      "[//x\n1]" -> "[1]",
      "\"http://example.org/*x*/\"" -> "\"http://example.org/*x*/\"",
      "\"\\\"//\"" -> "\"\\\"//\"",
      "[1/2]" -> "[1/2]",
      "/*/ 1 */2" -> " 1 */2",
      "// a */ b\n1" -> "1"
    )
    texts.map((text, _) => withoutComments(text)) shouldBe texts.map((_, left) => left)

  it should "be found as MediaWiki does after a string that ends with a backslash" in:
    withoutComments("\"\\\\\"/*a*/") shouldBe "\"\\\\\"/*a*/"

  it should "take time only by the length of a text" in:
    val many = "/" * 1_000_000 + "\n" + "/**/" * 200_000 + "\"" + "/*" * 200_000
    withoutComments(many) shouldBe "\"" + "/*" * 200_000
