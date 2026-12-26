package ua.org.wikimedia.mediawiki4s.modules

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.title
import ua.org.wikimedia.mediawiki4s.title.SiteInfo.{Extension, General, Interwiki, NamespaceAlias}
import ua.org.wikimedia.mediawiki4s.title.{MarkupWords, Namespace, NamespaceInfo, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.TemporaryNames

/** The parameters of `meta=siteinfo`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Siteinfo
  */
export generated.SiteInfoParams

/** Response tier: fixed (`title.SiteInfo`). */
object SiteInfo:

  val DefaultProps: Seq[String] =
    Seq("general", "namespaces", "namespacealiases", "interwikimap", "extensions")

  def apply(params: SiteInfoParams): ApiCall[title.SiteInfo] =
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      read(response.body("query").obj)
    }

  def apply(): ApiCall[title.SiteInfo] = apply(
    SiteInfoParams().param("siprop", Multi(DefaultProps))
  )

  /** How the wiki names its temporary accounts (`siprop=autocreatetempuser`):
    * `ApiQuerySiteinfo::appendAutoCreateTempUser` gives the patterns of a wiki that has such
    * accounts or had them, as `matchPatterns` since MediaWiki 1.43. 1.41 and 1.42 give them as
    * `matchPattern`, one or several, and only while the wiki makes such accounts. A wiki without
    * them, and one before 1.41, which does not know the value and answers with a warning, gives
    * `TemporaryNames.None`.
    */
  def temporaryNames(): ApiCall[TemporaryNames] =
    val params = SiteInfoParams().prop(SiteInfoParams.Prop.Autocreatetempuser)
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      val patterns = for
        query <- response.body.obj.get("query")
        section <- query.obj.get("autocreatetempuser")
        listed <- section.obj.get("matchPatterns").orElse(section.obj.get("matchPattern"))
      yield listed match
        case ujson.Str(only) => Vector(only)
        case several         => several.arr.map(_.str).toVector
      patterns.fold(TemporaryNames.None)(TemporaryNames(_))
    }

  /** The words of the wiki's markup (`siprop=extensiontags|functionhooks|variables|protocols|
    * magicwords`). A function or a variable is every alias of the magic word of its name, without
    * the closing colon that a function's may have, or, when the wiki lists no such magic word, its
    * name in any case. A section the answer lacks is empty. A malformed magic word fails with an
    * `IllegalArgumentException` that names it.
    */
  def markupWords(): ApiCall[MarkupWords] =
    val params = SiteInfoParams().prop(
      SiteInfoParams.Prop.Extensiontags,
      SiteInfoParams.Prop.Functionhooks,
      SiteInfoParams.Prop.Variables,
      SiteInfoParams.Prop.Protocols,
      SiteInfoParams.Prop.Magicwords
    )
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      readMarkupWords(response.body.obj.get("query").fold(ujson.Obj())(q => ujson.Obj(q.obj)))
    }

  private def readMarkupWords(query: ujson.Obj): MarkupWords =
    def strings(name: String): Vector[String] =
      query.value.get(name).fold(Vector.empty)(_.arr.toVector.map(_.str))
    val magicWords = arraySection(query, "magicwords") { (i, w) =>
      entry("magicwords", w.objOpt.flatMap(_.get("name")).flatMap(_.strOpt).getOrElse(s"#$i")) {
        val caseSensitive = bool(w.obj, "case-sensitive")
        w("name").str -> w("aliases").arr.toVector.map(a => MarkupWords.Word(a.str, caseSensitive))
      }
    }.toMap
    def words(section: String): Vector[MarkupWords.Word] =
      strings(section).flatMap { name =>
        magicWords.getOrElse(name, Vector(MarkupWords.Word(name, caseSensitive = false)))
      }
    MarkupWords(
      extensionTags = strings("extensiontags")
        .map(_.stripPrefix("<").stripSuffix(">").toLowerCase(Locale.ROOT))
        .toSet,
      functions = words("functionhooks").map(w => w.copy(text = w.text.stripSuffix(":"))).toSet,
      variables = words("variables").toSet,
      protocols = strings("protocols")
    )

  /** `query` is the `query` object of a `meta=siteinfo` response. `general` is required (a missing
    * one is a `NoSuchElementException`); a section that was not requested is empty. A malformed
    * entry fails with an `IllegalArgumentException` that names the section and the entry.
    */
  private[mediawiki4s] def read(query: ujson.Obj): title.SiteInfo =
    val general = query("general").obj
    title.SiteInfo(
      readGeneral(general),
      section(query, "namespaces") { ns =>
        ns.value.toVector.map((key, v) => entry("namespaces", key)(readNamespace(v.obj)))
      }.sortBy(_.id),
      arraySection(query, "namespacealiases") { (i, a) =>
        entry(
          "namespacealiases",
          a.objOpt.flatMap(_.get("alias")).flatMap(_.strOpt).getOrElse(s"#$i")
        ) {
          NamespaceAlias(Namespace(a("id").num.toInt), a("alias").str)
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
      mainpage = PageTitle(required("mainpage")),
      base = required("base"),
      generator = required("generator"),
      caseRule = NamespaceInfo.Case.fromWire(required("case")),
      lang = required("lang"),
      server = required("server"),
      articlepath = required("articlepath"),
      scriptpath = required("scriptpath"),
      wikiid = required("wikiid"),
      maxuploadsize = long(g, "maxuploadsize"),
      minuploadchunksize = long(g, "minuploadchunksize").getOrElse(
        throw IllegalArgumentException("siteinfo general: 'minuploadchunksize' is missing")
      )
    )

  private def readNamespace(n: ujson.Obj): NamespaceInfo =
    NamespaceInfo(
      id = Namespace(n("id").num.toInt),
      name = n("name").str,
      canonical = str(n, "canonical"),
      caseRule = NamespaceInfo.Case.fromWire(n("case").str),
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
