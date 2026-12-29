package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import java.nio.charset.StandardCharsets.UTF_8
import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Anchors, Escaping, Protocols}

/** Lets through only the attributes that a page may have, on a wiki whose links begin with
  * `protocols` (`Sanitizer::validateAttributes`).
  */
final private[wikitext] class AttributeFilter(protocols: Vector[String]):

  import AttributeFilter.*

  private val links = Protocols(protocols)

  /** The attributes that `text` writes for a tag of `element`, as HTML with a blank before each
    * (`Sanitizer::fixTagAttributes`).
    */
  def written(text: String, element: String): String =
    written(allowed(Attributes.read(text), element))

  def written(attributes: Vector[Attribute]): String =
    attributes.map(one => s""" ${one.name}="${encoded(one.value)}"""").mkString

  /** Those of `attributes` that a tag of `element` may have, their values made harmless. */
  def allowed(attributes: Vector[Attribute], element: String): Vector[Attribute] =
    val names = namesOf(element)
    val kept = attributes.flatMap: one =>
      if Namespace.matches(one.name) then Option.when(!isScript(one.value))(one)
      else if names(one.name) || isData(one.name) then
        harmless(one.name, one.value).map(Attribute(one.name, _))
      else None
    if kept.exists(_.name == "itemscope") then kept
    else kept.filterNot(one => OfItem(one.name))

  private def harmless(name: String, value: String): Option[String] =
    name match
      case "style"                   => Some(StyleFilter.checked(value))
      case "id"                      => Some(Anchors.attribute(value)).filter(_.nonEmpty)
      case "tabindex"                => Option.when(value == "0")(value)
      case "href" | "src" | "poster" => Option.when(Address.matcher(value).find())(value)
      case _ if Ids(name)            =>
        Some(value.split("\\s+").filter(_.nonEmpty).map(Anchors.attribute).mkString(" "))
      case _ if Linked(name) => Option.when(!isScript(value))(value)
      case _                 => Some(value)

  // The end of the last line may follow, and only `\n` ends one.
  private val Address =
    Pattern.compile(s"(?d)^(?:${protocols.map(Pattern.quote).mkString("|")})\\S+$$")

  private def encoded(value: String): String =
    links.withCodes(InTag.in(Escaping.htmlWithApostrophe(value)))

private[wikitext] object AttributeFilter:

  /** What means something in wikitext, in the value of an attribute. */
  private val InTag = Escaping.Replacements(
    "\n" -> "&#10;",
    "\r" -> "&#13;",
    "\t" -> "&#9;",
    "{" -> "&#123;",
    "}" -> "&#125;",
    "[" -> "&#91;",
    "]" -> "&#93;",
    "ISBN" -> "&#73;SBN",
    "RFC" -> "&#82;FC",
    "PMID" -> "&#80;MID",
    "|" -> "&#124;",
    "_" -> "&#95;",
    "\uff3f" -> "&#xFF3F;",
    "\u0338" -> "&#x338;"
  )

  private val Script = """(?i)(?:^|\s|\*/)(?:javascript|vbscript)(?:\W|$)""".r
  private def isScript(value: String): Boolean = Script.findFirstIn(value).isDefined

  private val Namespace = "xmlns:[:A-Z_a-z\\-.0-9]++".r

  /** Whether `name` is one of the attributes `data-…` that a page may have. MediaWiki compares the
    * bytes, so each letter with a byte of the wide `_` (U+FF3F) is refused too, as `м` and `п` are.
    */
  private def isData(name: String): Boolean =
    name.startsWith("data-") && !Reserved.exists(name.startsWith) && !name.exists(NotInData) &&
      !name.getBytes(UTF_8).exists(WideLine.contains)

  private val Reserved = Vector("data-ooui", "data-mw", "data-parsoid")
  private val NotInData = ":= \t\r\f\n/>\u0000_".toSet
  private val WideLine = "\uff3f".getBytes(UTF_8).toSet

  /** Attributes with names of places in the page. */
  private val Ids = words("aria-describedby aria-flowto aria-labelledby aria-owns")

  /** Attributes that may hold an address, which a script must not be. */
  private val Linked = words(
    "rel rev about property resource datatype typeof itemid itemprop itemref itemscope itemtype"
  )

  /** Attributes that mean nothing without `itemscope`. */
  private val OfItem = words("itemtype itemid itemref")

  /** The names of attributes that a tag of `element` may have, but for `data-…` and `xmlns:…`
    * (`Sanitizer::setupAttributesAllowedInternal`).
    */
  private def namesOf(element: String): Set[String] = ByElement.getOrElse(element, Set.empty)

  private def words(text: String): Set[String] = text.split("\\s+").toSet

  private val Common = words(
    """id class style lang dir title tabindex aria-describedby aria-flowto aria-hidden aria-label
      |aria-labelledby aria-level aria-owns role about property resource datatype typeof itemid
      |itemprop itemref itemscope itemtype""".stripMargin
  )

  private val Cell = words(
    """abbr axis headers scope rowspan colspan nowrap width height bgcolor align
      |valign""".stripMargin
  )

  private val ByElement: Map[String, Set[String]] =
    val common = words(
      """aside dl dt dd figure figcaption em strong small s cite dfn abbr ruby rt rp code var samp
        |kbd sub sup i b u mark bdi bdo span wbr tbody thead tfoot rb rtc strike big center
        |tt""".stripMargin
    )
    val aligned = words("h1 h2 h3 h4 h5 h6 p div caption")
    val more = Map(
      "hr" -> "width",
      "pre" -> "width",
      "blockquote" -> "cite",
      "ol" -> "type start reversed",
      "ul" -> "type",
      "li" -> "type value",
      "a" -> "href rel rev",
      "q" -> "cite",
      "data" -> "value",
      "time" -> "datetime",
      "br" -> "clear",
      "ins" -> "cite datetime",
      "del" -> "cite datetime",
      "source" -> "type src",
      "img" -> "alt src width height srcset",
      "video" -> "poster controls preload width height",
      "audio" -> "controls preload width height",
      "track" -> "type src srclang kind label",
      "table" -> "summary width border frame rules cellspacing cellpadding align bgcolor",
      "colgroup" -> "span",
      "col" -> "span",
      "tr" -> "bgcolor align valign",
      "font" -> "size color face"
    )
    common.map(_ -> Common).toMap ++ aligned.map(_ -> (Common + "align")) ++
      more.map((element, names) => element -> (Common ++ words(names))) ++
      Vector("td", "th").map(_ -> (Common ++ Cell)) ++ Map(
        "meta" -> words("itemprop content"),
        "link" -> words("itemprop href title"),
        "math" -> words("class style id title")
      )
