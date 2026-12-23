package ua.org.wikimedia.mediawiki4s.title

/** What a wiki says about itself: the facts a title parser needs (namespaces, aliases, interwiki
  * prefixes) and a few more, as a `meta=siteinfo` response gives them (`core`'s `modules.SiteInfo`
  * reads it).
  */
final case class SiteInfo(
    general: SiteInfo.General,
    namespaces: Vector[Namespace],
    namespaceAliases: Vector[SiteInfo.NamespaceAlias],
    interwikiMap: Vector[SiteInfo.Interwiki],
    extensions: Vector[SiteInfo.Extension]
)

object SiteInfo:

  final case class General(
      sitename: String,
      mainpage: String,
      base: String,
      generator: String,
      caseRule: Namespace.Case,
      lang: String,
      server: Option[String],
      articlepath: Option[String],
      scriptpath: Option[String],
      wikiid: Option[String],
      maxuploadsize: Option[Long],
      minuploadchunksize: Option[Long]
  ):
    /** `MediaWiki 1.43.0` gives `(1, 43)`; a generator in another form gives `None`. */
    def mediaWikiVersion: Option[(Int, Int)] =
      generator match
        case General.Version(major, minor) => Some((major.toInt, minor.toInt))
        case _                             => None

  object General:
    private val Version = """^MediaWiki (\d+)\.(\d+)""".r.unanchored

  final case class NamespaceAlias(id: Int, alias: String)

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
