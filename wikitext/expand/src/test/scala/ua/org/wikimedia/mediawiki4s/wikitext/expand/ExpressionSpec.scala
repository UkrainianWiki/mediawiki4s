package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.prop.TableDrivenPropertyChecks.*

class ExpressionSpec extends AnyFlatSpec with Matchers:

  private def value(text: String): Either[(String, Vector[String]), String] =
    Expression.value(text).left.map(error => (error.key, error.values))

  "A value" should "go by the order of the operators" in forAll(
    Table(
      ("expression", "value"),
      ("1+2*3", "7"),
      ("2^3^2", "64"),
      ("-2^2", "4"),
      ("1 e 3 round -4", "0"),
      ("not 0 and 1", "1"),
      ("1 = 1.0", "1"),
      ("7 mod -3", "1"),
      ("trunc 123456789012345678", "123456789012345680"),
      ("9223372036854775807", "9.2233720368548E+18"),
      ("trunc 9e18 + trunc 9e18", "1.8E+19"),
      ("", "")
    )
  )((expression, result) => value(expression) shouldBe Right(result))

  "An error" should "be told by the key of its message" in forAll(
    Table(
      ("expression", "key", "values"),
      ("1/0", "pfunc_expr_division_by_zero", Vector("/")),
      ("1+", "pfunc_expr_missing_operand", Vector("+")),
      ("1 Foo", "pfunc_expr_unrecognised_word", Vector("foo")),
      ("1 2", "pfunc_expr_unexpected_number", Vector.empty),
      ("(1", "pfunc_expr_unclosed_bracket", Vector.empty),
      ("1)", "pfunc_expr_unexpected_closing_bracket", Vector.empty),
      ("1 \ud83d\ude00", "pfunc_expr_unrecognised_punctuation", Vector("\ud83d\ude00")),
      ("acos 2", "pfunc_expr_invalid_argument", Vector("acos")),
      ("ln 0", "pfunc_expr_invalid_argument_ln", Vector("ln")),
      ("sqrt(-1)", "pfunc_expr_not_a_number", Vector("sqrt")),
      ("(" * 101 + "1", "pfunc_expr_stack_exhausted", Vector.empty)
    )
  )((expression, key, values) => value(expression) shouldBe Left((key, values)))
