package ua.org.wikimedia.mediawiki4s.wikitext.math

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Which formulas can be read, and the error of the others. The error of every saved formula is
  * compared in [[SavedFormulasSpec]].
  */
class TexReaderSpec extends AnyFlatSpec with Matchers:

  import FormulaError.*

  private def tex(formula: String): Either[FormulaError, String] =
    TexReader.read(formula).map(_.tex)

  "A formula" should "be read with each argument in braces" in:
    tex("\\frac ab") shouldBe Right("{\\frac {a}{b}}")
    tex("x^2_i") shouldBe tex("x_i^2")
    tex("\\sqrt[3]x") shouldBe Right("{\\sqrt[{3}]{x}}")
    tex("a \\over b") shouldBe Right("{a \\over b}")
    // TeX itself refuses a second superscript.
    tex("a^b^c") shouldBe Right("a^{b}^{c}")

  it should "be read a second time with the commands of the old texvc" in:
    tex("\\R") shouldBe Right("\\mathbb {R} ")
    tex("\\and") shouldBe Right("\\land ")

  "The first unknown command" should "be named" in:
    tex("\\foo + \\bar") shouldBe Left(UnknownFunction("\\foo"))
    tex("\\frac{a}{\\nothing}") shouldBe Left(UnknownFunction("\\nothing"))

  "An environment without its end" should "be named as an unknown command" in:
    tex("\\begin{matrix} a") shouldBe Left(UnknownFunction("\\begin{matrix}"))

  "What the grammar has no rule for" should "be a syntax error" in:
    Vector("{", "}", "\\frac{a}", "\\left( x", "&", "a \\\\ b").foreach: formula =>
      withClue(formula)(tex(formula) shouldBe Left(Syntax))

  "Chemistry" should "need the attribute chem" in:
    tex("\\ce{H2O}") shouldBe Left(Other("mhchem package required."))
    withChemistry("\\ce{H+}") shouldBe Right("{\\mathrm {H} {\\vphantom {A}}^{+}}")
    withChemistry("a+b") shouldBe Right("a+b")

  it should "be read as TeX when its translation cannot be read" in:
    withChemistry("\\ce{A\\bond{x}}") shouldBe Left(Syntax)
    withChemistry("\\ce{→}") shouldBe Left(Syntax)
    withChemistry("\\ce{\\foo}") shouldBe Left(UnknownFunction("\\foo"))

  it should "have no answer where MediaWiki ends in an error of its program" in:
    withChemistry("x+\\ce{A_ж}") shouldBe Left(Chemistry)

  private def withChemistry(tex: String): Either[FormulaError, String] =
    TexReader.read(tex, TexRules(hasChemistry = true)).map(_.tex)

  "Nothing" should "be a formula" in:
    tex("") shouldBe Right("")
    tex(" \n\t") shouldBe Right("")
