package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.util.matching.Regex

/** What a wiki lets the style sheets of its templates ask for (`$wgTemplateStylesAllowedUrls`).
  *
  * @param addresses
  *   by the kind of what is asked for (`audio`, `image`, `svg`, `font`, `namespace`) the patterns
  *   of which one must be found in an address; a kind that is not there may have none
  */
final case class StyleRules(addresses: Map[String, Vector[Regex]])

object StyleRules:

  private val Namespaces = "namespace" -> Vector(".".r)

  /** Those of the extension TemplateStyles where a wiki sets none: files of Wikimedia Commons. */
  val Default: StyleRules =
    val files = "^https://upload\\.wikimedia\\.org/wikipedia/commons/".r
    val drawings =
      "^https://upload\\.wikimedia\\.org/wikipedia/commons/[^?#]*+(?<=\\.svg)(?:[?#]|$)".r
    StyleRules(
      Map(
        "audio" -> Vector(files),
        "image" -> Vector(files),
        "svg" -> Vector(drawings),
        Namespaces
      )
    )

  /** Those of Wikimedia's wikis, on 2026-12-28. */
  val Wikimedia: StyleRules =
    val files = ("^(?:https:)?//(?:upload|thumb)\\.wikimedia\\.org/wikipedia/commons/" +
      "(?:(?:thumb/)?[a-f0-9]/[a-f0-9][a-f0-9]/[^/?#]*+)?").r
    val drawings = ("^(?:https:)?//upload\\.wikimedia\\.org/wikipedia/commons/" +
      "[a-f0-9]/[a-f0-9][a-f0-9]/[^/?#]*+(?<=\\.svg)(?:[?#]|$)").r
    StyleRules(
      Map(
        "audio" -> Vector(files),
        "image" -> Vector(files),
        "svg" -> Vector(drawings),
        Namespaces
      )
    )
