package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.{Node, WikiSyntax, Wikitext}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

import WebLinksAsMediaWikiSpec.*

/** `CompareWebLinks {differences} {pages}…`: compares the links to the web of texts whose templates
  * are expanded with those of their HTML, as [[CompareLists]] does it with lists. Their order is
  * not compared, since a page shows its footnotes at its end. The calls in footnotes are not
  * expanded in such a text, so ours in a call are left out, and only for a page without one is a
  * link that is MediaWiki's alone told.
  */
object CompareWebLinks:

  def main(args: Array[String]): Unit =
    val told =
      for
        file <- args.toVector.tail
        compared = pagesOf(file)
        _ = println(s"$file: ${summary(compared)}") // scalafix:ok DisableSyntax.println
        page <- compared
        line <- page.told
      yield line
    Files.writeString(Path.of(args(0)), told.mkString("\n")): Unit

  private def pagesOf(file: String): Vector[Compared] =
    val lines = Files.readAllLines(Path.of(file)).asScala.toVector
    val syntax = Answers.read(Iterator(lines.head)).site.syntax
    lines.tail.map(line => compared(ujson.read(line), syntax))

  private def compared(page: ujson.Value, syntax: WikiSyntax): Compared =
    val document = Wikitext.parse(page("text").str, syntax)
    val calls = document.all.collect { case call: Node.Template => call.span }.toVector
    val links = document.webLinks.filterNot: link =>
      calls.exists(it => it.start < link.span.end && link.span.start < it.end)
    Compared(
      page("id").str,
      calls.nonEmpty,
      links.map(link => Shown(link.target, link.words.map(plain))),
      ofHtml(page("html").str)
    )

  private final case class Compared(
      id: String,
      hasCalls: Boolean,
      ours: Vector[Shown],
      theirs: Vector[Shown]
  ):

    val sameTargets: Int = ours.map(_.target).intersect(theirs.map(_.target)).size
    val same: Int = ours.intersect(theirs).size

    def told: Vector[String] =
      ours.diff(theirs).map(one => s"$id\tours\t$one") ++
        (if hasCalls then theirs.diff(ours).filter(it => ours.exists(_.target == it.target))
         else theirs.diff(ours)).map(one => s"$id\tMediaWiki\t$one")

  private def summary(all: Vector[Compared]): String =
    s"${all.size} pages, ${all.map(_.theirs.size).sum} links of MediaWiki, " +
      s"${all.map(_.ours.size).sum} ours, ${all.map(_.sameTargets).sum} of the same target, " +
      s"${all.map(_.same).sum} with the same words"
