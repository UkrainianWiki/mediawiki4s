package ua.org.wikimedia.mediawiki4s.wikitext.html.suites

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

import scala.io.Source
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, FileRepository, FileRules, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{
  HtmlRenderer,
  MapRules,
  PageRules,
  ReferenceRules,
  StyleRules,
  Rendered
}

/** The wiki of MediaWiki's tests of its parser, an English one with the settings of
  * `ParserTestRunner`.
  */
object ParserTestWiki:

  private lazy val english: String =
    Using.resource(getClass.getResourceAsStream("/expansions/mediawiki-1.47-en.jsonl")): in =>
      Source.fromInputStream(in, UTF_8.name).getLines().next()

  /** `prefix`, address, whether it is of the same group. */
  private val Interwikis = Vector(
    ("local", "http://example.org/wiki/$1", true),
    ("project", "http://example.org/wiki/$1", true),
    ("mi", "http://example.org/wiki/$1", true),
    ("wikipedia", "http://en.wikipedia.org/wiki/$1", false),
    ("meatball", "http://www.usemod.com/cgi-bin/mb.pl?$1", false),
    ("memoryalpha", "http://www.memory-alpha.org/en/index.php/$1", false),
    ("zh", "http://zh.wikipedia.org/wiki/$1", true),
    ("es", "http://es.wikipedia.org/wiki/$1", true),
    ("fr", "http://fr.wikipedia.org/wiki/$1", true),
    ("ru", "http://ru.wikipedia.org/wiki/$1", true),
    ("mul", "http://wikisource.org/wiki/$1", true),
    ("en", "//en.wikipedia.org/wiki/$1", true),
    ("stats", "https://stats.wikimedia.org/$1", true),
    ("gerrit", "https://gerrit.wikimedia.org/$1", true),
    ("pmid", "//www.ncbi.nlm.nih.gov/pubmed/$1?dopt=Abstract", true),
    ("wikinvest", "https://meta.wikimedia.org/wiki/Interwiki_map/discontinued#Wikinvest", true)
  )
  private val ThisWiki = Set("local", "project", "mi")
  private val Languages = Set("zh", "es", "fr", "ru", "mul", "en")

  /** Those of MediaWiki itself and of the runner. */
  private val Tags = Vector("pre", "nowiki", "gallery", "indicator", "langconvert") ++
    Vector("ref", "references", "mapframe", "maplink", "imagemap", "poem") ++
    Vector("syntaxhighlight", "source", "section", "pages", "pagelist", "pagequality") ++
    Vector("templatestyles") ++
    Vector("tag", "tåg", "statictag", "asidetag", "divtag", "spantag", "spantaglegacy", "pwraptest")

  /** The functions of LabeledSectionTransclusion and the names of each, which `english` has not. */
  private val Functions =
    Vector("lst" -> "section", "lstx" -> "section-x", "lsth" -> "section-h")

  private val subpages = wiki(hasSubpages = true)
  private val flat = wiki(hasSubpages = false)

  private def wiki(hasSubpages: Boolean): Answers =
    val json = ujson.read(english)
    json("zone") = "UTC"
    val query = json("query")
    val general = query("general")
    general("sitename") = "MediaWiki"
    general("server") = "http://example.org"
    general("articlepath") = "/wiki/$1"
    general("scriptpath") = ""
    general("nofollowdomainexceptions") = ujson.Arr("no-nofollow.org")
    general("magiclinks") = ujson.Obj("ISBN" -> true, "PMID" -> true, "RFC" -> true)
    val namespaces = query("namespaces").obj
    namespaces("4")("name") = "TestWiki"
    namespaces("5")("name") = "TestWiki talk"
    for (id, name) <- Vector(100 -> "MemoryAlpha", 101 -> "MemoryAlpha talk") do
      val copy = ujson.copy(namespaces("4"))
      copy("id") = id
      copy("name") = name
      copy("canonical") = name
      namespaces(id.toString) = copy
    for (id, name) <- Vector(250 -> "Page", 251 -> "Page talk", 252 -> "Index", 253 -> "Index talk")
    do
      val copy = ujson.copy(namespaces("4"))
      copy("id") = id
      copy("name") = name
      copy("canonical") = name
      namespaces(id.toString) = copy
    namespaces.values.foreach(_("subpages") = hasSubpages)
    query("interwikimap") = ujson.Arr.from(Interwikis.map: (prefix, url, isLocal) =>
      val row = ujson.Obj("prefix" -> prefix, "url" -> url, "protorel" -> url.startsWith("//"))
      if isLocal then row("local") = true
      if ThisWiki(prefix) then row("localinterwiki") = true
      if Languages(prefix) then row("language") = prefix
      row)
    query("extensiontags") = ujson.Arr.from(Tags.map(tag => s"<$tag>"))
    for (function, other) <- Functions do
      query("functionhooks").arr += function
      query("magicwords").arr +=
        ujson.Obj("name" -> function, "aliases" -> ujson.Arr(function, other))
    Answers.read(Iterator(ujson.write(json)))

  /** Its files, by `ParserTestRunner::setupUploads`. */
  private val Files = Vector(
    file("Foobar.jpg", 1941, 220, "image/jpeg"),
    file("File & file.jpg", 1941, 220, "image/jpeg"),
    file("Thumb.png", 135, 135, "image/png"),
    file("Foobar.svg", 240, 180, "image/svg+xml", "en", "ru"),
    file("Bad.jpg", 320, 240, "image/jpeg"),
    file("Hi-ho.jpg", 1941, 220, "image/jpeg"),
    file("Tall.jpg", 400, 600, "image/jpeg"),
    file("Video.ogv", 320, 240, "video/ogg"),
    file("Audio.oga", 0, 0, "audio/ogg"),
    file("LoremIpsum.djvu", 2480, 3508, "image/vnd.djvu")
  ).toMap

  private def file(name: String, width: Int, height: Int, mime: String, languages: String*) =
    FileName(name) -> FileFacts(
      FileName(name),
      "local",
      width,
      height,
      mime,
      1000,
      0,
      None,
      languages.toSet
    )

  private val Images = "http://example.com/images"
  private val UsualWidth = 180
  private val fileRules = FileRules(
    Map("local" -> FileRepository(Images, s"$Images/thumb")),
    UsualWidth,
    FileRules.LargestDrawing,
    None
  )

  /** The setting by which lists of footnotes stand in columns. */
  val Responsive = "wgCiteResponsiveReferences"

  /** The runner's own time. */
  private val Now = Instant.ofEpochSecond(123)

  /** The revision of each page that is tested. */
  private val Revision = RevisionId(1337)

  /** `source` with the page `title` itself in its last revision. */
  final private class SavedToo(source: PageSource, title: PageTitle, text: String)
      extends PageSource:
    export source.exist
    override def files(names: Vector[FileName]): Map[FileName, FileAnswer] = source.files(names)
    override def scans(index: PageTitle): Option[ScansOf] = source.scans(index)
    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      source.linked(titles)
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      source.pages(titles) ++
        titles.filter(_ == title).map(_ -> PageAnswer.Found(text, Some(Revision)))

  /** The page of `one` as this module makes it. */
  def made(one: ParserTestCase): Rendered =
    val wiki = if one.options("subpage") then subpages else flat
    val articles = one.articles.map((name, text) => whole(wiki, name) -> text)
    val title = PageTitle(whole(wiki, one.title))
    val works = articles.collect { case (name @ s"Index:$work", text) =>
      PageTitle(name) -> ScansOf.of(PageTitle(name), scansOf(work, text))
    }
    val source = PageCase(
      "",
      title.value,
      one.text,
      articles,
      Files ++ redirects(articles),
      works = Some(works)
    )
      .source(wiki.site.syntax)
    val known =
      if one.options("lastsavedrevision") then SavedToo(source, title, one.text) else source
    val messages = articles.collect:
      case (s"MediaWiki:$key", text) => s"${key.head.toLower}${key.tail.replace(' ', '_')}" -> text
    val site = wiki.site.copy(messages = wiki.site.messages ++ messages)
    // The runner has them in columns, as Cite's own setting is.
    val references =
      ReferenceRules.Default.copy(responsive = one.settings.get(Responsive).forall(_ == "true"))
    val rules = PageRules(
      wiki.links,
      references,
      filesOf(one),
      StyleRules.Default,
      Some(
        MapRules
          .ofWikimedia("example.org", "Special:Map")
          .copy(
            groups = one.settings.get(Groups).contains("true"),
            markerColours = one.settings.get(Colours).contains("true")
          )
      )
    )
    HtmlRenderer(site, rules, known)
      .render(title, one.text, Now, PageState.Saved(Revision))

  private val LinkOfScan = "\\[\\[(Page:[^|\\]]+)\\|([^\\]]+)\\]\\]".r

  /** The numbers of the one file with many pages, as its two index pages have them. */
  private val PlainNumbers = Vector("1", "2", "3", "4", "5")
  private val MixedNumbers = Vector("i", "II", "1", "2", "3")

  /** The scans of `work` by the `text` of its index page, for the indexes of these tests alone. */
  private def scansOf(work: String, text: String): Vector[Scan] =
    val numbers =
      if text.contains("<pagelist/>") then PlainNumbers
      else if text.contains("<pagelist ") then MixedNumbers
      else Vector.empty
    val ofFile = numbers.zipWithIndex.map: (number, n) =>
      Scan(PageTitle(s"Page:$work/${n + 1}"), number)
    ofFile ++ LinkOfScan
      .findAllMatchIn(text)
      .map(one => Scan(PageTitle(one.group(1)), one.group(2)))

  private val Groups = "wgKartographerWikivoyageMode"
  private val Colours = "wgKartographerUseMarkerStyle"

  private val Redirect = "#REDIRECT ?\\[\\[File:(.*)\\]\\]".r

  /** The pages of files that lead to another one. */
  private def redirects(pages: Map[String, String]): Map[FileName, FileFacts] =
    pages.collect:
      case (s"File:$name", Redirect(target)) if Files.contains(FileName(target)) =>
        FileName(name) -> Files(FileName(target))

  private def filesOf(one: ParserTestCase): FileRules =
    one.options
      .collectFirst { case s"thumbsize=$width" => fileRules.copy(defaultWidth = width.toInt) }
      .getOrElse(fileRules)

  /** A title as the wiki writes it. */
  private def whole(wiki: Answers, name: String): String =
    wiki.site.syntax.titles.normalize(name).getOrElse(name)
