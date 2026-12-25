package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*

/** A link or a transclusion of a parsed text (`action=parse`, `prop=links` or `templates`): the
  * target's namespace, its prefixed title, and whether that page exists. The server sends all three
  * for every link (`ApiParse::formatLinks`).
  */
final case class ParsedLink(ns: Namespace, title: PageTitle, exists: Boolean)

object ParsedLink:
  given Reader[ParsedLink] = macroR[ParsedLink]
