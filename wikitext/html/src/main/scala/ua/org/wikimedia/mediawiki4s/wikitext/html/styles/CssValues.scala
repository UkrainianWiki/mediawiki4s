package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes.lowered
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.CssGrammar.{Part, Properties}
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.ValueMatcher.How

/** Tells the values and the other parts of a style sheet that css-sanitizer lets through;
  * `isAllowed` tells whether a kind of address may be the one given.
  */
final private[styles] class CssValues(isAllowed: (String, String) => Boolean):

  /** `value` with the white space that means something told from the rest, `None` for one that the
    * property may not have or a property that is not known.
    */
  def of(
      property: String,
      value: Vector[CssPart],
      properties: Properties = Properties.OfRule
  ): Option[Vector[CssPart]] =
    CssGrammar
      .property(lowered(property), properties)
      .flatMap: program =>
        CssGrammar.matcher
          .matched(program, value, How(skipsSpace = true, isAllowed))
          .orElse(if properties == Properties.OfFont then None else part(Part.AnyProperty, value))

  /** `parts` as [[of]] gives a value. */
  def part(part: Part, parts: Vector[CssPart]): Option[Vector[CssPart]] =
    val (program, skipsSpace) = CssGrammar.part(part)
    CssGrammar.matcher.matched(program, parts, How(skipsSpace, isAllowed, isDeclaration))

  private def isDeclaration(parts: Vector[CssPart]): Boolean =
    CssTree
      .declaration(parts)
      .exists(one => of(one.name.value, one.value).isDefined)
