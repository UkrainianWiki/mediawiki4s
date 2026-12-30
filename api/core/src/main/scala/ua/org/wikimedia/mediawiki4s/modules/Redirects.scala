package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.Fields.{optional, required}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, GeneratorModule, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

import BindingSupport.{SelectedRows, propGenerator, propParameter, sized}

/** The parameters of `prop=redirects`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Redirects
  *
  * `rdprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.RedirectsParams

/** Response tier: selected.
  *
  * Rows are the redirects that lead to a page, with the selected fields, in a page's row as
  * `(redirects: Vector[row])`, empty for a page that no redirect leads to. The server leaves out
  * interwiki redirects. `limit` defaults to `max`; the rows of all the pages of a request share it,
  * and the query engine follows the rest. With them a caller can add what was counted for a page's
  * redirects (views, links) to the page's own.
  * {{{
  * wiki.query.titles(Seq(PageTitle("Example"))).prop(Redirects()).pages
  * }}}
  */
object Redirects:

  /** `rdprop=pageid`: the redirect page's id. */
  val pageid: Fields["pageid" *: EmptyTuple, PageId *: EmptyTuple] =
    required[PageId]("pageid", Gate.anyOf("pageid"))

  /** `rdprop=title`: the redirect page's namespace and prefixed title. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Namespace *: PageTitle *: EmptyTuple] =
    required[Namespace]("ns", Gate.anyOf("title")) ++ required[PageTitle](
      "title",
      Gate.anyOf("title")
    )

  /** `rdprop=fragment`: the section the redirect leads to. `None` for a redirect to the whole page:
    * the server leaves an empty fragment out (`ApiQueryBacklinksprop::run`).
    */
  val fragment: Fields["fragment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("fragment", Gate.anyOf("fragment"))

  /** The server's default props, `pageid|title`. */
  val default: Fields[
    "pageid" *: "ns" *: "title" *: EmptyTuple,
    PageId *: Namespace *: PageTitle *: EmptyTuple
  ] = pageid ++ title

  def apply(): PropModule["redirects", Vector[default.Row], Vector[default.Row]] =
    module(default, RedirectsParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["redirects", Vector[RowOf[N, V]], Vector[RowOf[N, V]]] =
    module(fields, RedirectsParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: RedirectsParams
  ): PropModule["redirects", Vector[RowOf[N, V]], Vector[RowOf[N, V]]] = module(fields, params)

  /** The redirects to the queried pages as a generator of a query. */
  def generator(): GeneratorModule = generator(RedirectsParams())

  /** `grdlimit=max` unless `params` set a limit. */
  def generator(params: RedirectsParams): GeneratorModule =
    propGenerator(RedirectsParams.meta, params.toParams)

  /** `rdlimit=max` unless `params` set a limit; `rdprop` from the selection. */
  private def module[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: RedirectsParams
  ): PropModule["redirects", Vector[RowOf[N, V]], Vector[RowOf[N, V]]] =
    new SelectedRows["redirects", N, V](
      "redirects",
      Key,
      RedirectsParams.meta,
      fields,
      () =>
        propParameter(RedirectsParams.meta, fields, sized(RedirectsParams.meta, params.toParams))
    ):
      override def decode(page: ujson.Obj): Vector[RowOf[N, V]] = super.decode(withEmptyRows(page))

  private val Key = "redirects"

  /** `page` with each empty row of its redirects as an object. With `rdprop=fragment` alone, a
    * redirect to the whole page has no keys, and PHP writes the empty row as `[]`
    * (`ApiQueryBacklinksprop::run`); the response oracle saw it on MediaWiki 1.47.
    */
  private def withEmptyRows(page: ujson.Obj): ujson.Obj =
    page.value.get(Key) match
      case Some(ujson.Arr(rows)) if rows.exists(isEmptyArray) =>
        val copy = ujson.Obj.from(page.value)
        copy(Key) = ujson.Arr.from(rows.map(row => if isEmptyArray(row) then ujson.Obj() else row))
        copy
      case _ => page

  private def isEmptyArray(value: ujson.Value): Boolean = value match
    case ujson.Arr(items) => items.isEmpty
    case _                => false
