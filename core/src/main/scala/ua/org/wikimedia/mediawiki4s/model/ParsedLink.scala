package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*

/** A link or a transclusion of a parsed text (`action=parse`, `prop=links` or `templates`): the
  * target's namespace, its prefixed title, and whether that page exists. The server sends all three
  * for every link (`ApiParse::formatLinks`).
  */
final case class ParsedLink(ns: Int, title: String, exists: Boolean)

object ParsedLink:
  given Reader[ParsedLink] = macroR[ParsedLink]
