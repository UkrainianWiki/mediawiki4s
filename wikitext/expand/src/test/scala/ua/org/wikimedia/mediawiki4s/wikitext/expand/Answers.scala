package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime, ZoneId, ZoneOffset}
import java.time.format.DateTimeFormatter

import scala.io.Source
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.title.{FileRepository, FileRules, LinkRules, TitleCodec}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** A page and what MediaWiki 1.47 made of it. */
final case class Answer(
    page: PageCase,
    expanded: String,
    defaultSort: Option[String],
    displayTitle: Option[String],
    coordinates: Option[SavedCoordinates] = None
)

/** The first coordinates of a page, and how many it has in all. */
final case class SavedCoordinates(first: Vector[Coordinates], count: Int)

object SavedCoordinates:

  /** Those of a line that `scripts/wikitext-truth.sh` wrote of a wiki with GeoData. */
  def of(json: ujson.Value): Option[SavedCoordinates] =
    json.obj
      .get("coordinates")
      .map: all =>
        SavedCoordinates(all.arr.map(one).toVector, json("allCoordinates").num.toInt)

  private def one(json: ujson.Value): Coordinates =
    def text(key: String): Option[String] = json.obj.get(key).map(_.str)
    Coordinates(
      json("lat").num,
      json("lon").num,
      json("globe").str,
      json("primary").bool,
      json("dim").num.toLong,
      text("type"),
      text("name"),
      text("country"),
      text("region")
    )

/** What `scripts/wikitext-truth.sh` wrote: the wiki, the time of its expansions, and the pages. */
final case class Answers(
    site: ExpansionSite,
    links: LinkRules,
    at: Instant,
    pages: Vector[Answer]
)

object Answers:

  /** Those of the Ukrainian wiki. */
  lazy val saved: Answers = savedIn("/expansions/mediawiki-1.47.jsonl")

  /** Those of the English one. */
  lazy val savedInEnglish: Answers = savedIn("/expansions/mediawiki-1.47-en.jsonl")

  /** Of the Ukrainian wiki too: pages that give themselves a title. */
  lazy val savedTitles: Answers = savedIn("/expansions/display-titles.jsonl")

  /** Of a Ukrainian and of an English wiki with GeoData. */
  lazy val savedCoordinates: Answers = savedIn("/expansions/coordinates.jsonl")
  lazy val savedCoordinatesInEnglish: Answers = savedIn("/expansions/coordinates-en.jsonl")

  /** Of a Ukrainian wiki with the functions that write nothing. */
  lazy val savedSilent: Answers = savedIn("/expansions/silent.jsonl")

  /** Of a Ukrainian wiki whose messages a page asks for. */
  lazy val savedMessages: Answers = savedIn("/expansions/messages.jsonl")

  /** Of a Ukrainian and of an English wiki: pages that tell the sizes of others. */
  lazy val savedSizes: Answers = savedIn("/expansions/sizes.jsonl")
  lazy val savedSizesInEnglish: Answers = savedIn("/expansions/sizes-en.jsonl")

  /** Dates written in another order, of a Ukrainian and of an English wiki. */
  lazy val savedDateForms: Answers = savedIn("/expansions/date-forms.jsonl")
  lazy val savedDateFormsInEnglish: Answers = savedIn("/expansions/date-forms-en.jsonl")

  /** Of a Ukrainian wiki: what pages tell of protections, of revisions and of the wiki's numbers.
    */
  lazy val savedProtections: Answers = savedIn("/expansions/protection.jsonl")
  lazy val savedRevisions: Answers = savedIn("/expansions/revisions.jsonl")
  lazy val savedNumbers: Answers = savedIn("/expansions/numbers-of-wiki.jsonl")

  /** Of a Ukrainian wiki: pages that tell how many pages categories have. */
  lazy val savedCategories: Answers = savedIn("/expansions/categories.jsonl")

  /** Of a Ukrainian wiki: pages with the addresses of files. */
  lazy val savedFileAddresses: Answers = savedIn("/expansions/file-paths.jsonl")

  /** Of wikis in five languages with LabeledSectionTransclusion: pages that put in parts of others.
    */
  lazy val savedSections: Answers = savedIn("/expansions/sections.jsonl")
  lazy val savedSectionsInGerman: Answers = savedIn("/expansions/sections-de.jsonl")
  lazy val savedSectionsInHebrew: Answers = savedIn("/expansions/sections-he.jsonl")
  lazy val savedSectionsInPortuguese: Answers = savedIn("/expansions/sections-pt.jsonl")
  lazy val savedSectionsInEnglish: Answers = savedIn("/expansions/sections-en.jsonl")

  /** The settings of the wiki of `scripts/wikitext-truth.sh`. Its page for uploads has a name in
    * the wiki's language.
    */
  val Files: FileRules = FileRules(
    Vector("local", "shared")
      .map: name =>
        val url = s"https://upload.example.org/$name"
        name -> FileRepository(url, s"$url/thumb")
      .toMap,
    defaultWidth = 250,
    FileRules.LargestDrawing,
    Some(
      "/w/index.php?title=%D0%A1%D0%BF%D0%B5%D1%86%D1%96%D0%B0%D0%BB%D1%8C%D0%BD%D0%B0:" +
        "%D0%97%D0%B0%D0%B2%D0%B0%D0%BD%D1%82%D0%B0%D0%B6%D0%B5%D0%BD%D0%BD%D1%8F"
    )
  )

  def savedIn(file: String): Answers =
    Using.resource(getClass.getResourceAsStream(file)): in =>
      read(Source.fromInputStream(in, UTF_8.name).getLines())

  def read(lines: Iterator[String]): Answers =
    val wiki = ujson.read(lines.next()).obj
    val at = LocalDateTime
      .parse(wiki("time").str, DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
      .toInstant(ZoneOffset.UTC)
    val links = modules.SiteInfo.readLinkRules(ujson.Obj.from(wiki("query").obj))
    Answers(siteOf(wiki), links, at, lines.map(answer).toVector)

  private def siteOf(wiki: collection.Map[String, ujson.Value]): ExpansionSite =
    val query = ujson.Obj.from(wiki("query").obj)
    query.obj("extensions") = ujson.Arr()
    val site = modules.SiteInfo.read(query)
    ExpansionSite(
      site.general,
      WikiSyntax.of(TitleCodec(site), modules.SiteInfo.readMarkupWords(query)),
      wiki("messages").obj.view.mapValues(_.str).toMap,
      ZoneId.of(wiki("zone").str),
      Some(site.interwikiMap),
      query.obj.get("specialpagealiases").map(_ => modules.SiteInfo.readSpecialPages(query)),
      ownDigits = true,
      files = Some(Files)
    )

  private def answer(line: String): Answer =
    val json = ujson.read(line)
    Answer(
      PageCase.of(json),
      json("expanded").str,
      json("defaultSort").strOpt,
      json("displayTitle").strOpt,
      SavedCoordinates.of(json)
    )
