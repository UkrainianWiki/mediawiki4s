package ua.org.wikimedia.mediawiki4s.title

/** What a wiki says about itself: the facts a title parser needs (namespaces, aliases, interwiki
  * prefixes) and a few more. Built from the `query` object of a `meta=siteinfo` response.
  */
final case class SiteInfo(
    general: SiteInfo.General,
    namespaces: Vector[Namespace],
    namespaceAliases: Vector[SiteInfo.NamespaceAlias],
    interwikiMap: Vector[SiteInfo.Interwiki],
    extensions: Vector[SiteInfo.Extension]
)

object SiteInfo:

  /** `raw` is the whole `general` object. */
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
      minuploadchunksize: Option[Long],
      raw: ujson.Obj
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

  /** `query` is the `query` object of a `meta=siteinfo` response. `general` is required (a missing
    * one is a `NoSuchElementException`); a section that was not requested is empty. A malformed
    * entry fails with an `IllegalArgumentException` that names the section and the entry.
    */
  private[mediawiki4s] def fromJson(query: ujson.Obj): SiteInfo =
    val general = query("general").obj
    SiteInfo(
      readGeneral(general),
      section(query, "namespaces") { ns =>
        ns.value.toVector.map((key, v) => entry("namespaces", key)(readNamespace(v.obj)))
      }.sortBy(_.id),
      arraySection(query, "namespacealiases") { (i, a) =>
        entry(
          "namespacealiases",
          a.objOpt.flatMap(_.get("alias")).flatMap(_.strOpt).getOrElse(s"#$i")
        ) {
          NamespaceAlias(a("id").num.toInt, a("alias").str)
        }
      },
      arraySection(query, "interwikimap") { (i, w) =>
        entry(
          "interwikimap",
          w.objOpt.flatMap(_.get("prefix")).flatMap(_.strOpt).getOrElse(s"#$i")
        ) {
          Interwiki(
            w("prefix").str,
            w("url").str,
            bool(w.obj, "local"),
            str(w.obj, "language")
          )
        }
      },
      arraySection(query, "extensions") { (i, e) =>
        entry("extensions", e.objOpt.flatMap(_.get("name")).flatMap(_.strOpt).getOrElse(s"#$i")) {
          val o = e.obj
          Extension(str(o, "name"), requiredStr(o, "type"), str(o, "version"), str(o, "url"))
        }
      }
    )

  private def readGeneral(g: ujson.Obj): General =
    def required(key: String): String =
      try g(key).str
      catch
        case e: Exception =>
          throw IllegalArgumentException(s"siteinfo general: '$key' is missing or not a string", e)
    General(
      sitename = required("sitename"),
      mainpage = required("mainpage"),
      base = required("base"),
      generator = required("generator"),
      caseRule = Namespace.Case.fromWire(required("case")),
      lang = required("lang"),
      server = str(g, "server"),
      articlepath = str(g, "articlepath"),
      scriptpath = str(g, "scriptpath"),
      wikiid = str(g, "wikiid"),
      maxuploadsize = long(g, "maxuploadsize"),
      minuploadchunksize = long(g, "minuploadchunksize"),
      raw = g
    )

  private def readNamespace(n: ujson.Obj): Namespace =
    Namespace(
      id = n("id").num.toInt,
      name = n("name").str,
      canonical = str(n, "canonical"),
      caseRule = Namespace.Case.fromWire(n("case").str),
      subpages = bool(n, "subpages"),
      content = bool(n, "content")
    )

  private def entry[A](section: String, key: String)(read: => A): A =
    try read
    catch
      case e: Exception =>
        throw IllegalArgumentException(s"siteinfo $section entry '$key': ${e.getMessage}", e)

  private def section[A](query: ujson.Obj, name: String)(read: ujson.Obj => Vector[A]): Vector[A] =
    query.value.get(name) match
      case Some(o: ujson.Obj) => read(o)
      case _                  => Vector.empty

  private def arraySection[A](query: ujson.Obj, name: String)(
      read: (Int, ujson.Value) => A
  ): Vector[A] =
    query.value.get(name) match
      case Some(a: ujson.Arr) => a.value.toVector.zipWithIndex.map((v, i) => read(i, v))
      case _                  => Vector.empty

  private def present(o: ujson.Obj, key: String): Option[ujson.Value] =
    o.value.get(key).filter(_ != ujson.Null)

  private def str(o: ujson.Obj, key: String): Option[String] = present(o, key).map(_.str)

  private def requiredStr(o: ujson.Obj, key: String): String =
    present(o, key)
      .flatMap(_.strOpt)
      .getOrElse(throw IllegalArgumentException(s"'$key' is missing or not a string"))

  private def long(o: ujson.Obj, key: String): Option[Long] = present(o, key).map(_.num.toLong)

  private def bool(o: ujson.Obj, key: String): Boolean = present(o, key).exists(_.bool)
