package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.nio.charset.StandardCharsets

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.ValueMatcher.Program

/** What a style sheet may have, read from the table that MediaWiki writes of its own matchers
  * (`scripts/wikitext-truth.sh save-style-grammar`).
  */
private[styles] object CssGrammar:

  /** The properties of a rule, of `@page` and of `@font-face`. */
  enum Properties:
    case OfRule, OfPage, OfFont

  /** What stands before a block, or in place of one. */
  enum Part(val name: String):
    case AnyProperty extends Part("any-property")
    case Keyframe extends Part("keyframe")
    case Keyframes extends Part("keyframes")
    case Media extends Part("media")
    case Namespace extends Part("namespace")
    case Page extends Part("page")
    case Selectors extends Part("selectors")
    case SimpleSelector extends Part("simple-selector")
    case Supports extends Part("supports")

  final private case class Line(kind: String, name: String, grammar: ValueGrammar)

  private val File = "grammar.tsv"

  private val lines: Vector[Line] =
    val text = Using.resource(getClass.getResourceAsStream(File)): in =>
      String(in.readAllBytes, StandardCharsets.UTF_8)
    text.linesIterator
      .map(_.split('\t'))
      .map:
        case Array(kind, name, grammar) => Line(kind, name, ValueGrammar.parsed(grammar))
        case _                          => throw IllegalStateException(s"$File does not read")
      .toVector

  private val byKind: Map[String, Map[String, ValueGrammar]] =
    lines.groupBy(_.kind).view.mapValues(_.map(one => one.name -> one.grammar).toMap).toMap

  private def of(kind: String): Map[String, ValueGrammar] = byKind(kind)

  /** The types that a line of the table defines. */
  val types: Map[String, ValueGrammar] = of("type")

  /** The names of the types that `grammar` calls. */
  def called(grammar: ValueGrammar): Set[String] = grammar match
    case ValueGrammar.Named(name)             => Set(name)
    case ValueGrammar.Choice(parts)           => parts.flatMap(called).toSet
    case ValueGrammar.InTurn(parts)           => parts.flatMap(called).toSet
    case ValueGrammar.WithCommas(parts)       => parts.flatMap(called).toSet
    case ValueGrammar.AnyOrder(parts, _)      => parts.flatMap(called).toSet
    case ValueGrammar.Repeated(part, _, _, _) => called(part)
    case ValueGrammar.Inside(_, _, part)      => called(part)
    case _                                    => Set.empty

  val all: Vector[ValueGrammar] = lines.map(_.grammar)

  val matcher: ValueMatcher = ValueMatcher(types.get)

  private def programs(kind: String): Map[String, Program] =
    of(kind).view.mapValues(matcher.program).toMap

  private val ofRule = programs("property")
  private val ofPage = programs("page-property")
  private val ofFont = programs("font-property")
  private val parts = programs("part")
  private val exactParts = programs("exact-part")

  /** The machine for the values of the property `name`, in small letters. */
  def property(name: String, of: Properties): Option[Program] = of match
    case Properties.OfRule => ofRule.get(name)
    case Properties.OfPage => ofPage.get(name).orElse(ofRule.get(name))
    case Properties.OfFont => ofFont.get(name)

  /** The machine for `part`, and whether white space may stand anywhere in it. */
  def part(part: Part): (Program, Boolean) =
    parts.get(part.name).fold(exactParts(part.name) -> false)(_ -> true)

  def propertyNames: Vector[String] = ofRule.keys.toVector.sorted

  /** The grammar of the values of the property `name` of a rule. */
  def valueOf(name: String): ValueGrammar = of("property")(name)

  /** The grammar of what a rule has before its block. */
  def preludeOf(name: String): ValueGrammar = of("part").getOrElse(name, of("exact-part")(name))
