package ua.org.wikimedia.mediawiki4s.wikitext.math

import scala.io.{Codec, Source}
import scala.util.Using

/** A formula with what MediaWiki writes for it, which only `scripts/wikitext-truth.sh formulas`
  * saves (wikitext/CONTRIBUTING.md).
  */
final case class SavedFormula(
    id: String,
    tex: String,
    attributes: Map[String, String],
    mode: Formula.Mode,
    html: String,
    isOfChemistryTag: Boolean = false
):
  import Formula.*

  def isChemistry: Boolean = isOfChemistryTag || attributes.contains("chem")

  /** What is read: a `<chem>` stands for a `\ce` in a `<math>`. */
  def whole: String = if isOfChemistryTag then s"\\ce{$tex}" else tex

  def options: Options = Options(
    layout = attributes.get("display") match
      case None              => Layout.Default
      case Some("block")     => Layout.Block
      case Some("inline")    => Layout.Inline
      case Some("linebreak") => Layout.LineBreak
      case Some(_)           => Layout.AsWritten
    ,
    id = attributes.get("id"),
    isChemistry = isChemistry,
    mode = attributes.get("forcemathmode") match
      case None => mode
      // An unknown word is the default of the wiki that gave the answers, which is `native`.
      case Some("mathjax") => Mode.MathJax
      case Some(_)         => Mode.Native
  )

  def isSource: Boolean = attributes.get("forcemathmode").contains("source")

  /** What this module writes, in the form of the saved answer. */
  def ours: String =
    // Chemistry has no source.
    if isSource && !isChemistry then
      val layout = if options.layout == Layout.Block then "display" else "inline"
      val own = SavedFormula.this.options
      val inText =
        if attributes.contains("display") then own else own.copy(layout = Layout.AsWritten)
      Formula
        .tex(whole, inText)
        .fold(
          SavedFormula.notice(_, whole, inText.layout),
          SavedFormula.source(_, layout, attributes)
        )
    else
      Formula.mathMl(whole, options) match
        case Right(html) => html
        // MediaWiki ends in an error of its own and writes nothing.
        case Left(FormulaError.Chemistry) => ""
        case Left(error)                  => SavedFormula.notice(error, whole, options.layout)

object SavedFormula:

  def read(resource: String): Vector[SavedFormula] =
    Using.resource(Source.fromResource(resource)(using Codec.UTF8)): source =>
      source.getLines().map(line => of(ujson.read(line))).toVector

  def of(line: ujson.Value): SavedFormula = SavedFormula(
    id = line("id").str,
    tex = line("tex").str,
    attributes = line("attributes").obj.map((name, value) => name -> value.str).toMap,
    mode =
      if line.obj.get("mathMode").exists(_.str == "native") then Formula.Mode.Native
      else Formula.Mode.MathJax,
    html = line("html").strOpt.getOrElse(""),
    isOfChemistryTag = line.obj.get("tag").exists(_.str == "chem")
  )

  private def source(tex: String, layout: String, attributes: Map[String, String]): String =
    val classes =
      s"mwe-math-fallback-source-$layout tex" + attributes.get("class").fold("")(" " + _)
    val others = Vector("id", "style").flatMap(name => attributes.get(name).map(name -> _))
    s"""<span class="$classes" dir="ltr"""" +
      others.map((name, value) => s""" $name="$value"""").mkString +
      s">$$ ${inText(tex).replace('\n', ' ')} $$</span>"

  /** Another escaping than that of the errors: quotes and `>` stay. */
  private def inText(tex: String): String = tex.replace("&", "&amp;").replace("<", "&lt;")

  /** The error of MediaWiki in English. */
  def notice(error: FormulaError, tex: String, layout: Formula.Layout): String =
    val message = error match
      case FormulaError.Syntax                => "syntax error"
      case FormulaError.UnknownFunction(name) => s"unknown function &quot;${escaped(name)}&quot;"
      case FormulaError.Other(details)        => s"Other error: $details"
      case FormulaError.OverLimit(limit)      => s"over the limit of $limit"
      case FormulaError.Chemistry             => "chemistry"
    val shown = escaped(Formula.wrapped(tex, layout)).replace('\n', ' ')
    s"""<strong class="error texerror">Failed to parse ($message): $shown</strong>\n"""

  private def escaped(text: String): String =
    text
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#039;")

  /** The first characters that differ, with some before them, for a message of a test. */
  def difference(ours: String, saved: String): String =
    val same = ours.lazyZip(saved).takeWhile(_ == _).size
    def around(text: String): String = text.slice(same - 80, same + 160)
    s"ours  ${around(ours)}\nwiki  ${around(saved)}"
