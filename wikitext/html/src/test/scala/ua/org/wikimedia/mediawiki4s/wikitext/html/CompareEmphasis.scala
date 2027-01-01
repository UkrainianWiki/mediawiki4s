package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PageCase

import EmphasisAsMediaWikiSpec.*

/** `CompareEmphasis {differences} {pages}…`: looks for the bold and the italic texts of pages whose
  * templates are expanded in their HTML. As in [[EmphasisAsMediaWikiSpec]], ours are those of the
  * page with tags for the marks that the parser reads, as our renderer shows it. A text is as many
  * characters as follow one another and are all bold, or all italic. Where the two differ, the page
  * as it is written, rendered by us, tells whether the marks are read otherwise or something else
  * is shown.
  */
object CompareEmphasis:

  def main(args: Array[String]): Unit =
    val told =
      for
        file <- args.toVector.tail
        compared = pagesOf(file)
        _ = println(s"$file: ${summary(compared)}") // scalafix:ok DisableSyntax.println
        page <- compared
        line <- page.lacking.map("ours" -> _) ++ page.beyond.map("MediaWiki" -> _) ++
          page.apart.map("apart" -> _)
        (whose, text) = line
      yield s"${page.id}\t$whose\t$text"
    Files.writeString(Path.of(args(0)), told.mkString("\n")): Unit

  private def pagesOf(file: String): Vector[Compared] =
    val lines = Files.readAllLines(Path.of(file)).asScala.toVector
    val cases = HtmlCases.read(Iterator(lines.head))
    val syntax = cases.wiki.site.syntax
    lines.tail
      .map(ujson.read(_))
      .map: page =>
        val (id, text) = (page("id").str, page("text").str)
        def rendered(text: String): Vector[String] = textsOf(
          cases.ours(PageCase(id, id, text, Map.empty), hasMagicLinks = false).html
        )
        Compared(
          id,
          rendered(withTags(text, syntax)),
          rendered(text),
          textsOf(page("html").str)
        )

  private final case class Compared(
      id: String,
      ours: Vector[String],
      rendered: Vector[String],
      theirs: Vector[String]
  ):
    val lacking: Vector[String] = ours.diff(theirs)
    val beyond: Vector[String] = theirs.diff(ours)

    /** What the renderer makes otherwise of the page itself than of the one with tags. */
    val apart: Vector[String] = ours.diff(rendered) ++ rendered.diff(ours)

  private def textsOf(html: String): Vector[String] =
    val all = shown(html)
    runs(all, "bold", _.isBold) ++ runs(all, "italic", _.isItalic)

  private def runs(all: Vector[Shown], kind: String, is: Shown => Boolean): Vector[String] =
    val starts = all.indices.filter(n => is(all(n)) && (n == 0 || !is(all(n - 1))))
    starts.map(n => s"$kind ${all.drop(n).takeWhile(is).map(_.char).mkString}").toVector

  private def summary(all: Vector[Compared]): String =
    s"${all.size} pages, ${all.map(_.ours.size).sum} bold or italic texts, " +
      s"${all.map(_.lacking.size).sum} not in MediaWiki's HTML, " +
      s"${all.map(_.beyond.size).sum} only there, " +
      s"${all.map(_.apart.size).sum} otherwise than the renderer"
