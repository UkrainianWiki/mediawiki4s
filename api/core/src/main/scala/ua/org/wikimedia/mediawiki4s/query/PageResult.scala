package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** How one page of a `query` response is classified. `R` is the row of a found page, read from
  * everything its batch brought; `P` the slice row of a page that does not exist here but is known
  * to the wiki, whose fields may each be absent.
  */
sealed trait PageResult[+R, +P]:
  def title: Option[PageTitle]

  /** The row of a found page changed by `f`; every other case is kept as it is. */
  def map[B](f: R => B): PageResult[B, P]

object PageResult:

  /** A page with a row on this wiki. */
  final case class Found[+R](
      pageId: PageId,
      ns: Namespace,
      title0: PageTitle,
      props: R,
      raw: ujson.Obj
  ) extends PageResult[R, Nothing]:
    def title: Option[PageTitle] = Some(title0)
    def map[B](f: R => B): PageResult[B, Nothing] = copy(props = f(props))

  /** A page with no row on this wiki that is still readable (a file from a shared repository): its
    * props are the slice row, since the page fields an existing page always has are absent.
    */
  final case class Known[+P](ns: Namespace, title0: PageTitle, props: P, raw: ujson.Obj)
      extends PageResult[Nothing, P]:
    def title: Option[PageTitle] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B, P] = this

  final case class Missing(title0: Option[PageTitle], pageId: Option[PageId])
      extends PageResult[Nothing, Nothing]:
    def title: Option[PageTitle] = title0
    def map[B](f: Nothing => B): PageResult[B, Nothing] = this

  /** A title that names no page; `reason` is the text of the server's `invalidreason`, when it
    * sends one.
    */
  final case class Invalid(title0: PageTitle, reason: Option[String])
      extends PageResult[Nothing, Nothing]:
    def title: Option[PageTitle] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B, Nothing] = this

  final case class Special(title0: PageTitle) extends PageResult[Nothing, Nothing]:
    def title: Option[PageTitle] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B, Nothing] = this

  final case class Interwiki(title0: PageTitle, prefix: String)
      extends PageResult[Nothing, Nothing]:
    def title: Option[PageTitle] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B, Nothing] = this

  private def flag(page: ujson.Obj, key: String): Boolean =
    page.value.get(key).exists {
      case ujson.Bool(b) => b
      case ujson.Null    => false
      case _             => true
    }

  private def str(page: ujson.Obj, key: String): Option[String] =
    page.value.get(key).collect { case ujson.Str(s) => s }

  /** The text of `invalidreason`: `ApiPageSet` formats it with the error formatter, which under the
    * library's `errorformat=plaintext` gives an object with `code` and `text`; a bare string (the
    * form of `errorformat=bc`) is read as it is.
    */
  private def reason(page: ujson.Obj): Option[String] =
    page.value.get("invalidreason").flatMap {
      case ujson.Str(s)   => Some(s)
      case obj: ujson.Obj => obj.value.get("text").collect { case ujson.Str(s) => s }
      case _              => None
    }

  /** `found` is evaluated only for `Found`, `known` only for `Known`. A malformed page fails with
    * its JSON in the message, cut to 200 characters.
    */
  private[mediawiki4s] def fromPage[R, P](
      page: ujson.Obj
  )(found: => R, known: => P): PageResult[R, P] =
    // The page object of every query's page set, which is the answer of no module that id-keys.tsv
    // could name.
    // scalafix:off NoHandReadId
    def fail(what: String) =
      throw new NoSuchElementException(s"page without $what: ${ApiResponse.shown(page)}")
    def title = str(page, "title").map(PageTitle(_))
    def required = title.getOrElse(fail("title"))
    def ns =
      page.value.get("ns").collect { case ujson.Num(n) => Namespace(n.toInt) }.getOrElse(fail("ns"))
    if flag(page, "invalid") then Invalid(required, reason(page))
    else if flag(page, "special") then Special(required)
    else if flag(page, "missing") && !flag(page, "known") then
      Missing(title, page.value.get("pageid").collect { case ujson.Num(n) => PageId(n.toLong) })
    else if flag(page, "missing") then Known(ns, required, known, page)
    else
      val id = page.value
        .get("pageid")
        .collect { case ujson.Num(n) => PageId(n.toLong) }
        .getOrElse(fail("pageid"))
      Found(id, ns, required, found, page)
    // scalafix:on NoHandReadId

/** One answer's view of one page, as `fragments` gives it: the page classified as that answer shows
  * it, its props read as slices, since a page's data may be spread over the answers of its batch. A
  * distinct type, so code written for complete pages does not compile on it.
  */
final case class PageFragment[+P](page: PageResult[P, P])

/** One complete batch of a query: its pages and the title mapping of the same responses. */
final case class QueryBatch[+R, +P](pages: Vector[PageResult[R, P]], titles: TitleMap)
