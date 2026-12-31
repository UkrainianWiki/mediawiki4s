package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

import scala.io.{Codec, Source}
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import chem.{Chemistry, Machine}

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

  "The formulas of reference.json" should "be written as the extension expects" in:
    MathSuite.reference.size shouldBe 524
    val differing = MathSuite.reference
      .filterNot(_.isError)
      .flatMap: formula =>
        val written = ours(formula).fold(_.toString, identity)
        Option.when(written != formula.html):
          s"${formula.id}: ${formula.tex}\n${SavedFormula.difference(written, formula.html)}"
    differing.mkString("\n") shouldBe ""

  it should "end in an error where it has no answer" in:
    // MediaWiki was asked: `\intent`, `\kern`, `\ce` without chemistry, and a text of a page.
    val errors = MathSuite.reference.filter(_.isError)
    errors.size shouldBe 5
    errors.filter(ours(_).isRight).map(_.tex) shouldBe empty

  "The chemistry of Mhchemv4mml.json, once it is TeX," should "be written as in MediaWiki" in:
    // The extension has no MathML for it, so MediaWiki was asked; a hash of each answer is kept.
    val answers =
      Using.resource(Source.fromResource("formulas/mhchem-answers.tsv")(using Codec.UTF8)):
        _.getLines().map(_.split('\t').last).toVector
    MathSuite.chemistry.size shouldBe answers.size
    val differing = MathSuite.chemistry
      .map(_.tex)
      .lazyZip(answers)
      .flatMap: (tex, answer) =>
        Formula.mathMl(tex, Formula.Options(isChemistry = true)) match
          case Left(error)    => Some(s"$error: $tex")
          case Right(written) => Option.when(hash(written) != answer)(tex)
    differing shouldBe empty

  it should "be translated so" in:
    // Eight have the marks of LaTeXML in the text but not in what the file has for it.
    val translated = MathSuite.chemistry.filter: one =>
      Set("ce", "pu")(one.kind) && !one.text.contains("\\begin{math}")
    translated.size shouldBe 107
    val differing = translated.flatMap: one =>
      val machine = if one.kind == "pu" then Machine.Unit else Machine.Compound
      val ours = Chemistry.tex(one.text, machine, Budget(FormulaLimits.Default))
      Option.when(ours != Right(one.tex))(s"${one.text}\nours  $ours\ntheirs ${one.tex}")
    differing.mkString("\n") shouldBe ""

  private def hash(text: String): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)))
