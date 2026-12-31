package ua.org.wikimedia.mediawiki4s.wikitext.math

import scala.annotation.tailrec
import scala.concurrent.duration.DurationInt
import scala.concurrent.duration.DurationLong

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Formulas that are made to take a reader's time, its stack or its memory. */
class HostileFormulasSpec extends AnyFlatSpec with Matchers:

  private val Many = 100_000
  private val Longest = FormulaLimits.Default.length - "{\\displaystyle }".length

  /** What a formula comes to, which must come within ten seconds. It takes one at most on a
    * computer that does nothing else; the first tries take longer, since the JVM has not compiled
    * the code yet.
    */
  @tailrec private def within(tex: String, tries: Int = 3): Either[FormulaError, String] =
    val start = System.nanoTime
    val written = Formula.mathMl(tex, Formula.Options(isChemistry = true))
    val time = (System.nanoTime - start).nanos
    if time < 10.seconds then written
    else if tries > 1 then within(tex, tries - 1)
    else fail(s"it took $time")

  private def filled(part: String): String = part.repeat(Longest / part.length)

  "A formula over the length" should "be refused before it is read" in:
    within("x".repeat(1_000_000)) shouldBe Left(FormulaError.OverLimit("length"))
    within("{".repeat(Many)) shouldBe Left(FormulaError.OverLimit("length"))
    within("^".repeat(Many)) shouldBe Left(FormulaError.OverLimit("length"))
    val row = "a&".repeat(999) + "a\\\\"
    within("\\begin{matrix}" + row.repeat(1000) + "\\end{matrix}") shouldBe
      Left(FormulaError.OverLimit("length"))

  "Parts within parts" should "end at the limit of the depth" in:
    val openings = Vector(
      "{",
      "a^{",
      "\\frac{",
      "\\sqrt[",
      "\\left(",
      "\\begin{matrix}",
      "\\mathrm{",
      "\\displaystyle ",
      "\\sqrt",
      "\\hat",
      "\\bf ",
      "\\left(\\begin{array}{c}"
    )
    openings.foreach: opening =>
      withClue(opening)(within(filled(opening)) shouldBe Left(FormulaError.OverLimit("depth")))

  it should "be written when they are closed and not too deep" in:
    val depth = FormulaLimits.Default.depth / 4
    within("{".repeat(depth) + "x" + "}".repeat(depth)).isRight shouldBe true
    within("\\frac{".repeat(depth) + "x" + "}{y}".repeat(depth)).isRight shouldBe true

  "Many parts side by side" should "end within ten seconds" in:
    Vector(
      "^",
      "_",
      "'",
      "&",
      "\\\\",
      "}",
      "]",
      "\\",
      "a_",
      "a^b",
      "\\not",
      "\\sideset",
      "\\dots",
      "\\color{red}",
      "\\limits",
      "\\frac12",
      "\\quad",
      "x",
      "1",
      "\\foo",
      "\\hskip1em",
      "\\ ",
      "\\left)",
      "\\right)",
      "\\text{a}",
      "\\operatorname{a}",
      "3{,}",
      "{}",
      " ",
      "\u0456",
      "%"
    )
      .foreach(part => withClue(part)(within(filled(part))))

  "A large matrix" should "be written within ten seconds" in:
    val row = "a&".repeat(99) + "a\\\\"
    within("\\begin{matrix}" + row.repeat(200) + "\\end{matrix}").isRight shouldBe true

  "\\left without \\right" should "be a syntax error" in:
    within("\\left( a") shouldBe Left(FormulaError.Syntax)

  "Values of colours and lengths" should "stay text of an attribute" in:
    val quoted = within("""\color{"><b>} x""")
    quoted.fold(_ => "", identity) should not include "<b>"
    within("\\lower{" + "1".repeat(Many / 2) + "em}{x}").isRight shouldBe true
    within("\\definecolor{" + "a".repeat(Many / 2) + "}{rgb}{1,1,1}").isRight shouldBe true
