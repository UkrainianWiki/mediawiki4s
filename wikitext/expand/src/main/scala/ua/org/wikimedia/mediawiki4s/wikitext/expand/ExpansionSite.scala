package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneId

import ua.org.wikimedia.mediawiki4s.title.*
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
  * @param ownDigits
  *   whether numbers have the digits of the language where it has its own (`$wgTranslateNumerals`).
  *   A wiki does not tell it in its `siteinfo`; `{{formatnum:1}}` shows it, and
  *   [[ExpansionSite.ownDigitsOn]] knows it of Wikimedia's wikis
  * @param files
  *   where its files are and in which sizes it shows them (`wiki.site.fileRules`), for
  *   `{{filepath:…}}`; without them such a call is left as written, with a [[Problem]]
  * @param scanJoins
  *   what `<pages>` writes between two scans. A wiki does not tell it in its `siteinfo`;
  *   [[ScanJoins.on]] knows it of Wikimedia's wikis
  */
final case class ExpansionSite(
    general: SiteInfo.General,
    syntax: WikiSyntax,
    messages: Map[String, String],
    zone: ZoneId,
    interwiki: Option[Vector[SiteInfo.Interwiki]],
    specialPages: Option[SpecialPages],
    ownDigits: Boolean,
    files: Option[FileRules] = None,
    scanJoins: ScanJoins = ScanJoins.Default
):

  /** The rules of the language `code` as this wiki has them, `None` for one that MediaWiki does not
    * know.
    */
  private[wikitext] def rulesOf(code: String): Option[LanguageRules] =
    LanguageRules.of(code).map(rules => if ownDigits then rules else rules.withPlainDigits)

  /** Whether the wiki has the extension Disambiguator, whose switch it lists then. */
  private[wikitext] def hasDisambiguation: Boolean =
    syntax.words.switches(ExpansionSite.Disambiguation)

  /** The namespaces of scanned pages and their works, when the wiki has the extension
    * ProofreadPage, whose tag it lists then.
    */
  private[wikitext] lazy val scanSpaces: Option[ScanNamespaces] =
    Option
      .when(syntax.words.extensionTags(ExpansionSite.TagOfScans))(syntax.titles.namespaces)
      .flatMap(ScanNamespaces.of)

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

  /** The switch `__DISAMBIG__`, by its name. */
  private val Disambiguation = "disambiguation"

  private val TagOfScans = "pages"

  /** The messages that an expansion asks for by itself: notices of errors, and the names of months
    * and days.
    */
  val MessageKeys: Vector[String] =
    (Notices.Keys ++ Times.Keys ++ CiteMessages.Keys ++ StyleMessages.Keys ++ MapMessages.Keys
      ++ CoordinateMessages.Keys ++ IndicatorMessages.Keys ++ ImageMapMessages.Keys
      ++ MathMessages.Keys ++ ScanMessages.Keys
      :+ "blanknamespace").sorted

  /** Whether the wiki `wikiId` of Wikimedia (`wikiid` among the general facts of `meta=siteinfo`,
    * `arwiki`) writes numbers with the digits of its language.
    */
  def ownDigitsOn(wikiId: String): Boolean = !PlainDigits(wikiId)

  /** `wgTranslateNumerals` in Wikimedia's `InitialiseSettings.php` on 2026-12-30. */
  private val PlainDigits = Set(
    "arwiki",
    "arwikibooks",
    "arwikinews",
    "arwikiquote",
    "arwikisource",
    "arwikiversity",
    "arwiktionary",
    "aswiki",
    "bhwiki",
    "hiwiki",
    "hiwikiversity",
    "kswiki",
    "lowiki",
    "mlwiki",
    "sdwiki",
    "tewiki",
    "tewikibooks",
    "tewikiquote",
    "tewiktionary"
  )
