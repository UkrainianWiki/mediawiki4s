package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.math.{Formula, FormulaError}

/** What a program sees of the module. */
class FormulaSpec extends AnyFlatSpec with Matchers:

  "A formula" should "be a math element" in:
    Formula.mathMl("x^2") shouldBe Right(
      "<math class=\"mwe-math-element mwe-math-element-inline\" " +
        "xmlns=\"http://www.w3.org/1998/Math/MathML\"><mrow data-mjx-texclass=\"ORD\">" +
        "<mstyle displaystyle=\"true\" scriptlevel=\"0\"><msup><mi>x</mi>" +
        "<mrow data-mjx-texclass=\"ORD\"><mn>2</mn></mrow></msup></mstyle></mrow></math>"
    )

  it should "stand on a line of its own with an id, in the mode of the wiki" in:
    val options = Formula.Options(
      layout = Formula.Layout.Block,
      id = Some("a\"b"),
      mode = Formula.Mode.Native
    )
    Formula.mathMl("x", options).fold(_.toString, _.takeWhile(_ != '>')) shouldBe
      "<math class=\"mwe-math-element mwe-math-element-block mathjax_ignore\" id=\"a&quot;b\" " +
      "display=\"block\" xmlns=\"http://www.w3.org/1998/Math/MathML\""

  it should "be TeX with all its braces" in:
    val asWritten = Formula.Options(layout = Formula.Layout.AsWritten)
    Formula.tex("\\frac ab", asWritten) shouldBe Right("{\\frac {a}{b}}")

  "An error" should "tell what MediaWiki tells" in:
    Formula.mathMl("\\foo") shouldBe Left(FormulaError.UnknownFunction("\\foo"))
    Formula.mathMl("\\frac{a}") shouldBe Left(FormulaError.Syntax)
    Formula.mathMl("\\ce{H2O}") shouldBe Left(FormulaError.Other("mhchem package required."))
    val withChemistry = Formula.Options(isChemistry = true)
    Formula.mathMl("\\ce{A_ж}", withChemistry) shouldBe Left(FormulaError.Chemistry)
    Formula.mathMl("x" * 200_000) shouldBe Left(FormulaError.OverLimit("length"))
