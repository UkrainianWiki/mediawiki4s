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
  *   them: those that a page asks for by `{{int:…}}`, and the [[ExpansionSite.MessageKeys]]. Of the
  *   latter one that is not here is written as MediaWiki has it for the language, a notice of an
  *   error in English, and a [[Problem]] tells so.
  * @param zone
  *   its time zone (`$wgLocaltimezone`), for `{{LOCALTIME}}`, `{{#timel:}}` and their like
  * @param interwiki
  *   the prefixes of other wikis in the order of `meta=siteinfo`, for modules that ask for them
  *   (`mw.site.interwikiMap`); without them such a call is left as written, with a [[Problem]]
  */
final case class ExpansionSite(
    general: SiteInfo.General,
    syntax: WikiSyntax,
    messages: Map[String, String],
    zone: ZoneId,
    interwiki: Option[Vector[SiteInfo.Interwiki]]
)

object ExpansionSite:

  /** The messages that an expansion asks for by itself: notices of errors, and the names of months
    * and days.
    */
  val MessageKeys: Vector[String] =
    (Notices.Keys ++ Times.Keys ++ CiteMessages.Keys ++ StyleMessages.Keys ++ MapMessages.Keys
      :+ "blanknamespace").sorted
