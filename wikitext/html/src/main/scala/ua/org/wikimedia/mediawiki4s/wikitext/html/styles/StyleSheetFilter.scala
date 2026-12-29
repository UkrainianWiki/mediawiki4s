package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.nio.charset.StandardCharsets

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes.lowered
import ua.org.wikimedia.mediawiki4s.wikitext.html.StyleRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.CssGrammar.{Part, Properties}

/** A style sheet as a page may have it, `None` for one that it may not have at all, and what is
  * wrong with it.
  */
final private[html] case class FilteredStyle(css: Option[String], errors: Vector[StyleError]):

  import FilteredStyle.OfError

  /** About how many characters it holds. */
  def length: Long =
    css.fold(0)(_.length).toLong +
      errors.iterator.map(one => OfError + one.values.iterator.map(_.length).sum).sum

private[html] object FilteredStyle:

  /** For a style sheet that would grow past what a page can show: nothing of it is written. */
  val TooLong: FilteredStyle = FilteredStyle(None, Vector.empty)

  /** What an error takes beside its values. */
  private val OfError = 100L

/** Lets through what TemplateStyles does, and written as it writes it
  * (`TemplateStylesContentHandler::sanitize`): its rules are only about what stands in the text of
  * a page, and it asks for nothing but what `rules` allow.
  */
final private[html] class StyleSheetFilter(rules: StyleRules):

  import StyleSheetFilter.*

  private val values = CssValues(StyleAddress.isAllowed(rules))

  /** `text` as the selector of an element that a style is only for, `None` when it is none. */
  def wrapper(text: String): Option[StyleWrapper] =
    CssTree.parts(text).flatMap(values.part(Part.SimpleSelector, _)).map(StyleWrapper(_))

  /** The style sheet `css` for the text of a page, or for what stands in `wrapper` there. */
  def filtered(css: String, wrapper: Option[StyleWrapper]): FilteredStyle =
    if css.getBytes(StandardCharsets.UTF_8).length > MostBytes then
      val error = StyleError("templatestyles-size-exceeded", Vector(s"$MostBytes", "100 KB"))
      FilteredStyle(None, Vector(error))
    else
      val errors = mutable.ArrayBuffer.empty[StyleError]
      val inside = wrapper.fold(Vector.empty)(one => space(true) +: one.parts)
      val sheet = Sheet(errors, PageText ++ inside)
      val tokens = sheet.of(css)
      val written = CssToken.minified(tokens)
      if sheet.isTooLong then FilteredStyle.TooLong
      else if Element.findFirstIn(written).isEmpty then
        FilteredStyle(Some(written.replace('\u007f', '\ufffd')), errors.toVector.distinct)
      else
        errors += StyleError("templatestyles-tag-injection", Vector.empty)
        FilteredStyle(None, errors.toVector.distinct)

  /** One style sheet, whose selectors get `before`. */
  final private class Sheet(errors: mutable.Buffer[StyleError], before: Vector[CssPart]):

    private val tree = CssTree(errors)
    private val lengthBefore = CssToken.minified(CssPart.tokens(before)).length.toLong

    /** How long all that stands before the selectors is. */
    private var added = 0L // scalafix:ok DisableSyntax.var

    /** Whether the selectors were left without what must stand before them, as it was too much. */
    def isTooLong: Boolean = added > MostAdded

    def of(css: String): Vector[CssToken] =
      val all = tree.sheet(css)
      // An @namespace may only stand before all other rules that are known.
      val first = all.indexWhere(isOther)
      all.zipWithIndex.flatMap:
        case (rule @ CssRule.At(name, _, _, _), n) if isCalled(name, "namespace") =>
          if first >= 0 && n > first then wrong("misordered-rule", name.place) else namespace(rule)
        case (rule, _) => inMedia(rule)

    private def isOther(rule: CssRule): Boolean = rule match
      case CssRule.At(name, _, _, _) => Known(lowered(name.value))
      case CssRule.Style(_, _, _)    => true

    private def wrong(key: String, place: CssPlace, name: String*): Vector[CssToken] =
      errors += StyleError(key, place, name*)
      Vector.empty

    /** A rule as it may stand in `@media` too. */
    private def inMedia(rule: CssRule): Vector[CssToken] = rule match
      case CssRule.Style(place, prelude, block) =>
        styled(place, prelude, block, Part.Selectors)(selectors)
      case at @ CssRule.At(name, prelude, _, _) =>
        lowered(name.value) match
          case known @ ("media" | "supports") =>
            withBlock(at, known): inside =>
              val part = if known == "media" then Part.Media else Part.Supports
              ruled(at, part, known)(_ => tree.rules(inside).flatMap(inMedia))
          case known @ "keyframes" =>
            withBlock(at, known): inside =>
              ruled(at, Part.Keyframes, known)(_ => tree.rules(inside).flatMap(keyframe))
          case known @ "page" =>
            withBlock(at, known)(inside => ruled(at, Part.Page, known)(_ => ofPage(inside)))
          case known @ "font-face" =>
            withBlock(at, known): inside =>
              if prelude.exists(!_.isSpace) then wrong("invalid-font-face-at-rule", name.place)
              else written(at, prelude, declared(inside, Properties.OfFont))
          case _ => wrong("unrecognized-rule", name.place)

    private def withBlock(rule: CssRule.At, name: String)(
        write: Vector[CssPart] => Vector[CssToken]
    ): Vector[CssToken] =
      rule.block.fold(wrong("at-rule-block-required", rule.name.place, name))(write)

    /** A rule whose prelude must be `part`. */
    private def ruled(rule: CssRule.At, part: Part, name: String)(
        block: Unit => Vector[CssToken]
    ): Vector[CssToken] =
      values.part(part, rule.prelude) match
        case Some(prelude) => written(rule, prelude, block(()))
        case None          => notRead(rule.prelude, rule.name.place, Wrong(name))

    /** Tells that `parts` do not read, or that they are missing. */
    private def notRead(parts: Vector[CssPart], place: CssPlace, what: String): Vector[CssToken] =
      parts.find(!_.isSpace) match
        case Some(first) => wrong(s"invalid-$what", first.first.place)
        case None        => wrong(s"missing-$what", place)

    private def written(
        rule: CssRule.At,
        prelude: Vector[CssPart],
        block: Vector[CssToken]
    ): Vector[CssToken] = (rule.name +: CssPart.tokens(spaced(prelude))) ++ inBraces(block)

    private def namespace(rule: CssRule.At): Vector[CssToken] =
      if rule.block.isDefined then wrong("at-rule-block-not-allowed", rule.blockPlace, "namespace")
      else
        values.part(Part.Namespace, rule.prelude) match
          case Some(prelude) => (rule.name +: CssPart.tokens(spaced(prelude))) :+ Semicolon
          case None          => notRead(rule.prelude, rule.name.place, "namespace-value")

    /** `prelude` with white space before it only where the name of the rule would go on without
      * (`RuleSanitizer::fixPreludeWhitespace`).
      */
    private def spaced(prelude: Vector[CssPart]): Vector[CssPart] =
      val rest = prelude.dropWhile(_.isSpace)
      val isNeeded = rest.headOption.exists:
        case CssPart.Group(open, _) => open.kind == CssKind.Function
        case CssPart.One(token)     => CssToken.mustPart(AtName, token)
      if isNeeded then space(true) +: rest else rest

    private def keyframe(rule: CssRule): Vector[CssToken] = rule match
      case CssRule.At(name, _, _, _)            => wrong("unrecognized-rule", name.place)
      case CssRule.Style(place, prelude, block) =>
        styled(place, prelude, block, Part.Keyframe)(identity)

    private def styled(
        place: CssPlace,
        prelude: Vector[CssPart],
        block: Vector[CssPart],
        part: Part
    )(write: Vector[CssPart] => Vector[CssPart]): Vector[CssToken] =
      values.part(part, prelude) match
        case Some(read) =>
          CssPart.tokens(write(read)) ++ inBraces(declared(block, Properties.OfRule))
        case None => notRead(prelude, place, "selector-list")

    /** Each selector with what makes it about the text of a page alone. */
    private def selectors(prelude: Vector[CssPart]): Vector[CssPart] =
      val all = split(prelude)
      added += all.length * lengthBefore
      if isTooLong then Vector.empty else withBefore(all)

    private def withBefore(all: Vector[Vector[CssPart]]): Vector[CssPart] =
      val pieces = all.map: piece =>
        val selector = piece.dropWhile(_.isSpace)
        val (root, rest) = selector.splitAt(endOfRoot(selector))
        if root.isEmpty then before ++ (space(true) +: rest)
        else (root :+ space(true)) ++ before ++ (space(true) +: rest.dropWhile(_.isSpace))
      pieces.head ++ pieces.tail.flatMap(CssPart.One(Comma) +: _)

    /** The declarations of a block that `properties` may have. */
    private def declared(block: Vector[CssPart], properties: Properties): Vector[CssToken] =
      joined(tree.declarations(block).map(declaration(_, properties)))

    private def joined(declarations: Vector[Vector[CssToken]]): Vector[CssToken] =
      declarations.filter(_.nonEmpty).flatMap(Semicolon +: _).drop(1)

    private def declaration(one: Declaration, properties: Properties): Vector[CssToken] =
      val name = lowered(one.name.value)
      val place = one.name.place
      if CssGrammar.property(name, properties).isEmpty then wrong("unrecognized-property", place)
      else
        values.of(name, one.value, properties) match
          case Some(value) =>
            val important = if one.isImportant then Important else Vector.empty
            Vector(one.name, Colon) ++ CssPart.tokens(value) ++ important
          case None =>
            one.value.find(!_.isSpace) match
              case Some(first) => wrong("bad-value-for-property", first.first.place, name)
              case None        => wrong("missing-value-for-property", place, name)

    /** The declarations of `@page`, and the rules in it about its margins. */
    private def ofPage(block: Vector[CssPart]): Vector[CssToken] =
      val things = tree
        .declarationsAndRules(block)
        .map:
          case one: Declaration => declaration(one, Properties.OfPage) -> true
          case rule: CssRule.At => margin(rule) -> false
        .filter((tokens, _) => tokens.nonEmpty)
      things.zipWithIndex.flatMap: (thing, n) =>
        val (tokens, isDeclaration) = thing
        if isDeclaration && n < things.length - 1 then tokens :+ Semicolon else tokens

    private def margin(rule: CssRule.At): Vector[CssToken] =
      val name = rule.name.value
      if !Margins(lowered(name)) then wrong("invalid-page-rule-content", rule.name.place)
      else
        withBlock(rule, name): inside =>
          if rule.prelude.exists(!_.isSpace) then
            wrong("invalid-page-margin-at-rule", rule.name.place, name)
          else written(rule, rule.prelude, declared(inside, Properties.OfRule))

/** The selector of the element that a style is only for. */
final private[html] class StyleWrapper private[styles] (private[styles] val parts: Vector[CssPart])

private[html] object StyleSheetFilter:

  /** `$wgTemplateStylesMaxStylesheetSize` */
  private val MostBytes = 102400

  /** How much may stand before the selectors of one sheet, a wrapper before each: as much as
    * MediaWiki shows of all tags of a page together.
    */
  private val MostAdded = 5_000_000L

  /** What looks like the beginning or the end of an element of HTML. */
  private val Element = "(?i)</?[a-z!]".r

  private val AtName = CssToken(CssKind.AtKeyword)
  private val Semicolon = CssToken(CssKind.Semicolon)
  private val Colon = CssToken(CssKind.Colon)
  private val Comma = CssToken(CssKind.Comma)
  private val Important =
    Vector(CssToken(CssKind.Delim, "!"), CssToken(CssKind.Ident, "important"))

  /** The element around the text of a page. */
  private val PageText = Vector[CssPart](
    CssPart.One(CssToken(CssKind.Delim, ".")),
    CssPart.One(CssToken(CssKind.Ident, "mw-parser-output"))
  )

  private def space(isSignificant: Boolean): CssPart =
    CssPart.One(CssToken(CssKind.Space, isSignificant = isSignificant))

  private def inBraces(tokens: Vector[CssToken]): Vector[CssToken] =
    (CssToken(CssKind.CurlyOpen) +: tokens) :+ CssToken(CssKind.CurlyClose)

  /** The rules that may stand anywhere, but for those of styles. */
  private val Known = Set("media", "supports", "keyframes", "page", "font-face")

  /** By the name of a rule what MediaWiki calls its prelude. */
  private val Wrong = Map(
    "media" -> "media-query",
    "supports" -> "supports-condition",
    "keyframes" -> "keyframe-name",
    "page" -> "page-selector"
  )

  private val Margins =
    val corners = for
      side <- Vector("top", "bottom")
      place <- Vector("left-corner", "left", "center", "right", "right-corner")
    yield s"$side-$place"
    val sides = for
      side <- Vector("left", "right")
      place <- Vector("top", "middle", "bottom")
    yield s"$side-$place"
    (corners ++ sides).toSet

  private def isCalled(name: CssToken, called: String): Boolean =
    lowered(name.value) == called

  /** The parts of `prelude` between its commas. */
  private def split(prelude: Vector[CssPart]): Vector[Vector[CssPart]] =
    val commas = prelude.indices.filter(prelude(_).is(CssKind.Comma)).toVector
    (-1 +: commas).zip(commas :+ prelude.length).map((from, to) => prelude.slice(from + 1, to))

  /** Where in `selector` what is about `html` or `body` ends: such elements at its beginning stay
    * before the text of the page, unless nothing else follows them.
    */
  private def endOfRoot(selector: Vector[CssPart]): Int =
    @tailrec def from(at: Int, root: Int): Int =
      val end = selector.indexWhere(part => part.isSpace || isCombinator(part), at)
      val next = selector.indexWhere(!_.isSpace, end)
      val isRoot = end > at && next > end && !isCombinator(selector(next)) &&
        isRootElement(selector, at)
      if isRoot then from(next, end) else root
    from(0, 0)

  private def isCombinator(part: CssPart): Boolean = part match
    case CssPart.One(token) => Set("+", ">", "~").exists(token.is)
    case _                  => false

  private def isRootElement(selector: Vector[CssPart], at: Int): Boolean = selector.lift(at) match
    case Some(CssPart.One(token)) =>
      token.kind == CssKind.Ident && (token.value == "html" || token.value == "body") &&
      !selector
        .lift(at + 1)
        .exists:
          case CssPart.One(token) => token.is("|")
          case _                  => false
    case _ => false
