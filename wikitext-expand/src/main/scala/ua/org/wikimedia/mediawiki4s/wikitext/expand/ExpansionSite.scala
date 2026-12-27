package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneId

import ua.org.wikimedia.mediawiki4s.title.SiteInfo
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** What an expansion needs to know about the wiki.
  *
  * @param general
  *   its facts: its name, language and addresses
  * @param syntax
  *   its namespaces and its words, with those of its own language (`WikiSyntax.of`)
  * @param messages
  *   texts of its interface by their keys, with `$1` still in them, as `meta=allmessages` gives
  *   them: those that a page asks for by `{{int:…}}`, and those of errors. One of an error that is
  *   not here is written in English, and a [[Problem]] tells so.
  * @param zone
  *   its time zone, for `{{LOCALTIME}}` and its like
  */
final case class ExpansionSite(
    general: SiteInfo.General,
    syntax: WikiSyntax,
    messages: Map[String, String],
    zone: ZoneId
)
