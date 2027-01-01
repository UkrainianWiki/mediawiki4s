package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.{HtmlTag, Node, Span, WikiSyntax, Wikitext}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, TagFilter}

import TagsAsMediaWikiSpec.*

/** `CompareTags {differences} {pages}…`: looks for the tags of HTML of texts whose templates are
  * expanded in their HTML, as [[CompareWebLinks]] does it with links. Each that begins something is
  * to be there with the attributes that MediaWiki lets through. Those of MediaWiki's alone are not
  * told: it makes most of them itself. Ours in a call are left out, for the calls in footnotes are
  * not expanded in such a text, and so are those in an `<indicator>`, which MediaWiki puts
  * elsewhere than in the HTML of the text. Behind each told one is the tag of an extension that it
  * stands in.
  */
object CompareTags:

  def main(args: Array[String]): Unit =
    val told =
      for
        file <- args.toVector.tail
        compared = pagesOf(file)
        _ = println(s"$file: ${summary(compared)}") // scalafix:ok DisableSyntax.println
        page <- compared
        lacking <- page.lacking
      yield s"${page.id}\t$lacking\t${page.places(lacking).mkString(" ")}"
    Files.writeString(Path.of(args(0)), told.mkString("\n")): Unit

  private def pagesOf(file: String): Vector[Compared] =
    val lines = Files.readAllLines(Path.of(file)).asScala.toVector
    val syntax = Answers.read(Iterator(lines.head)).site.syntax
    lines.tail.map(line => compared(ujson.read(line), syntax))

  private def compared(page: ujson.Value, syntax: WikiSyntax): Compared =
    val document = Wikitext.parse(page("text").str, syntax)
    val filter = TagFilter(syntax.protocols)
    val leftOut = document.all
      .collect:
        case call: Node.Template                     => call.span
        case Node.Extension(span, "indicator", _, _) => span
      .toVector
    val extensions = document.all.collect { case it: Node.Extension => it }.toVector
    def isIn(tag: HtmlTag)(span: Span) = span.start < tag.span.end && tag.span.start < span.end
    val tags = document.tags.filterNot(tag => tag.isEnd || leftOut.exists(isIn(tag)))
    def shown(tag: HtmlTag): Shown =
      val written = tag.attributes.toVector.map(Attribute(_, _))
      val allowed = filter.attributes.allowed(written, tag.name)
      withoutOwn(Shown(tag.name, allowed.map(one => one.name -> one.value).toMap))
    val placed = tags.map: tag =>
      shown(tag) -> extensions.filter(it => isIn(tag)(it.span)).lastOption.fold("text")(_.tag)
    Compared(page("id").str, placed, ofHtml(page("html").str).map(withoutOwn))

  private final case class Compared(
      id: String,
      placed: Vector[(Shown, String)],
      theirs: Vector[Shown]
  ):
    val ours: Vector[Shown] = placed.map((tag, _) => tag)
    val lacking: Vector[Shown] = ours.diff(theirs)
    val places: Map[Shown, Set[String]] =
      placed.groupMap((tag, _) => tag)((_, place) => place).map((tag, all) => tag -> all.toSet)
    val lackingNames: Int = ours.map(_.name).diff(theirs.map(_.name)).size

  private def summary(all: Vector[Compared]): String =
    s"${all.size} pages, ${all.map(_.ours.size).sum} tags that begin something, " +
      s"${all.map(_.lackingNames).sum} not in MediaWiki's HTML, " +
      s"${all.map(_.lacking.size).sum} not there with the same attributes"
