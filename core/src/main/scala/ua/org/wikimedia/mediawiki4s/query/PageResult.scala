package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.id.PageId

/** How one page of a `query` response is classified. */
sealed trait PageResult[+R]:
  def title: Option[String]
  def map[B](f: R => B): PageResult[B]

object PageResult:

  /** A page with a row on this wiki. */
  final case class Found[+R](pageId: PageId, ns: Int, title0: String, props: R, raw: ujson.Obj)
      extends PageResult[R]:
    def title: Option[String] = Some(title0)
    def map[B](f: R => B): PageResult[B] = copy(props = f(props))

  /** A page with no row on this wiki that is still readable (a file from a shared repository). */
  final case class Known[+R](ns: Int, title0: String, props: R, raw: ujson.Obj)
      extends PageResult[R]:
    def title: Option[String] = Some(title0)
    def map[B](f: R => B): PageResult[B] = copy(props = f(props))

  final case class Missing(title0: Option[String], pageId: Option[PageId])
      extends PageResult[Nothing]:
    def title: Option[String] = title0
    def map[B](f: Nothing => B): PageResult[B] = this

  /** A title that names no page; `reason` is the text of the server's `invalidreason`, when it
    * sends one.
    */
  final case class Invalid(title0: String, reason: Option[String]) extends PageResult[Nothing]:
    def title: Option[String] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B] = this

  final case class Special(title0: String) extends PageResult[Nothing]:
    def title: Option[String] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B] = this

  final case class Interwiki(title0: String, prefix: String) extends PageResult[Nothing]:
    def title: Option[String] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B] = this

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

  /** `props` is evaluated only for `Found` and `Known`. A malformed page fails with its JSON in the
    * message, cut to 200 characters.
    */
  private[mediawiki4s] def fromPage[R](page: ujson.Obj)(props: => R): PageResult[R] =
    def fail(what: String) =
      throw new NoSuchElementException(s"page without $what: ${ApiResponse.shown(page)}")
    def title = str(page, "title")
    def required = title.getOrElse(fail("title"))
    def ns = page.value.get("ns").collect { case ujson.Num(n) => n.toInt }.getOrElse(fail("ns"))
    if flag(page, "invalid") then Invalid(required, reason(page))
    else if flag(page, "special") then Special(required)
    else if flag(page, "missing") && !flag(page, "known") then
      Missing(title, page.value.get("pageid").collect { case ujson.Num(n) => PageId(n.toLong) })
    else if flag(page, "missing") then Known(ns, required, props, page)
    else
      val id = page.value
        .get("pageid")
        .collect { case ujson.Num(n) => PageId(n.toLong) }
        .getOrElse(fail("pageid"))
      Found(id, ns, required, props, page)

/** One complete batch of a query: its pages and the title mapping of the same responses. */
final case class QueryBatch[+R](pages: Vector[PageResult[R]], titles: TitleMap)
