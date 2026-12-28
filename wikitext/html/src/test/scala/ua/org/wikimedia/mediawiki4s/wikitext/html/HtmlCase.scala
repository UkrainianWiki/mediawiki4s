package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, Expander, Limits, PageCase}

/** A page, and its HTML and its headings as MediaWiki gives them. */
final case class HtmlCase(page: PageCase, html: String, headings: Vector[Heading])

/** What `scripts/wikitext-truth.sh html` wrote: a wiki and its pages. */
final case class HtmlCases(wiki: Answers, pages: Vector[HtmlCase]):

  private val expanders = pages
    .map(_.page.pages)
    .distinct
    .map(texts => texts -> Expander(wiki.site, PageCase("", "", "", texts).source))
    .toMap

  def ours(page: PageCase): PageRun =
    val expander = expanders.getOrElse(page.pages, Expander(wiki.site, page.source))
    PageRun(wiki.site, Limits.Default, expander.expand(PageTitle(page.title), page.text, wiki.at))

  def difference(one: HtmlCase): Option[String] =
    val run = ours(one.page)
    if run.html != one.html then
      Some(s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n${one.html}\n--- ours\n${run.html}")
    else
      Option.when(run.headings != one.headings)(
        s"${one.page.id}: ${one.page.text}\n--- MediaWiki\n${one.headings}\n--- ours\n${run.headings}"
      )

object HtmlCases:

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
    HtmlCase(PageCase.of(json), json("html").str, headings)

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
