package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, Expander, Limits, Marks, PageCase}

/** A page, and its HTML and its headings as MediaWiki gives them. */
final case class HtmlCase(
    page: PageCase,
    html: String,
    headings: Vector[Heading],
    links: Recorded,
    hasMagicLinks: Boolean
)

/** Where a page leads to: other pages, by their names in the order of the alphabet, pages in other
  * languages, categories with their sort keys, and addresses in the order of the alphabet.
  */
final case class Recorded(
    pages: Vector[String],
    languages: Vector[(String, String, String)],
    categories: Map[String, String],
    web: Vector[String]
)

/** What `scripts/wikitext-truth.sh html` wrote: a wiki and its pages. */
final case class HtmlCases(wiki: Answers, pages: Vector[HtmlCase]):

  private val expanders = pages
    .map(_.page.pages)
    .distinct
    .map(texts =>
      texts -> Expander(wiki.site, PageCase("", "", "", texts).source(wiki.site.syntax))
    )
    .toMap

  def ours(page: PageCase, hasMagicLinks: Boolean): PageRun =
    val source = page.source(wiki.site.syntax)
    val expander = expanders.getOrElse(page.pages, Expander(wiki.site, source))
    val title = PageTitle(page.title)
    val magic = if hasMagicLinks then Set("ISBN", "PMID", "RFC") else Set.empty[String]
    val rules = wiki.links.copy(magicLinks = magic)
    val expansion = expander.expand(title, page.text, wiki.at)
    PageRun(wiki.site, rules, source, Limits.Default, title, expansion)

  def difference(one: HtmlCase): Option[String] =
    val run = ours(one.page, one.hasMagicLinks)
    if run.html != one.html then
      Some(s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n${one.html}\n--- ours\n${run.html}")
    else
      val ours = (run.headings, recorded(run.links))
      Option.when(ours != (one.headings, one.links))(
        s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n${(one.headings, one.links)}\n--- ours\n$ours"
      )

  private def recorded(links: PageLinks): Recorded = Recorded(
    links.pages.map(_.value).sorted,
    links.languages.map(one => (one.prefix, one.title.value, one.section.getOrElse(""))),
    links.categories.map(one => one.name.value -> one.sortKey.getOrElse("")).toMap,
    links.web.sorted
  )

object HtmlCases:

  /** The categories by which MediaWiki finds the pages with `RFC 1` and its like. */
  private val OfMagicLinks = "Сторінки, що використовують магічні посилання"

  /** Stands before the text of a heading in MediaWiki. */
  private val HeadingMark = "\u007f?'\"`UNIQ--h-[0-9]+--QINU`\"'\u007f?".r

  /** Those of the Ukrainian wiki. */
  lazy val saved: HtmlCases = savedIn("html/pages.jsonl")

  private def savedIn(file: String): HtmlCases =
    Using.resource(Source.fromResource(file)(using "UTF-8"))(in => read(in.getLines()))

  def read(lines: Iterator[String]): HtmlCases =
    HtmlCases(
      Answers.read(Iterator(lines.next())),
      lines.map(line => one(ujson.read(line))).toVector
    )

  private def one(json: ujson.Value): HtmlCase =
    val headings = json("headings").arr.toVector.map: heading =>
      Heading(heading(0).num.toInt, heading(1).str, heading(2).str)
    val languages = json("languages").arr.toVector.map(one => (one(0).str, one(1).str, one(2).str))
    val hasMagicLinks = json.obj.get("magicLinks").exists(_.bool)
    val written = json("categories").arr.filterNot(one => one(0).str.startsWith(OfMagicLinks))
    // MediaWiki leaves its own marks in the keys.
    val categories =
      written
        .map(one => one(0).str -> Marks.removed(HeadingMark.replaceAllIn(one(1).str, "")))
        .toMap
    val links = Recorded(
      json("links").arr.toVector.map(_.str).sorted,
      languages,
      categories,
      json("web").arr.toVector.map(_.str).sorted
    )
    HtmlCase(PageCase.of(json), json("html").str, headings, links, hasMagicLinks)

/** `WritePages {seed} {count} {file}`: writes random pages for `scripts/wikitext-truth.sh html`. */
object WritePages:

  def main(args: Array[String]): Unit =
    val lines =
      RandomPages.pages(args(0).toLong, args(1).toInt).map(page => ujson.write(page.toJson))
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
