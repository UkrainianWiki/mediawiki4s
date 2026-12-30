package ua.org.wikimedia.mediawiki4s.title

/** What a wiki says about itself: the facts a title parser needs (namespaces, aliases, interwiki
  * prefixes) and a few more, as a `meta=siteinfo` response gives them (`core`'s `modules.SiteInfo`
  * reads it).
  */
final case class SiteInfo(
    general: SiteInfo.General,
    namespaces: Vector[NamespaceInfo],
    namespaceAliases: Vector[SiteInfo.NamespaceAlias],
    interwikiMap: Vector[SiteInfo.Interwiki],
    extensions: Vector[SiteInfo.Extension]
)

object SiteInfo:

  /** The `general` section. `server`, `articlepath`, `scriptpath`, `wikiid` and
    * `minuploadchunksize` are written for every wiki by `ApiQuerySiteinfo::appendGeneralInfo`
    * (REL1_35 to master), so they are plain. `maxuploadsize` is written always too, but
    * `UploadBase::getMaxUploadSize` returns `$wgMaxUploadSize['*']` when that setting is an array,
    * which is null for an array without `'*'`: so it is an `Option`, `None` for null. In
    * `miserMode` the wiki spares its database, as Wikimedia's do; `timezone` is the name of its
    * zone, `Europe/Kyiv` or `UTC`.
    */
  final case class General(
      sitename: String,
      mainpage: PageTitle,
      base: String,
      generator: String,
      caseRule: NamespaceInfo.Case,
      lang: String,
      server: String,
      articlepath: String,
      scriptpath: String,
      wikiid: String,
      maxuploadsize: Option[Long],
      minuploadchunksize: Long,
      miserMode: Boolean,
      timezone: String
  ):
    /** `MediaWiki 1.43.0` gives `(1, 43)`; a generator in another form gives `None`. */
    def mediaWikiVersion: Option[(Int, Int)] =
      generator match
        case General.Version(major, minor) => Some((major.toInt, minor.toInt))
        case _                             => None

  object General:
    private val Version = """^MediaWiki (\d+)\.(\d+)""".r.unanchored

  final case class NamespaceAlias(id: Namespace, alias: String)

  /** A prefix of `interwikimap`.
    *
    * @param url
    *   the address of a page there, with `$1` for its name; the wiki writes the protocol of the
    *   request before one that has none
    * @param local
    *   whether that wiki is of the same group as this one
    * @param language
    *   the name of the language, for a prefix of one
    * @param protocolRelative
    *   whether the wiki keeps the address without a protocol
    * @param transcludable
    *   whether a page there may be put into one here (`iw_trans`)
    * @param currentWiki
    *   whether the prefix leads to this wiki
    * @param extraLanguage
    *   what a prefix that is no language but is shown among them is called
    */
  final case class Interwiki(
      prefix: String,
      url: String,
      local: Boolean,
      language: Option[String],
      protocolRelative: Boolean,
      transcludable: Boolean,
      currentWiki: Boolean,
      extraLanguage: Option[ExtraLanguage]
  ):

    /** The address as the wiki keeps it and writes it in links: from `//` on when it has no
      * protocol.
      */
    def ownUrl: String = if protocolRelative then Interwiki.withoutProtocol(url) else url

  object Interwiki:

    private[mediawiki4s] def withoutProtocol(url: String): String =
      url.stripPrefix("https:").stripPrefix("http:")

    /** One of which no more is known: another wiki, whose address has a protocol. */
    def apply(prefix: String, url: String, local: Boolean, language: Option[String]): Interwiki =
      Interwiki(
        prefix,
        url,
        local,
        language,
        protocolRelative = false,
        transcludable = false,
        currentWiki = false,
        extraLanguage = None
      )

  /** The word for a link of `$wgExtraInterlanguageLinkPrefixes` and what the wiki there is called,
    * when the wiki has these messages.
    */
  final case class ExtraLanguage(text: Option[String], siteName: Option[String])

  /** What a wiki counts.
    *
    * @param articles
    *   the pages that the wiki counts as articles
    * @param inGroups
    *   the members of each group of accounts, by its name, as the API counts them: for `user` all
    *   accounts, though `{{NUMBERINGROUP:user}}` is 0; a group that a reader or an account is in by
    *   itself (`*`, `autoconfirmed`) has no number
    */
  final case class Numbers(
      pages: Long,
      articles: Long,
      edits: Long,
      files: Long,
      users: Long,
      activeUsers: Long,
      admins: Long,
      inGroups: Map[String, Long]
  )

  /** An entry of `extensions`.
    *
    * @param type
    *   the kind of extension (`media`, `skin`, `specialpage`, `parserhook`, `other`, …); the server
    *   starts every entry with it (`ApiQuerySiteinfo::appendExtensions`: `[ 'type' => $type ]`), so
    *   an entry without it fails to decode. `name`, `version` and `url` are sent only when the
    *   extension declares them.
    */
  final case class Extension(
      name: Option[String],
      `type`: String,
      version: Option[String],
      url: Option[String]
  )
