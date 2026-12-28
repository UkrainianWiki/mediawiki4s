package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** A page to expand and the texts of the other pages of its wiki in their order, a line of what
  * `scripts/wikitext-truth.sh expand` reads.
  */
final case class PageCase(id: String, title: String, text: String, pages: Map[String, String]):

  /** Its pages, which have their numbers in their order, as `Truth.php` gives them. */
  def source: PageSource = sourceOf(PageSource.of(_))

  /** The same, which knows the redirects of a wiki with `syntax`. */
  def source(syntax: WikiSyntax): PageSource = sourceOf(PageSource.of(_, syntax))

  private def sourceOf(make: Map[PageTitle, String] => PageSource): PageSource =
    val texts = pages.map((name, text) => PageTitle(name) -> text)
    val numbers = texts.keys.zipWithIndex.map((title, n) => title -> PageId(n + 1L)).toMap
    val source = make(texts)
    new PageSource:
      export source.{exist, pages}
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        source.linked(titles)
      override def ids(titles: Vector[PageTitle]): Map[PageTitle, PageId] =
        numbers.view.filterKeys(titles.contains).toMap
      override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
        names.map(_ -> false).toMap

  def toJson: ujson.Obj = ujson.Obj(
    "id" -> id,
    "title" -> title,
    "text" -> text,
    "pages" -> ujson.Obj.from(
      pages.toVector.sortBy((name, _) => name).map((name, text) => name -> ujson.Str(text))
    )
  )

object PageCase:

  /** The page of a line that `scripts/wikitext-truth.sh` read or wrote. */
  def of(json: ujson.Value): PageCase = PageCase(
    json("id").str,
    json("title").str,
    json("text").str,
    VectorMap.from(json("pages").obj.view.mapValues(_.str))
  )
