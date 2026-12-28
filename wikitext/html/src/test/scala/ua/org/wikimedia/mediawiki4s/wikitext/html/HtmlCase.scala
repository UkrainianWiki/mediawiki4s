package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.collection.mutable
import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, Marks, PageCase}

/** A page, and its HTML and its headings as MediaWiki gives them. */
final case class HtmlCase(
    page: PageCase,
    html: String,
    headings: Vector[Heading],
    links: Recorded,
    hasMagicLinks: Boolean,
    references: ReferenceRules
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

  /** One for each set of templates and the wiki's settings. */
  private val renderers =
    mutable.HashMap.empty[(Map[String, String], Boolean, ReferenceRules), HtmlRenderer]

  /** With Cite's own settings. */
  def ours(page: PageCase, hasMagicLinks: Boolean): Rendered =
    ours(page, hasMagicLinks, ReferenceRules.Default)

  def ours(page: PageCase, hasMagicLinks: Boolean, references: ReferenceRules): Rendered =
    val renderer = renderers.getOrElseUpdate(
      (page.pages, hasMagicLinks, references), {
        val magic = if hasMagicLinks then Set("ISBN", "PMID", "RFC") else Set.empty[String]
        val rules = wiki.links.copy(magicLinks = magic)
        HtmlRenderer(wiki.site, PageRules(rules, references), page.source(wiki.site.syntax))
      }
    )
    renderer.render(PageTitle(page.title), page.text, wiki.at)

  def difference(one: HtmlCase): Option[String] =
    val run = ours(one.page, one.hasMagicLinks, one.references)
    if run.html != one.html then
      Some(s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n${one.html}\n--- ours\n${run.html}")
    else
      val ours = (run.headings, recorded(run))
      Option.when(ours != (one.headings, one.links))(
        s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n${(one.headings, one.links)}\n--- ours\n$ours"
      )

  private def recorded(page: Rendered): Recorded = Recorded(
    page.links.map(_.value).sorted,
    page.languageLinks.map(one => (one.prefix, one.title.value, one.section.getOrElse(""))),
    page.categories.map(one => one.name.value -> one.sortKey.getOrElse("")).toMap,
    page.webLinks.sorted
  )

object HtmlCases:

  /** The categories by which MediaWiki finds the pages with `RFC 1` and its like, and with errors
    * in footnotes.
    */
  private val OfTracking =
    "Сторінки з помилками посилань|Pages with reference errors|Сторінки, що використовують магічні посилання.*|Pages using (ISBN|PMID|RFC) magic links".r

  /** Stands before the text of a heading in MediaWiki. */
  private val HeadingMark = "\u007f?'\"`UNIQ--h-[0-9]+--QINU`\"'\u007f?".r

  /** Those of the Ukrainian wiki. */
  lazy val saved: HtmlCases = savedIn("html/pages.jsonl")

  /** Pages of footnotes in the same wiki. */
  lazy val footnotes: HtmlCases = savedIn("html/references.jsonl")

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
    val isWikimedia = json.obj.get("wikimedia").exists(_.bool)
    // The wiki that gave the answers has no footnotes in parts, as Wikimedia's wikis have.
    val references =
      if isWikimedia then ReferenceRules.Wikimedia.copy(inParts = false) else ReferenceRules.Default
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
      json("web").arr.toVector.map(_.str).sorted
    )
    HtmlCase(PageCase.of(json), json("html").str, headings, links, hasMagicLinks, references)

/** `WritePages {seed} {count} {file} [footnotes]`: writes random pages for
  * `scripts/wikitext-truth.sh html`.
  */
object WritePages:

  def main(args: Array[String]): Unit =
    val (seed, count) = (args(0).toLong, args(1).toInt)
    val pages =
      if args.lift(3).contains("footnotes") then RandomPages.footnotes(seed, count)
      else RandomPages.pages(seed, count)
    val lines = pages.map(page => ujson.write(page.toJson))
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
