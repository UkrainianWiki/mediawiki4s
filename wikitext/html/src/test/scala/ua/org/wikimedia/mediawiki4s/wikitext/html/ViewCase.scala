package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, Limits, PageCase}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageView.Contents
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** A page with its sections and its HTML in several views as MediaWiki gives them. */
final case class ViewCase(
    page: PageCase,
    wrapper: Option[String],
    sections: Vector[Section],
    views: Map[String, String]
)

/** What `scripts/wikitext-truth.sh boxes` wrote: a wiki and its pages. */
final case class ViewCases(wiki: Answers, pages: Vector[ViewCase]):

  private val rules =
    PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)

  /** What of `one` is not as MediaWiki has it: a name, MediaWiki's and ours. */
  def differences(one: ViewCase): Vector[(String, String, String)] =
    val source = one.page.source(wiki.site.syntax)
    val renderer = HtmlRenderer(wiki.site, rules, source, Limits.Default, LuaModules())
    val rendered = renderer.render(PageTitle(one.page.title), one.page.text, wiki.at)
    val views = for
      (word, contents) <- ViewCases.Kinds
      hasEditLinks <- Vector(true, false)
    yield
      val key = if hasEditLinks then s"$word-links" else word
      (
        key,
        one.views(key),
        renderer.viewed(rendered, PageView(contents, hasEditLinks, one.wrapper))
      )
    val sections =
      ("sections", one.sections.mkString("\n"), rendered.sections.mkString("\n"))
    (sections +: views).filter((_, theirs, ours) => theirs != ours)

object ViewCases:

  private val Kinds =
    Vector("box" -> Contents.Box, "place" -> Contents.Place, "none" -> Contents.Nothing)

  lazy val saved: ViewCases = savedIn("html/boxes.jsonl")

  /** Pages with parts of others, whose sections lead to these. */
  lazy val sections: ViewCases = savedIn("html/sections-boxes.jsonl")

  private def savedIn(file: String): ViewCases =
    Using.resource(Source.fromResource(file)(using "UTF-8"))(in => read(in.getLines()))

  def read(lines: Iterator[String]): ViewCases =
    ViewCases(
      Answers.read(Iterator(lines.next())),
      lines.map(line => one(ujson.read(line))).toVector
    )

  private def one(json: ujson.Value): ViewCase = ViewCase(
    PageCase.of(json),
    json.obj.get("wrapper").map(_.str),
    json("sections").arr.toVector.map(section),
    json("views").obj.view.mapValues(_.str).toMap
  )

  /** As `action=parse` writes it, where `byteoffset` counts characters. */
  private def section(json: ujson.Value): Section = Section(
    json("toclevel").num.toInt,
    json("level").str.toInt,
    json("line").str,
    json("number").str,
    json("index").str,
    json("fromtitle").strOpt.map(PageTitle(_)),
    json("byteoffset").numOpt.map(_.toInt),
    json("anchor").str,
    json("linkAnchor").str
  )

/** `CompareViews {answers} {differences}`: compares ours with MediaWiki's answers. */
object CompareViews:

  def main(args: Array[String]): Unit =
    val cases = ViewCases.read(Files.readAllLines(Path.of(args(0))).asScala.iterator)
    val wrong = cases.pages.flatMap: one =>
      cases
        .differences(one)
        .headOption
        .map: (what, theirs, ours) =>
          s"${one.page.id} $what: ${one.page.text}\n--- MediaWiki\n$theirs\n--- ours\n$ours"
    Files.writeString(Path.of(args(1)), wrong.sortBy(_.length).mkString("\n\n=====\n"))
    println(
      s"${cases.pages.size} compared, ${wrong.size} differ"
    ) // scalafix:ok DisableSyntax.println
