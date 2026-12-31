package ua.org.wikimedia.mediawiki4s.wikitext.html.math

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{
  Attribute,
  AttributeFilter,
  Attributes,
  HtmlAttributes
}
import ua.org.wikimedia.mediawiki4s.wikitext.html.CoreTags
import ua.org.wikimedia.mediawiki4s.wikitext.html.tags.PageOfTags
import ua.org.wikimedia.mediawiki4s.wikitext.math.{Formula, FormulaError, StepsOfPage}

/** Reads `<math>`, `<chem>` and `<ce>` as the extension Math does, in its mode `mode`. */
final private[html] class FormulaTags(
    page: PageOfTags,
    mode: Formula.Mode,
    filter: AttributeFilter
):
  import FormulaTags.*

  // In no cell: those of a call that is given up were made, so they count too.
  private val steps = StepsOfPage()
  private val needed = page.cell(Vector.empty[String])

  /** The modules of scripts that MediaWiki loads for the formulas read so far, in its order
    * (`ParserHooksHandler::addModules`). A formula needs them also when it shows its source or an
    * error, which nobody can tell from the HTML.
    */
  def scripts: Vector[String] = needed.value

  private def need(mode: Formula.Mode, hasItem: Boolean): Unit =
    val more = Vector("ext.math.polyfills") ++
      Option.when(hasItem)("ext.math.popup") ++
      Option.when(mode == Formula.Mode.MathJax)("ext.math.mathjax")
    needed.set((needed.value ++ more).distinct)

  /** What stands for `tag` in the page until it is whole. */
  def read(tag: Tag): String =
    // The mark of a tag that `#tag` has put there is no TeX, so it is an error as in MediaWiki.
    val content = tag.content.getOrElse("")
    page.holdBeside(content.length.toLong)
    val isChemistryTag = Attributes.lowered(tag.name) != Name
    val tex = if isChemistryTag then s"\\ce{$content}" else content
    val attributes =
      Attributes.of(tag).map(one => one.copy(value = withoutMarks(one.value)))
    def value(name: String): Option[String] = attributes.find(_.name == name).map(_.value)
    val isChemistry = isChemistryTag || value(Chemistry).isDefined
    val style = value("display")
    val options = Formula.Options(
      layout = style.fold(Formula.Layout.Default)(layoutOf),
      id = value("id"),
      isChemistry = isChemistry || value("type").contains(Chemistry),
      mode = value("forcemathmode").fold(mode)(modeOf(_, mode))
    )
    need(options.mode, value("qid").isDefined)
    if value("forcemathmode").contains("source") && !isChemistry then
      // The TeX stands in the style that it has itself, and `type` tells nothing here.
      val written = options.copy(
        layout = if style.isEmpty then Formula.Layout.AsWritten else options.layout,
        isChemistry = false
      )
      Formula
        .tex(tex, written, steps)
        .fold(
          failed(tag, _, tex, written.layout)(page.aside),
          source => page.aside(sourceOf(source, options.layout, attributes))
        )
    else
      Formula
        .mathMl(tex, options, steps)
        .fold(
          failed(tag, _, tex, options.layout)(placed),
          html => placed(value("qid").collect { case Item(id) => id }.fold(html)(linked(html, _)))
        )

  /** `html` with links of its signs by the item `id`. A formula is shown without them when they are
    * not known here, which is a problem.
    */
  private def linked(html: String, id: String): String =
    val formula = LinkedFormula(html)
    val links =
      try
        EntityId
          .parse(id)
          .fold(Right(Map.empty)): item =>
            page.signs(item, formula.signs).toRight(Problem.Kind.NoFormulaLinks)
      catch case unknown: Unsupported => Left(unknown.kind)
    links.fold(
      kind =>
        page.tell(kind)
        html
      ,
      formula.written(_, page.mostBeside)
    )

  /** What stands for `html`, which is held beside the page: it is far longer than its TeX. */
  private def placed(html: String): String =
    page.holdBeside(html.length.toLong)
    page.formulas.placeOf(html, wordsOf(html))

  /** MediaWiki would show marks of its own here. */
  private def withoutMarks(text: String): String = page.unmarked(text)(_ => Some(""))

  private def unsupported(tag: Tag, kind: Problem.Kind): String =
    page.tell(kind)
    page.aside(CoreTags.unsupported(page.source(tag)))

  /** The error of a formula, which `put` puts into the page (`MathRenderer::getError`). */
  private def failed(tag: Tag, error: FormulaError, tex: String, layout: Formula.Layout)(
      put: String => String
  ): String =
    def notice(message: String): String =
      val text = Escaping.htmlOnce(page.message(MathMessages.Failure))
      val written = Escaping.htmlWithApostrophe(
        Formula.wrapped(withoutMarks(tex), layout).replace('\n', ' ').replace("\u007f", "")
      )
      put(
        s"<strong class=\"error texerror\">$text (${Escaping.htmlOnce(message)}): " +
          s"$written</strong>\n"
      )
    error match
      case FormulaError.Syntax                => notice(page.message(MathMessages.Syntax))
      case FormulaError.UnknownFunction(name) =>
        notice(page.message(MathMessages.UnknownFunction, name))
      case FormulaError.Other(details) => notice(page.message(MathMessages.Other, details))
      // The wiki shows an error in place of the whole page.
      case FormulaError.Chemistry =>
        unsupported(tag, Problem.Kind.NoTag(Attributes.lowered(tag.name)))
      case FormulaError.OverLimit(name) =>
        unsupported(tag, Problem.Kind.OverLimit(s"formula-$name"))

  /** What the mode `source` shows (`MathSource::getHtmlOutput`). */
  private def sourceOf(
      tex: String,
      layout: Formula.Layout,
      attributes: Vector[Attribute]
  ): String =
    val kind = if layout == Formula.Layout.Block then "display" else "inline"
    val allowed = filter.allowed(attributes, "span")
    val classes = s"mwe-math-fallback-source-$kind tex" +:
      allowed.filter(_.name == Class).map(_.value)
    val direction = allowed.find(_.name == Direction).fold("ltr")(_.value)
    val all = Vector(Attribute(Class, classes.mkString(" ")), Attribute(Direction, direction)) ++
      allowed.filterNot(one => one.name == Class || one.name == Direction)
    val text = tex.replace('\n', ' ').replace("&", "&amp;").replace("<", "&lt;")
    s"<span${HtmlAttributes.written(all)}>$$ $text $$</span>"

private[html] object FormulaTags:

  private val Name = "math"
  private val Chemistry = "chem"

  val Names: Set[String] = Set(Name, Chemistry, "ce")

  private val Class = "class"
  private val Direction = "dir"

  private def layoutOf(display: String): Formula.Layout =
    display match
      case "block"     => Formula.Layout.Block
      case "inline"    => Formula.Layout.Inline
      case "linebreak" => Formula.Layout.LineBreak
      case _           => Formula.Layout.AsWritten

  private def modeOf(name: String, ofWiki: Formula.Mode): Formula.Mode =
    name match
      case "mathjax" => Formula.Mode.MathJax
      case "native"  => Formula.Mode.Native
      // Chemistry has no source.
      case "source" => Formula.Mode.Native
      // The option `math` that the wiki has by default.
      case _ => ofWiki

  /** What a reader sees of `html` as text, for the name of a heading. */
  private def wordsOf(html: String): String =
    CharacterReferences.decoded(InTags.replaceAllIn(html, "")).trim

  /** An item of Wikidata; the wiki looks for links by nothing else, and by one with the end of a
    * line behind it, but finds none by that.
    */
  private val Item = "(Q[0-9]+\\n?)".r

  private val InTags = "<[^>]*+>".r
