package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes.lowered
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.CssKind.*

/** The types of the table of grammars that only code can tell, each a condition of css-sanitizer's
  * on one token.
  */
private[styles] object CssTypes:

  /** Those that are no single token, which [[ValueMatcher]] knows. */
  private val OfMatcher = Set("any-space", "space", "no-space", "urange", "declaration", "url")

  /** Whether code knows the type `name` of the table. */
  def isKnown(name: String): Boolean =
    val kind = name.takeWhile(_ != ':')
    OfMatcher(kind) || Conditions.contains(kind) || Listed(kind)

  /** Whether `token` is of the type `name`, of which `of` tells more: the units, the words that it
    * may not be or the kind of an address, which `isAllowed` knows.
    */
  def isOf(
      name: String,
      of: String,
      token: CssToken,
      isAllowed: (String, String) => Boolean
  ): Boolean = name match
    case "custom-ident" => token.kind == Ident && !of.split(' ').contains(lowered(token.value))
    case "unit"         =>
      token.kind == Dimension && of.split(' ').exists(lowered(_) == lowered(token.value))
    case "url-string" => token.kind == Text && isAllowed(of, token.value)
    case _            => Conditions.get(name).exists(_(token))

  private val Listed = Set("custom-ident", "unit", "url-string")

  private def isKind(kind: CssKind): CssToken => Boolean = _.kind == kind

  private def isInteger(form: String): CssToken => Boolean =
    val pattern = form.r
    token => token.kind == Number && token.isInteger && pattern.matches(token.number)

  /** A whole number of `n`, as in `2n-1`. */
  private def isCounted(unit: String): CssToken => Boolean =
    val pattern = s"(?i)$unit".r
    token => token.kind == Dimension && token.isInteger && pattern.matches(token.value)

  private def isIdent(form: String): CssToken => Boolean =
    val pattern = form.r
    token => token.kind == Ident && pattern.matches(token.value)

  private val Conditions = Map[String, CssToken => Boolean](
    "nothing" -> (_ => false),
    "ident-token" -> isKind(Ident),
    "string-token" -> isKind(Text),
    "number-token" -> isKind(Number),
    "percentage-token" -> isKind(Percentage),
    "dimension-token" -> isKind(Dimension),
    "comma-token" -> isKind(Comma),
    "colon-token" -> isKind(Colon),
    "integer-token" -> isInteger("(?s).*+"),
    "positive-integer" -> isInteger("\\+?[0-9]++"),
    "signed-integer" -> isInteger("(?s)[+-].*+"),
    "unsigned-integer" -> isInteger("(?s)[0-9].*+"),
    "hundreds" -> isInteger("[1-9]00"),
    "zero-token" -> (token => token.kind == Number && token.number.toDouble == 0),
    "flex" -> (token =>
      token.kind == Dimension && lowered(token.value) == "fr" && token.number.toDouble >= 0
    ),
    "hex-colour" -> (token => token.kind == Hash && Colour.matches(token.value)),
    "id" -> (token => token.kind == Hash && token.isId),
    "int-n" -> isCounted("n"),
    "int-n-minus" -> isCounted("n-"),
    "int-n-minus-digits" -> isCounted("n-[0-9]++"),
    "n-minus-digits" -> isIdent("(?i)n-[0-9]++"),
    "minus-n-minus-digits" -> isIdent("(?i)-n-[0-9]++"),
    "custom-property" -> isIdent("--[a-zA-Z][a-zA-Z0-9-]*+"),
    "feature-tag" -> (token => token.kind == Text && Feature.matches(token.value)),
    "own-ident" -> (token => token.kind == Ident && token.value.startsWith(OwnFont)),
    "own-string" -> (token => token.kind == Text && token.value.startsWith(OwnFont))
  )

  private val Colour = "(?i)(?:[0-9a-f]{3,4}|[0-9a-f]{6}|[0-9a-f]{8})".r
  private val Feature = "[ -~]{4}".r

  /** With what the name of a font that a sheet brings must begin. */
  private val OwnFont = "TemplateStyles"

  private val Ends = "(?i)u\\+([0-9a-f]{1,6})-([0-9a-f]{1,6})".r
  private val Wild = "(?i)u\\+([0-9a-f]*\\?*)".r
  private val MostDigits = 6
  private val HexRadix = 16

  /** Whether `text` is a range of characters. */
  def isRange(text: String): Boolean = text match
    case Ends(from, to)                                        => isOrdered(from, to)
    case Wild(all) if all.nonEmpty && all.length <= MostDigits =>
      isOrdered(all.replace('?', '0'), all.replace('?', 'f'))
    case _ => false

  private def isOrdered(from: String, to: String): Boolean =
    val last = Integer.parseInt(to, HexRadix)
    Integer.parseInt(from, HexRadix) <= last && last <= Character.MAX_CODE_POINT
