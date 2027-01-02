package ua.org.wikimedia.mediawiki4s.wikitext.html.suites

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.wikitext.suites.SuiteFiles

/** A case of MediaWiki's own tests of its parser: the page `title` with `text` and the HTML that it
  * has. `indicators` has a line `name=HTML` for each of its indicators, `None` when the case does
  * not tell of them. `articles` are the other pages of its wiki.
  */
final case class ParserTestCase(
    file: String,
    name: String,
    title: String,
    text: String,
    options: Set[String],
    settings: Map[String, String],
    html: String,
    indicators: Option[String],
    articles: Map[String, String]
)

/** Reads the `.txt` files of `tests/parser` of MediaWiki, the cases with HTML of the classic
  * parser.
  */
object ParserTests:

  /** Those of Cite that show a page. The others are of what is not used, or turn HTML into
    * wikitext.
    */
  private val OfCite = Set(
    "citeParserTests.txt",
    "citeSmokeTests.txt",
    "responsiveReferencesTests.txt",
    "urlFragmentModeTests.txt"
  )

  lazy val cases: Vector[ParserTestCase] =
    of(SuiteFiles.MediaWiki, _.endsWith(".txt")) ++ of(SuiteFiles.Cite, OfCite) ++
      of(SuiteFiles.Kartographer, _.endsWith(".txt")).map(_.copy(file = "kartographer")) ++
      of(SuiteFiles.ImageMap, _.endsWith(".txt")) ++
      of(SuiteFiles.Poem, _.endsWith(".txt")) ++
      of(SuiteFiles.SyntaxHighlight, _.endsWith(".txt")).map(_.copy(file = "syntaxhighlight")) ++
      of(SuiteFiles.LabeledSections, _.endsWith(".txt")) ++
      of(SuiteFiles.ProofreadPage, _.endsWith(".txt"))

  private def of(suite: SuiteFiles.Suite, isRead: String => Boolean): Vector[ParserTestCase] =
    SuiteFiles
      .load(suite)
      .toVector
      .filter((path, _) => isRead(path))
      .sortBy((path, _) => path)
      .flatMap((path, bytes) => read(path.stripSuffix(".txt"), String(bytes, UTF_8)))

  /** A part of a file: `!! name` and the lines after it. */
  private final case class Section(name: String, text: String)

  private val Heading = "!!\\s*(\\S+)\\s*".r
  private val Setting =
    "([A-Za-z-]+)(?:\\s*=\\s*(\\[\\[.*?\\]\\]|\"[^\"]*\"|\\{.*\\}|\\[.*\\]|\\S+))?".r
  private val DefaultTitle = "Parser test"

  /** By the order in which MediaWiki takes them. */
  private val ClassicHtml = Vector("html/php", "html/*", "html")

  private val Metadata = Vector("metadata/php", "metadata")

  def read(file: String, text: String): Vector[ParserTestCase] =
    val parts = sections(text)
    val articles = VectorMap.from(
      parts
        .sliding(2)
        .collect:
          case Vector(Section("article", title), Section("text", body)) => title.trim -> body
    )
    val starts = parts.zipWithIndex.collect { case (Section("test", _), at) => at }
    starts.flatMap: at =>
      val own = parts.drop(at).takeWhile(_.name != "end").map(one => one.name -> one.text).toMap
      for
        wikitext <- own.get("wikitext")
        html <- ClassicHtml.flatMap(own.get).headOption
      yield
        val options = Setting
          .findAllMatchIn(own.getOrElse("options", ""))
          .map(one => one.group(1) -> Option(one.group(2)).getOrElse(""))
          .toMap
        val title = options
          .get("title")
          .fold(DefaultTitle)(
            _.stripPrefix("[[").stripSuffix("]]").stripPrefix("\"").stripSuffix("\"")
          )
        val settings = own
          .getOrElse("config", "")
          .linesIterator
          .filter(_.trim.nonEmpty)
          .map: line =>
            val (name, value) = line.span(_ != '=')
            name.trim -> value.drop(1).filterNot(_.isWhitespace)
        ParserTestCase(
          file,
          own("test").trim,
          title,
          wikitext,
          options.keySet ++ Vector("language", "thumbsize").flatMap(name =>
            options.get(name).map(value => s"$name=$value")
          ),
          settings.toMap,
          html,
          Option.when(options.contains("showindicators")):
            Metadata.flatMap(own.get).headOption.getOrElse("")
          ,
          articles
        )

  private def sections(text: String): Vector[Section] =
    val lines = text.split("\n", -1).toVector
    val heads = lines.zipWithIndex.collect { case (Heading(name), at) => at -> name }
    heads
      .zip(heads.drop(1).map((at, _) => at) :+ lines.size)
      .map:
        case ((at, name), end) =>
          Section(name.toLowerCase, lines.slice(at + 1, end).mkString("\n"))
