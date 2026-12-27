package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.prop.TableDrivenPropertyChecks.*

/** The results are those of PHP 8.3. */
class PhpNumberSpec extends AnyFlatSpec with Matchers:

  "text" should "have 14 digits at most" in forAll(
    Table(
      ("number", "text"),
      (0.1 + 0.2, "0.3"),
      (1e14, "1.0E+14"),
      (99999999999999.0, "99999999999999"),
      (123456789012345678.0, "1.2345678901235E+17"),
      (0.0001, "0.0001"),
      (0.00001234, "1.234E-5"),
      (-0.0, "-0"),
      (Double.NegativeInfinity, "-INF"),
      (Double.NaN, "NAN")
    )
  )((number, text) => PhpNumber.text(number) shouldBe text)

  "rounded" should "round away from zero, and what is nearly a half too" in forAll(
    Table(
      ("number", "digits", "rounded"),
      (1.005, 2, 1.01),
      (-2.5, 0, -3.0),
      (1.955, 2, 1.96),
      (1234.0, -2, 1200.0),
      (5.0, -400, 0.0),
      (1.0, 400, 1.0)
    )
  )((number, digits, rounded) => PhpNumber.rounded(number, digits) shouldBe rounded)

  "looselyEqual" should "compare numbers as numbers and all else as texts" in forAll(
    Table(
      ("one", "other", "equal"),
      ("01", "1.0", true),
      ("1e3", " 1000 ", true),
      ("a", "A", false),
      ("", "0", false),
      ("0x1", "1", false),
      ("1e1000", "1e1001", false),
      ("12345678901234567890", "12345678901234567891", false),
      ("9007199254740993", "9007199254740992", false),
      ("9007199254740993", "9007199254740992.0", true)
    )
  )((one, other, equal) => PhpNumber.looselyEqual(one, other) shouldBe equal)

  "whole" should "read what a text begins with" in forAll(
    Table(
      ("text", "number"),
      ("", 0L),
      (" 12x", 12L),
      ("-1.9", -1L),
      ("1e3", 1000L),
      ("99999999999999999999", Long.MaxValue),
      ("x1", 0L)
    )
  )((text, number) => PhpNumber.whole(text) shouldBe number)
