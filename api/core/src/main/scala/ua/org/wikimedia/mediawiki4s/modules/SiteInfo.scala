package ua.org.wikimedia.mediawiki4s.modules

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.title
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.title.SiteInfo.{
  Extension,
  ExtraLanguage,
  General,
  Interwiki,
  NamespaceAlias
}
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
    * magicwords|doubleunderscores`). A function or a variable is every alias of the magic word of
    * its name, a function's with the `#` that a call needs and without a closing colon, or, when
    * the wiki lists no such magic word, its name in any case. Whether a call needs the `#` no wiki
    * tells: a function that the library does not know has its words both with it and without. A
    * section the answer lacks is empty. A malformed magic word fails with an
    * `IllegalArgumentException` that names it.
    */
  def markupWords(): ApiCall[MarkupWords] =
    val params = SiteInfoParams().prop(
      SiteInfoParams.Prop.Extensiontags,
      SiteInfoParams.Prop.Functionhooks,
      SiteInfoParams.Prop.Variables,
      SiteInfoParams.Prop.Protocols,
      SiteInfoParams.Prop.Magicwords,
      SiteInfoParams.Prop.Doubleunderscores
    )
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      readMarkupWords(response.body.obj.get("query").fold(ujson.Obj())(q => ujson.Obj(q.obj)))
    }

  private[mediawiki4s] def readMarkupWords(query: ujson.Obj): MarkupWords =
    def strings(name: String): Vector[String] =
      query.value.get(name).fold(Vector.empty)(_.arr.toVector.map(_.str))
    val magicWords = arraySection(query, "magicwords") { (i, w) =>
      entry("magicwords", w.objOpt.flatMap(_.get("name")).flatMap(_.strOpt).getOrElse(s"#$i")) {
        val caseSensitive = bool(w.obj, "case-sensitive")
        w("name").str -> w("aliases").arr.toVector.map(a => MarkupWords.Word(a.str, caseSensitive))
      }
    }.toMap
    val functions = strings("functionhooks")
    val variables = strings("variables")
    MarkupWords(
      extensionTags = strings("extensiontags")
        .map(_.stripPrefix("<").stripSuffix(">").toLowerCase(Locale.ROOT))
        .toSet,
      functions = functions.map(name => name -> functionWords(magicWords, name).toSet).toMap,
      variables = variables.map(name => name -> wordsOf(magicWords, name).toSet).toMap,
      others = (magicWords -- functions -- variables).view.mapValues(_.toSet).toMap,
      protocols = strings("protocols"),
      switches = strings("doubleunderscores").toSet
    )

  /** What the wiki decides about links (`siprop=general|interwikimap`). A wiki that does not tell
    * of its magic links has them all, as MediaWiki had before one could switch them off. A trail or
    * a charset of prefixes that [[title.LinkRules]] does not read fails the call.
    */
  def linkRules(): ApiCall[LinkRules] =
    val params =
      SiteInfoParams().prop(SiteInfoParams.Prop.General, SiteInfoParams.Prop.Interwikimap)
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      readLinkRules(ujson.Obj(response.body("query").obj))
    }

  private[mediawiki4s] def readLinkRules(query: ujson.Obj): LinkRules =
    val general = ujson.Obj(query("general").obj)
    def listed(key: String) = present(general, key).fold(Vector.empty)(_.arr.toVector)
    LinkRules(
      trail = requiredStr(general, "linktrail"),
      prefixCharset = str(general, "linkprefixcharset").getOrElse(""),
      otherWikis = arraySection(query, "interwikimap") { (_, w) =>
        val url = w("url").str
        w("prefix").str -> LinkRules.OtherWiki(
          url = if bool(w.obj, "protorel") then Interwiki.withoutProtocol(url) else url,
          isLocal = bool(w.obj, "local"),
          isThisWiki = bool(w.obj, "localinterwiki"),
          isLanguage = w.obj.contains("language") || bool(w.obj, "extralanglink")
        )
      }.toMap,
      magicLinks = present(general, "magiclinks").fold(MagicLinks)(
        _.obj.collect { case (name, on) if on.bool => name }.toSet
      ),
      noFollow = present(general, "nofollowlinks").forall(_.bool),
      noFollowNamespaces = listed("nofollownsexceptions").map(id => Namespace(id.num.toInt)).toSet,
      noFollowDomains = listed("nofollowdomainexceptions").map(_.str)
    )

  /** What the wiki calls its special pages (`siprop=general|specialpagealiases`), those with other
    * names than their own.
    */
  def specialPages(): ApiCall[SpecialPages] =
    val params =
      SiteInfoParams().prop(SiteInfoParams.Prop.General, SiteInfoParams.Prop.Specialpagealiases)
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      readSpecialPages(ujson.Obj(response.body("query").obj))
    }

  private[mediawiki4s] def readSpecialPages(query: ujson.Obj): SpecialPages =
    SpecialPages(
      arraySection(query, "specialpagealiases") { (i, page) =>
        entry(
          "specialpagealiases",
          page.objOpt.flatMap(_.get("realname")).flatMap(_.strOpt).getOrElse(s"#$i")
        )(SpecialPages.Page(page("realname").str, page("aliases").arr.toVector.map(_.str)))
      },
      requiredStr(ujson.Obj(query("general").obj), "lang")
    )

  /** What the wiki counts (`siprop=statistics|usergroups`), as its database has it now or had it
    * some hours ago. A number that the answer lacks fails the call.
    */
  def numbers(): ApiCall[title.SiteInfo.Numbers] =
    val params = SiteInfoParams()
      .prop(SiteInfoParams.Prop.Statistics, SiteInfoParams.Prop.Usergroups)
      .numberingroup()
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      readNumbers(ujson.Obj(response.body("query").obj))
    }

  private[mediawiki4s] def readNumbers(query: ujson.Obj): title.SiteInfo.Numbers =
    val counted = query("statistics").obj
    def number(key: String): Long =
      long(counted, key)
        .getOrElse(throw IllegalArgumentException(s"siteinfo statistics: '$key' is missing"))
    title.SiteInfo.Numbers(
      pages = number("pages"),
      articles = number("articles"),
      edits = number("edits"),
      files = number("images"),
      users = number("users"),
      activeUsers = number("activeusers"),
      admins = number("admins"),
      inGroups = arraySection(query, "usergroups") { (i, group) =>
        entry("usergroups", s"#$i")(group("name").str -> long(group.obj, "number"))
      }.collect { case (name, Some(number)) => name -> number }.toMap
    )

  private val MagicLinks = Set("ISBN", "PMID", "RFC")

  private type MagicWords = Map[String, Vector[MarkupWords.Word]]

  private def wordsOf(magicWords: MagicWords, name: String): Vector[MarkupWords.Word] =
    magicWords.getOrElse(name, Vector(MarkupWords.Word(name, caseSensitive = false)))

  /** The words of the function `name` as `Parser::setFunctionHook` registers them. */
  private def functionWords(magicWords: MagicWords, name: String): Vector[MarkupWords.Word] =
    for
      word <- wordsOf(magicWords, name)
      called = word.text.stripSuffix(":").stripSuffix("\uff1a")
      text <-
        if called.startsWith("#") || FunctionsWithoutHash(name) then Vector(called)
        else if FunctionsWithHash(name) then Vector(s"#$called")
        else Vector(s"#$called", called)
    yield word.copy(text = text)

  /** The functions that a page calls without a `#`, by their names in `functionhooks`. No wiki
    * tells them, so this list and the next one are kept by hand: what ten of Wikimedia's wikis
    * answered on 2026-12-26, and eleven on 2026-12-30, when every word was called in both ways.
    * `MarkupWordsIntegrationSpec` asks two of them again. `pagesinnamespace` is from
    * `CoreParserFunctions` of 1.47, since Wikimedia has it switched off.
    */
  private val FunctionsWithoutHash: Set[String] =
    """anchorencode basepagename basepagenamee bidi canonicalurl canonicalurle cascadingsources
      |categorysort defaultsort displaytitle filepath formatnum fullpagename fullpagenamee
      |fullurl fullurle gender grammar int lc lcfirst localurl localurle namespace namespacee
      |namespacenumber noexternallanglinks ns nse numberingroup numberofactiveusers
      |numberofadmins numberofarticles numberofedits numberoffiles numberofpages numberofusers
      |PAGEBANNER padleft padright pageid pagename pagenamee pagesincategory pagesinnamespace pagesize pendingchangelevel
      |plural protectionexpiry protectionlevel revisionday revisionday2 revisionid
      |revisionmonth revisionmonth1 revisiontimestamp revisionuser revisionyear rootpagename
      |rootpagenamee shortdesc subjectpagename subjectpagenamee subjectspace subjectspacee
      |subpagename subpagenamee talkpagename talkpagenamee talkspace talkspacee uc ucfirst
      |urlencode""".stripMargin.split("\\s+").toSet

  /** Those that need the `#`. */
  private val FunctionsWithHash: Set[String] =
    """assessment babel bcp47 calendar categorytree chart commaSeparatedList contentmodel
      |coordinates dd2dms deg2dd dir expr formal formatdate geoLink if ifeq iferror ifexist ifexpr
      |insider interlanguagelink interwikilink invoke isbn isin language lqtpagelimit lst lsth lstx
      |mentor property rel2abs related special speciale statements switch tag target time timef timefl
      |timel titleparts translation uic useliquidthreads""".stripMargin.split("\\s+").toSet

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
            str(w.obj, "language"),
            protocolRelative = bool(w.obj, "protorel"),
            transcludable = bool(w.obj, "trans"),
            currentWiki = bool(w.obj, "localinterwiki"),
            extraLanguage = Option.when(bool(w.obj, "extralanglink"))(
              ExtraLanguage(str(w.obj, "linktext"), str(w.obj, "sitename"))
            )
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
      ),
      miserMode = bool(g, "misermode"),
      timezone = str(g, "timezone").getOrElse("UTC")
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
