package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.collection.mutable
import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, FileRules, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  Answers,
  Limits,
  Marks,
  PageCase,
  PageState,
  SavedCoordinates,
  ScanJoins,
  ScansOf
}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{EntityTexts, Wikidata, WikidataSettings}

/** A page, and its HTML and its headings as MediaWiki gives them. */
final case class HtmlCase(
    page: PageCase,
    html: String,
    headings: Vector[Heading],
    links: Recorded,
    hasMagicLinks: Boolean,
    references: ReferenceRules,
    styles: StyleRules,
    maps: Option[MapRules],
    formulas: Formula.Mode,
    revision: Option[RevisionId],
    beside: Beside
)

/** What a page tells that is not seen in it, `None` where the answers do not have it: its
  * indicators and its places.
  */
final case class Beside(
    indicators: Option[Vector[Indicator]],
    coordinates: Option[SavedCoordinates]
)

/** Where a page leads to: other pages, by their names in the order of the alphabet, pages in other
  * languages, categories with their sort keys, addresses and the files that it shows in the order
  * of the alphabet.
  */
final case class Recorded(
    pages: Vector[String],
    languages: Vector[(String, String, String)],
    categories: Map[String, String],
    web: Vector[String],
    files: Vector[String]
)

/** What `scripts/wikitext-truth.sh html` wrote: a wiki and its pages. */
final case class HtmlCases(
    wiki: Answers,
    pages: Vector[HtmlCase],
    modules: LuaModules
):

  /** One for each set of templates, messages and the wiki's settings. */
  private val renderers =
    mutable.HashMap.empty[
      (
          Map[String, String],
          Map[FileName, FileFacts],
          Map[String, Option[String]],
          Boolean,
          ReferenceRules,
          StyleRules,
          Option[MapRules],
          Set[PageTitle],
          Option[Map[PageTitle, ScansOf]],
          Map[PageTitle, String],
          ScanJoins,
          Formula.Mode
      ),
      HtmlRenderer
    ]

  /** A wiki that tells the names of its special pages needs no address of its page for uploads. */
  private val files =
    if wiki.site.specialPages.isEmpty then HtmlCases.Files
    else HtmlCases.Files.copy(uploadPage = None)

  /** Those of the messages of `page` that a wiki tells of itself. */
  private def changed(page: PageCase): Map[String, String] =
    page.messages.collect {
      case (key, Some(text)) if wiki.site.messages.contains(key) => key -> text
    }

  /** With Cite's own settings. */
  def ours(page: PageCase, hasMagicLinks: Boolean): Rendered =
    ours(page, hasMagicLinks, ReferenceRules.Default, StyleRules.Default)

  def ours(
      page: PageCase,
      hasMagicLinks: Boolean,
      references: ReferenceRules,
      styles: StyleRules
  ): Rendered = ours(page, hasMagicLinks, references, styles, None, None)

  def ours(
      page: PageCase,
      hasMagicLinks: Boolean,
      references: ReferenceRules,
      styles: StyleRules,
      maps: Option[MapRules],
      revision: Option[RevisionId],
      formulas: Formula.Mode = Formula.Mode.MathJax
  ): Rendered =
    val renderer = renderers.getOrElseUpdate(
      (
        page.pages,
        page.files,
        page.messages,
        hasMagicLinks,
        references,
        styles,
        maps,
        page.disambiguations,
        page.works,
        page.scanLanguages,
        page.scanJoins,
        formulas
      ), {
        val magic = if hasMagicLinks then Set("ISBN", "PMID", "RFC") else Set.empty[String]
        val rules = wiki.links.copy(magicLinks = magic)
        HtmlRenderer(
          wiki.site.copy(
            messages = wiki.site.messages ++ changed(page),
            scanJoins = page.scanJoins
          ),
          PageRules(rules, references, files, styles, maps, formulas),
          page.source(wiki.site.syntax),
          Limits.Default,
          modules
        )
      }
    )
    revision match
      case None           => renderer.render(PageTitle(page.title), page.text, wiki.at)
      case Some(revision) =>
        renderer.render(PageTitle(page.title), page.text, wiki.at, PageState.Saved(revision))

  def ours(one: HtmlCase): Rendered =
    ours(
      one.page,
      one.hasMagicLinks,
      one.references,
      one.styles,
      one.maps,
      one.revision,
      one.formulas
    )

  def difference(one: HtmlCase): Option[String] =
    val run = ours(one)
    if run.html != one.html then
      Some(s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n${one.html}\n--- ours\n${run.html}")
    else
      val ours = (run.headings, recorded(run), beside(run, one.beside))
      val theirs = (one.headings, one.links, one.beside)
      Option.when(ours != theirs)(
        s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n$theirs\n--- ours\n$ours"
      )

  /** What `run` tells of all that `asked` has. */
  private def beside(run: Rendered, asked: Beside): Beside = Beside(
    asked.indicators.map(_ => run.indicators),
    asked.coordinates.map: saved =>
      SavedCoordinates(run.coordinates.take(saved.first.size), run.coordinates.size)
  )

  private def recorded(page: Rendered): Recorded = Recorded(
    page.links.map(_.value).sorted,
    page.languageLinks.map(one => (one.prefix, one.title.value, one.section.getOrElse(""))),
    page.categories.map(one => one.name.value -> one.sortKey.getOrElse("")).toMap,
    page.webLinks.sorted,
    page.files.map(_.value).sorted
  )

object HtmlCases:

  /** The settings of the wiki of `scripts/wikitext-truth.sh`. */
  val Files: FileRules = Answers.Files

  /** The wiki of `scripts/wikitext-truth.sh` with maps, `Map` as it calls that page. */
  val Maps: MapRules = MapRules(
    "https://maps.example.org",
    Vector("osm-intl", "osm"),
    "wiki.example.org",
    "Спеціальна:Map"
  )

  /** The list of what is wrong with the data of a map, which ours leaves out. */
  private val MapErrors = "(?s)<ul class=\"mw-kartographer-error-log.*?</ul>".r

  /** The categories by which MediaWiki finds the pages with `RFC 1` and its like, and with errors
    * in footnotes, scripts, templates and highlighted code, with too many questions, or that ask
    * for a part that a page does not have.
    */
  private val OfTracking =
    "Сторінки з петлями шаблонів|Сторінки з математичними помилками|Сторінки з помилками відтворення математичних формул|Сторінки з некоректно вказаними координатами|Сторінки з помилками скриптів|Сторінки зі зламаними мапами|Сторінки, що використовують розширення Kartographer|Pages with broken maps|Pages using the Kartographer extension|Сторінки з помилками TemplateStyles|Pages with TemplateStyles errors|Сторінки, що посилаються на неіснуючі файли|Сторінки, де розмір зображення містить зайві літери px|Сторінки з помилками посилань|Pages with reference errors|Сторінки, які містять помилки підсвічення синтаксису|Сторінки, які використовують застарілі (атрибути «enclose»|теги «source»)|Сторінки з дуже великою кількістю викликів ресурсомістких функцій|WikidataPageBanner з невідомими параметрами|Сторінки, які включають неіснуючі розділи|Seiten, die nicht existierende Abschnitte einschließen|Включення сторінок, що звертаються до відсутніх сторінок Індексу|Transclusions that reference nonexistent index pages|Включення сторінок з недійсними атрибутами|Сторінки, що містять шаблон із кількома значеннями одного й того ж параметра|דפים שמכלילים קטעים שלא קיימים|Сторінки, що використовують магічні посилання.*|Pages using (ISBN|PMID|RFC) magic links".r

  /** Stands before the text of a heading in MediaWiki. */
  private val HeadingMark = "\u007f?'\"`UNIQ--h-[0-9]+--QINU`\"'\u007f?".r

  /** Those of the Ukrainian wiki. */
  lazy val saved: HtmlCases = savedIn("html/pages.jsonl")

  /** Pages of footnotes in the same wiki. */
  lazy val footnotes: HtmlCases = savedIn("html/references.jsonl")

  /** Pages of footnotes whose groups the wiki gives labels. */
  lazy val groupLabels: HtmlCases = savedIn("html/group-labels.jsonl")

  /** Pages of pictures. */
  lazy val pictures: HtmlCases = savedIn("html/files.jsonl")

  /** Pages with styles of templates. */
  lazy val styles: HtmlCases = savedIn("html/styles.jsonl")

  /** Pages with the addresses of files. */
  lazy val fileAddresses: HtmlCases = savedIn("html/file-paths.jsonl")

  /** Pages whose modules ask for styles. */
  lazy val moduleStyles: HtmlCases = savedIn("html/module-styles.jsonl")

  /** Pages with modules that place pictures by their sizes. */
  lazy val moduleFiles: HtmlCases = savedIn("html/module-files.jsonl")

  /** Pages whose modules read what stands in a `<nowiki>`. */
  lazy val moduleNowiki: HtmlCases = savedIn("html/module-nowiki.jsonl")

  /** Pages with maps. */
  lazy val maps: HtmlCases = savedIn("html/maps.jsonl")

  /** Those of an English wiki. */
  lazy val englishMaps: HtmlCases = savedIn("html/maps-en.jsonl")

  /** Pages with groups of maps and coloured numbers, in a wiki that has them. */
  lazy val groupedMaps: HtmlCases = savedIn("html/maps-groups.jsonl")

  /** The same pages in one that has not. */
  lazy val ungroupedMaps: HtmlCases = savedIn("html/maps-no-groups.jsonl")

  /** Pages with links to special pages, in a wiki that tells their names. */
  lazy val specialPages: HtmlCases = savedIn("html/special-pages.jsonl")

  /** Pages with indicators, some with coordinates. */
  lazy val indicators: HtmlCases = savedIn("html/indicators.jsonl")

  /** Pages of tables, for [[Outline]] too. */
  lazy val tables: HtmlCases = savedIn("html/tables.jsonl")

  /** Pages of lists. */
  lazy val lists: HtmlCases = savedIn("html/lists.jsonl")

  /** Pages of lists in poems and beside them, in a wiki that has these. */
  lazy val listsOfPoems: HtmlCases = savedIn("html/poem-lists.jsonl")

  /** Pages of links to the web. */
  lazy val webLinks: HtmlCases = savedIn("html/web-links.jsonl")

  /** Pages of tags of HTML. */
  lazy val tags: HtmlCases = savedIn("html/tags.jsonl")

  /** Pages with bold and italic texts. */
  lazy val emphasis: HtmlCases = savedIn("html/emphasis.jsonl")

  /** Pages with functions that write nothing. */
  lazy val silent: HtmlCases = savedIn("html/silent.jsonl")

  /** Pages with pictures whose parts are links. */
  lazy val imageMaps: HtmlCases = savedIn("html/image-maps.jsonl")

  /** Pages with formulas. */
  lazy val formulas: HtmlCases = savedIn("html/math.jsonl")

  /** Pages with formulas whose signs are linked by an item of Wikidata. */
  lazy val formulaLinks: HtmlCases = savedIn("html/math-links.jsonl")

  /** Pages of poems. */
  lazy val poems: HtmlCases = savedIn("html/poems.jsonl")

  /** Pages of poems with formulas. */
  lazy val poemsWithFormulas: HtmlCases = savedIn("html/poems-math.jsonl")

  /** Pages with links to pages of disambiguation. */
  lazy val disambiguation: HtmlCases = savedIn("html/disambiguation.jsonl")

  /** Pages whose text is known too. */
  lazy val extracts: HtmlCases = savedIn("html/extracts.jsonl")

  /** Code without a language that the wiki knows, or that it leaves without colours. */
  lazy val highlight: HtmlCases = savedIn("html/highlight.jsonl")

  /** Code in a language, which the wiki gives its colours. */
  lazy val highlightKnown: HtmlCases = savedIn("html/highlight-known.jsonl")

  /** Pages with parts of others, of a Ukrainian, a German and a Hebrew wiki. */
  lazy val sections: HtmlCases = savedIn("html/sections.jsonl")
  lazy val germanSections: HtmlCases = savedIn("html/sections-de.jsonl")
  lazy val hebrewSections: HtmlCases = savedIn("html/sections-he.jsonl")

  /** Pages with scans of works, of a Ukrainian, an English, a Persian, a Bengali and a Serbian
    * wiki, and of a Japanese and a Chinese one, which put nothing between two scans.
    */
  lazy val scans: HtmlCases = savedIn("html/scans.jsonl")
  lazy val englishScans: HtmlCases = savedIn("html/scans-en.jsonl")
  lazy val persianScans: HtmlCases = savedIn("html/scans-fa.jsonl")
  lazy val bengaliScans: HtmlCases = savedIn("html/scans-bn.jsonl")
  lazy val serbianScans: HtmlCases = savedIn("html/scans-sr.jsonl")
  lazy val japaneseScans: HtmlCases = savedIn("html/scans-ja.jsonl")
  lazy val chineseScans: HtmlCases = savedIn("html/scans-zh.jsonl")

  private def savedIn(file: String): HtmlCases =
    Using.resource(Source.fromResource(file)(using "UTF-8"))(in => read(in.getLines()))

  /** Reads a wiki and its pages. Between them may be a line with the items that the pages have. */
  def read(all: Iterator[String]): HtmlCases =
    val lines = all.buffered
    val wiki = Answers.read(Iterator(lines.next()))
    val entities =
      if lines.headOption.exists(_.startsWith("{\"entities\"")) then
        ujson.read(lines.next())("entities").arr.map(ujson.write(_)).toVector
      else Vector.empty
    val map = if wiki.site.general.lang == "en" then "Special:Map" else Maps.specialPage
    HtmlCases(wiki, lines.map(line => one(ujson.read(line), map)).toVector, modules(entities))

  private def modules(entities: Vector[String]): LuaModules =
    val site = "ukwiki"
    if entities.isEmpty then LuaModules()
    else
      val items = Wikidata(EntityTexts.of(entities, site), WikidataSettings.wikimedia(site))
      LuaModules().having(items)

  private def one(json: ujson.Value, specialMap: String): HtmlCase =
    val headings = json("headings").arr.toVector.map: heading =>
      Heading(heading(0).num.toInt, heading(1).str, heading(2).str)
    val languages = json("languages").arr.toVector.map(one => (one(0).str, one(1).str, one(2).str))
    val isWikimedia = json.obj.get("wikimedia").exists(_.bool)
    // The wiki that gave the answers has no footnotes in parts, as Wikimedia's wikis have.
    val references =
      if isWikimedia then ReferenceRules.Wikimedia.copy(inParts = false) else ReferenceRules.Default
    val styles = if isWikimedia then StyleRules.Wikimedia else StyleRules.Default
    val hasMagicLinks = json.obj.get("magicLinks").exists(_.bool)
    val written = json("categories").arr.filterNot(one => OfTracking.matches(one(0).str))
    // MediaWiki leaves its own marks in the keys.
    val categories =
      written
        .map(one => one(0).str -> Marks.removed(HeadingMark.replaceAllIn(one(1).str, "")))
        .toMap
    val links = Recorded(
      json("links").arr.toVector.map(_.str).sorted,
      languages,
      categories,
      json("web").arr.toVector.map(_.str).sorted,
      json("shown").arr.toVector.map(_.str).sorted
    )
    HtmlCase(
      PageCase.of(json),
      MapErrors.replaceAllIn(json("html").str, ""),
      headings,
      links,
      hasMagicLinks,
      references,
      styles,
      Option.when(json.obj.contains("maps")):
        val hasGroups = json.obj.contains("groups")
        Maps.copy(specialPage = specialMap, groups = hasGroups, markerColours = hasGroups)
      ,
      if json.obj.get("mathMode").exists(_.str == "native") then Formula.Mode.Native
      else Formula.Mode.MathJax,
      json.obj.get("revision").map(one => RevisionId(one.num.toLong)),
      Beside(
        json.obj
          .get("indicators")
          .map(_.arr.toVector.map(one => Indicator(one(0).str, one(1).str))),
        SavedCoordinates.of(json)
      )
    )

/** `WritePages {seed} {count} {file} [footnotes|pictures|galleries|styles|maps|indicators|imagemaps|poems|highlight]`:
  * writes random pages for `scripts/wikitext-truth.sh html`.
  */
object WritePages:

  def main(args: Array[String]): Unit =
    val (seed, count) = (args(0).toLong, args(1).toInt)
    val pages =
      args.lift(3) match
        case Some("footnotes")  => RandomPages.footnotes(seed, count)
        case Some("pictures")   => RandomPages.pictures(seed, count)
        case Some("galleries")  => RandomPages.galleries(seed, count)
        case Some("styles")     => RandomPages.styles(seed, count)
        case Some("maps")       => RandomPages.maps(seed, count)
        case Some("indicators") => RandomPages.indicators(seed, count)
        case Some("imagemaps")  => RandomPages.imageMaps(seed, count)
        case Some("poems")      => RandomPages.poems(seed, count)
        case Some("highlight")  => RandomPages.highlight(seed, count)
        case _                  => RandomPages.pages(seed, count)
    // By that the script knows what the wiki is to have.
    val needed = args
      .lift(3)
      .collect:
        case "maps"       => "maps"
        case "indicators" => "coordinates"
        case "imagemaps"  => "imagemap"
        case "poems"      => "poem"
        case "highlight"  => "poem"
    val lines = pages.map: page =>
      val json = page.toJson
      needed.foreach(json(_) = true)
      ujson.write(json)
    Files.write(Path.of(args(2)), lines.asJava): Unit

/** `ComparePages {answers} {differences}`: compares ours with MediaWiki's answers. */
object ComparePages:

  def main(args: Array[String]): Unit =
    val cases = HtmlCases.read(Files.readAllLines(Path.of(args(0))).asScala.iterator)
    val wrong = cases.pages.flatMap(cases.difference)
    Files.writeString(Path.of(args(1)), wrong.sortBy(_.length).mkString("\n\n=====\n"))
    println(
      s"${cases.pages.size} compared, ${wrong.size} differ"
    ) // scalafix:ok DisableSyntax.println
