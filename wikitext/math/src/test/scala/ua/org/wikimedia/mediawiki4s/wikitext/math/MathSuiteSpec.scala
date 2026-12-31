package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

import scala.io.{Codec, Source}
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The extension's own formulas, fetched once into the cache. */
class MathSuiteSpec extends AnyFlatSpec with Matchers:

  private def ours(formula: MathSuite.Case): Either[FormulaError, String] =
    val layout = formula.parameters.get("display") match
      case Some("block")  => Formula.Layout.Block
      case Some("inline") => Formula.Layout.Inline
      case _              => Formula.Layout.Default
    Formula.mathMl(
      formula.tex,
      Formula.Options(layout = layout, isChemistry = formula.isChemistry)
    )

  private val (withChemistry, others) =
    MathSuite.reference.partition(formula => ours(formula) == Left(FormulaError.Chemistry))

  "The formulas of reference.json" should "be written as the extension expects" in:
    others.size shouldBe 516
    val differing = others
      .filterNot(_.isError)
      .flatMap: formula =>
        val written = ours(formula).fold(_.toString, identity)
        Option.when(written != formula.html):
          s"${formula.id}: ${formula.tex}\n${SavedFormula.difference(written, formula.html)}"
    differing.mkString("\n") shouldBe ""

  it should "end in an error where it has no answer" in:
    // MediaWiki was asked: `\intent`, `\kern`, `\ce` without chemistry, and a text of a page.
    val errors = others.filter(_.isError)
    errors.size shouldBe 5
    errors.filter(ours(_).isRight).map(_.tex) shouldBe empty

  it should "have chemistry that is not written yet" in:
    withChemistry.forall(_.isChemistry) shouldBe true
    withChemistry.size shouldBe 8

  "The chemistry of Mhchemv4mml.json, once it is TeX," should "be written as in MediaWiki" in:
    // The extension has no MathML for it, so MediaWiki was asked; a hash of each answer is kept.
    val answers =
      Using.resource(Source.fromResource("formulas/mhchem-answers.tsv")(using Codec.UTF8)):
        _.getLines().map(_.split('\t').last).toVector
    MathSuite.translatedChemistry.size shouldBe answers.size
    val differing = MathSuite.translatedChemistry
      .lazyZip(answers)
      .flatMap: (tex, answer) =>
        Formula.mathMl(tex, Formula.Options(isChemistry = true)) match
          // A \\ce within the \\text of another, which is not translated.
          case Left(FormulaError.Chemistry) => Some("chemistry")
          case Left(error)                  => Some(s"$error: $tex")
          case Right(written)               => Option.when(hash(written) != answer)(tex)
    differing.filter(_ != "chemistry") shouldBe empty
    differing.size shouldBe 3

  private def hash(text: String): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)))
