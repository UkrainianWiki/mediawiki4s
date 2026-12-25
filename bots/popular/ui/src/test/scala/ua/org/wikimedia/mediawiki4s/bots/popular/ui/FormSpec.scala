package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import org.scalatest.EitherValues.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FormSpec extends AnyFlatSpec with Matchers:

  "Form.read" should "read the fields in order, with + as a space and %XX as UTF-8" in {
    Form.read("a=1&b=x+y&c=%C3%A9").value shouldBe Vector("a" -> "1", "b" -> "x y", "c" -> "é")
  }

  it should "keep a repeated name, an empty value and a name without a value" in {
    Form.read("a=1&a=&b&c=d=e").value shouldBe
      Vector("a" -> "1", "a" -> "", "b" -> "", "c" -> "d=e")
  }

  it should "decode the names too, and keep an encoded & and = in a value" in {
    Form.read("x%5B0%5D=a%26b%3Dc%2B").value shouldBe Vector("x[0]" -> "a&b=c+")
  }

  it should "read no fields from an empty body" in {
    Form.read("").value shouldBe Vector.empty[(String, String)]
  }

  it should "refuse a malformed escape" in {
    for body <- Vector("a=%E", "a=%", "a=%G1", "a=%1G", "%=1") do
      Form.read(body).left.value shouldBe "the form has a malformed % escape"
  }

  it should "refuse bytes that are not UTF-8" in {
    for body <- Vector("a=%FF", "a=%C3", "%C0%AF=1") do
      Form.read(body).left.value shouldBe "the form is not UTF-8 text"
  }

  "Form.value" should "give the first value of a field as sent" in {
    val fields = Vector("a" -> " x ", "a" -> "y")
    Form.value(fields, "a") shouldBe Some(" x ")
    Form.value(fields, "b") shouldBe None
  }
