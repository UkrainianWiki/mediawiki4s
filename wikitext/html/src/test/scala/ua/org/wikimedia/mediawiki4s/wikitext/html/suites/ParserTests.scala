package ua.org.wikimedia.mediawiki4s.wikitext.html.suites

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.wikitext.suites.SuiteFiles
import ua.org.wikimedia.mediawiki4s.wikitext.suites.SuiteFiles.Suite

/** A case of MediaWiki's own tests of its parser: the page `title` with `text` and the HTML that it
  * has. `articles` are the other pages of its wiki.
  */
final case class ParserTestCase(
    file: String,
    name: String,
    title: String,
    text: String,
    options: Set[String],
    settings: Set[String],
    html: String,
    articles: Map[String, String]
)

/** Reads the `.txt` files of `tests/parser` of MediaWiki, the cases with HTML of the classic
  * parser.
  */
object ParserTests:

  /** The folder at the tag 1.47.1. */
  val Files: Suite = Suite(
    name = "mediawiki-parser-tests",
    version = "1.47.1",
    archive = URI(
      "https://gerrit.wikimedia.org/g/mediawiki/core/+archive/" +
        "5ed4906769d591101b6a19812102b8bfdee50528/tests/parser.tar.gz"
    ),
    root = "",
    sha256 = "8b42fc4bfd18b4ace240b4fe5ccf92401ab0eea2b51c23787a2d474930058018"
  )

  lazy val cases: Vector[ParserTestCase] =
    SuiteFiles
      .load(Files)
      .toVector
      .filter((path, _) => path.endsWith(".txt"))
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
        val title = options.get("title").fold(DefaultTitle)(_.stripPrefix("[[").stripSuffix("]]"))
        val settings = own.getOrElse("config", "").linesIterator.map(_.takeWhile(_ != '=').trim)
        ParserTestCase(
          file,
          own("test").trim,
          title,
          wikitext,
          options.keySet ++ options.get("language").map(code => s"language=$code"),
          settings.filter(_.nonEmpty).toSet,
          html,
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
