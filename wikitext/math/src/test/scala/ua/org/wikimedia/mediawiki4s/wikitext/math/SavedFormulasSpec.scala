package ua.org.wikimedia.mediawiki4s.wikitext.math

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Made-up formulas, each as MediaWiki writes it. */
class SavedFormulasSpec extends AnyFlatSpec with Matchers:

  private def differing(formulas: Vector[SavedFormula]): Vector[String] =
    formulas.collect:
      case formula if formula.ours != formula.html =>
        s"${formula.id}: ${formula.tex}\n${SavedFormula.difference(formula.ours, formula.html)}\n"

  "The formulas of each rule of the grammar" should "be as in MediaWiki" in:
    val formulas = SavedFormula.read("formulas/formulas.jsonl")
    formulas.size should be > 1000
    differing(formulas).mkString("\n") shouldBe ""

  "A formula with each command" should "be as in MediaWiki" in:
    val formulas = SavedFormula.read("formulas/commands.jsonl")
    formulas.size should be > 800
    differing(formulas).mkString("\n") shouldBe ""

  "Chemistry" should "be as in MediaWiki" in:
    val formulas = SavedFormula.read("formulas/chemistry.jsonl")
    formulas.size should be > 600
    differing(formulas).mkString("\n") shouldBe ""
