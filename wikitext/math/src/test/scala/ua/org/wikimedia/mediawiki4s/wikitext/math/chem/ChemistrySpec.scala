package ua.org.wikimedia.mediawiki4s.wikitext.math.chem

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.math.{Budget, FormulaLimits}

/** The TeX of chemistry alone; what MediaWiki shows for it is in `chemistry.jsonl`. */
class ChemistrySpec extends AnyFlatSpec with Matchers:

  private def compound(text: String): Either[ChemFailure, String] =
    Chemistry.tex(text, Machine.Compound, Budget(FormulaLimits.Default))

  private def unit(text: String): Either[ChemFailure, String] =
    Chemistry.tex(text, Machine.Unit, Budget(FormulaLimits.Default))

  "A formula" should "have its numbers below and its charge above" in:
    compound("H2O") shouldBe
      Right("{\\mathrm{H}{\\vphantom{A}}_{\\smash[t]{2}}\\mathrm{O}}")
    compound("SO4^2-") shouldBe
      Right("{\\mathrm{SO}{\\vphantom{A}}_{\\smash[t]{4}}{\\vphantom{A}}^{2-}}")

  "An arrow" should "be long" in:
    compound("A -> B") shouldBe
      Right("{\\mathrm{A} {}\\mathrel{\\longrightarrow}{} \\mathrm{B}}")

  "A unit" should "stand a space after its number, whose digits are in threes" in:
    unit("10000 m") shouldBe Right("{10\\mkern{2mu} 000~\\mathrm{m}}")

  "Fahrenheit before a slash" should "be Celsius, as in MediaWiki" in:
    unit("°F") shouldBe Right("{\\mathrm{{}^{\\circ}C}}")

  "Nothing and 0" should "have no braces" in:
    compound("") shouldBe Right("")
    compound("0") shouldBe Right("0")

  "What mhchem does not know" should "be told" in:
    compound("A\\bond{x}B") shouldBe Left(ChemFailure.Unreadable)
    // It finds these arrows, but the names of their letters are written wrong in MediaWiki.
    compound("A → B") shouldBe Left(ChemFailure.Unreadable)
    compound("$a}b$") shouldBe Left(ChemFailure.Unreadable)

  "A letter of several bytes after _" should "be told, for MediaWiki ends in an error" in:
    compound("A_ж") shouldBe Left(ChemFailure.Broken)

  "Limits" should "hold for the steps, the depth and the length of what is made" in:
    val limits = FormulaLimits.Default
    def made(text: String, machine: Machine, limits: FormulaLimits) =
      Chemistry.tex(text, machine, Budget(limits))
    made("H2O", Machine.Compound, limits.copy(steps = 3)) shouldBe
      Left(ChemFailure.OverLimit("steps"))
    made("\\ce{" * 80 + "}" * 80, Machine.Compound, limits) shouldBe
      Left(ChemFailure.OverLimit("depth"))
    // A fraction is written four times, also within another.
    def fractions(depth: Int): String =
      if depth == 0 then "a" else s"{${fractions(depth - 1)}}//b"
    made(fractions(12), Machine.Unit, limits) shouldBe Left(ChemFailure.OverLimit("length"))
