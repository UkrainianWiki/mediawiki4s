package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneId

import ua.org.wikimedia.mediawiki4s.title.{Namespace, SiteInfo, SpecialPages, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** What an expansion needs to know about the wiki.
  *
  * @param general
  *   its facts: its name, language and addresses
  * @param syntax
  *   its namespaces and its words, with those of its own language (`WikiSyntax.of`)
  * @param messages
  *   texts of its interface by their keys, with `$1` still in them, as `meta=allmessages` gives
  *   them: the [[ExpansionSite.MessageKeys]], and any that pages often ask for by `{{int:…}}`; of
  *   others [[PageSource.messages]] is asked. Of the former one that is not here is written as
  *   MediaWiki has it for the language, a notice of an error in English, and a [[Problem]] tells
  *   so.
  * @param zone
  *   its time zone (`$wgLocaltimezone`), for `{{LOCALTIME}}`, `{{#timel:}}` and their like
  * @param interwiki
  *   the prefixes of other wikis in the order of `meta=siteinfo`, for modules that ask for them
  *   (`mw.site.interwikiMap`); without them such a call is left as written, with a [[Problem]]
  * @param specialPages
  *   what the wiki calls its special pages (`wiki.site.specialPages`), for the links to them;
  *   without them, and for a page that they do not list, a link keeps the name that it has, and a
  *   [[Problem]] tells so
  */
final case class ExpansionSite(
    general: SiteInfo.General,
    syntax: WikiSyntax,
    messages: Map[String, String],
    zone: ZoneId,
    interwiki: Option[Vector[SiteInfo.Interwiki]],
    specialPages: Option[SpecialPages]
):

  /** `title` by the wiki's name for it, `None` when it is no special page that the wiki lists. */
  private[wikitext] def specialPage(title: Title): Option[Title] =
    if title.ns != Namespace.Special || title.interwiki.isDefined then None
    else
      specialPages
        .flatMap(_.named(title.text))
        .map(name => title.copy(text = name))

  /** The special page that the software calls `name`, with what follows a `/`, by the wiki's name
    * for it where that is known.
    */
  private[wikitext] def specialPage(name: String): Title =
    val title = Title(Namespace.Special, TitleText(name))
    specialPage(title).getOrElse(title)

  private lazy val otherWikis: Map[String, SiteInfo.Interwiki] =
    interwiki.getOrElse(Vector.empty).map(wiki => wiki.prefix -> wiki).toMap

  /** The wiki that `prefix` leads to, a [[Problem]] where nothing tells of it. */
  private[wikitext] def otherWiki(prefix: String): SiteInfo.Interwiki =
    otherWikis.getOrElse(prefix, throw Unsupported(Problem.Kind.OtherWiki(prefix)))

object ExpansionSite:

  /** The messages that an expansion asks for by itself: notices of errors, and the names of months
    * and days.
    */
  val MessageKeys: Vector[String] =
    (Notices.Keys ++ Times.Keys ++ CiteMessages.Keys ++ StyleMessages.Keys ++ MapMessages.Keys
      ++ CoordinateMessages.Keys ++ IndicatorMessages.Keys :+ "blanknamespace").sorted
