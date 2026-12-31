package ua.org.wikimedia.mediawiki4s.wikitext.math

/** A formula in TeX, as `<math>` has it, written as the MathML that MediaWiki 1.47 writes, without
  * a wiki and without a network.
  */
object Formula:

  /** @param layout
    *   how the formula stands in the text: the attribute `display` of `<math>`
    * @param id
    *   the attribute `id` of the `<math>`
    * @param isChemistry
    *   whether the commands of mhchem may stand in the formula: the attribute `chem`
    * @param mode
    *   which mode of the extension Math the wiki has
    */
  final case class Options(
      layout: Layout = Layout.Default,
      id: Option[String] = None,
      isChemistry: Boolean = false,
      mode: Mode = Mode.MathJax
  )

  enum Layout:
    /** In the text, with the limits of sums above and below them. */
    case Default

    /** On a line of its own: `display="block"`. */
    case Block

    /** In the text, low: `display="inline"`. */
    case Inline

    /** `display="linebreak"`, which MediaWiki 1.47 cannot read. */
    case LineBreak

    /** In the style that the TeX has itself: another value of `display`. */
    case AsWritten

  /** The mode of the extension Math, which differs in a class of the `<math>`. */
  enum Mode:
    /** That of Wikimedia's wikis, where MathJax may draw the formula anew. */
    case MathJax

    /** That of a MediaWiki that nobody has set otherwise: the browser draws the formula. */
    case Native

  /** The formula as a `<math>` element. */
  def mathMl(tex: String, options: Options = Options()): Either[FormulaError, String] =
    mathMl(tex, options, FormulaLimits.Default)

  /** One of the formulas of `page`. */
  private[wikitext] def mathMl(
      tex: String,
      options: Options,
      page: StepsOfPage
  ): Either[FormulaError, String] =
    written(tex, options, FormulaLimits.Default, page)

  private[math] def mathMl(
      tex: String,
      options: Options,
      limits: FormulaLimits
  ): Either[FormulaError, String] =
    written(tex, options, limits, StepsOfPage())

  private def written(
      tex: String,
      options: Options,
      limits: FormulaLimits,
      page: StepsOfPage
  ): Either[FormulaError, String] =
    for
      tree <- TexReader.read(
        wrapped(tex, options.layout),
        TexRules(options.isChemistry, limits),
        page
      )
      html <- TexWriter
        .write(tree)
        .html(limits.output)
        .toRight(FormulaError.OverLimit("output"))
    yield s"${start(options)}$html</math>"

  private def start(options: Options): String =
    // Another escaping than that of the elements inside, since other code of MediaWiki writes it.
    val id = options.id.filter(_.nonEmpty).fold("")(id => s" id=\"${attribute(id)}\"")
    val display = if options.layout == Layout.Block then " display=\"block\"" else ""
    s"<math class=\"${classOf(options)}\"$id$display xmlns=\"http://www.w3.org/1998/Math/MathML\">"

  private def attribute(value: String): String =
    value.flatMap(char => InAttribute.getOrElse(char, char.toString))

  private val InAttribute = Map(
    '&' -> "&amp;",
    '<' -> "&lt;",
    '>' -> "&gt;",
    '"' -> "&quot;",
    '\'' -> "&#039;",
    '\n' -> "&#10;",
    '\r' -> "&#13;",
    '\t' -> "&#9;"
  )

  /** The formula in TeX as the extension writes it again, with each argument in braces: `\frac ab`
    * is `{\frac {a}{b}}`. This is what `forcemathmode="source"` shows.
    */
  def tex(tex: String, options: Options = Options()): Either[FormulaError, String] =
    Formula.tex(tex, options, StepsOfPage())

  private[wikitext] def tex(
      tex: String,
      options: Options,
      page: StepsOfPage
  ): Either[FormulaError, String] =
    TexReader
      .read(wrapped(tex, options.layout), TexRules(options.isChemistry), page)
      .map(_.tex)

  /** `tex` with the style that `layout` stands for, as MediaWiki reads it and names it in an error.
    */
  private[wikitext] def wrapped(tex: String, layout: Layout): String =
    layout match
      case Layout.Default | Layout.Block => s"{\\displaystyle $tex}"
      case Layout.Inline                 => s"{\\textstyle $tex}"
      case Layout.LineBreak              => s"\\[ $tex \\]"
      case Layout.AsWritten              => tex

  private def classOf(options: Options): String =
    val layout = if options.layout == Layout.Block then "block" else "inline"
    val mode = options.mode match
      case Mode.MathJax => ""
      case Mode.Native  => " mathjax_ignore"
    s"mwe-math-element mwe-math-element-$layout$mode"
