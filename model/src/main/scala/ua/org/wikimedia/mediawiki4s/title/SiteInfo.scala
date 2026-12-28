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
    * which is null for an array without `'*'`: so it is an `Option`, `None` for null. In `miserMode`
    * the wiki spares its database, as Wikimedia's do.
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
      miserMode: Boolean
  ):
    /** `MediaWiki 1.43.0` gives `(1, 43)`; a generator in another form gives `None`. */
    def mediaWikiVersion: Option[(Int, Int)] =
      generator match
        case General.Version(major, minor) => Some((major.toInt, minor.toInt))
        case _                             => None

  object General:
    private val Version = """^MediaWiki (\d+)\.(\d+)""".r.unanchored

  final case class NamespaceAlias(id: Namespace, alias: String)

  final case class Interwiki(prefix: String, url: String, local: Boolean, language: Option[String])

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
