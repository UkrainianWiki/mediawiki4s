package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.Fields.{optional, required}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, GeneratorModule, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

import BindingSupport.{selectedGenerator, sized}

/** The parameters of `list=allredirects`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Allredirects
  *
  * `arprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.AllRedirectsParams

/** Response tier: selected.
  *
  * Every redirect of the wiki that leads into one namespace (`arnamespace`, the article namespace
  * by default), in the order of the target's title, one row per redirect with the selected fields.
  * The redirects come from every namespace: `arnamespace` is the target's. The row is the redirect
  * table's, so a target is the title the redirect names, which may itself be a redirect or not
  * exist.
  *
  * `arunique` gives each target once; the server refuses it beside [[ids]], [[fragment]] or
  * [[interwiki]] (`invalidparammix`, `ApiQueryAllLinks::run`).
  *
  * One value is a `list=allredirects` call for `wiki.pager` and the page set of
  * `wiki.query.generator`; as a generator the selection is not sent, and the pages are the
  * redirects themselves, or with `unique` their targets (`ApiQueryAllLinks::run`).
  * {{{
  * wiki.pager(AllRedirects(AllRedirects.ids ++ AllRedirects.title)).all
  * }}}
  */
object AllRedirects:

  /** `arprop=ids`: the redirect page's own id. */
  val ids: Fields["fromid" *: EmptyTuple, PageId *: EmptyTuple] =
    required[PageId]("fromid", Gate.anyOf("ids"))

  /** `arprop=title`: the namespace and prefixed title the redirect leads to. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Namespace *: PageTitle *: EmptyTuple] =
    required[Namespace]("ns", Gate.anyOf("title")) ++ required[PageTitle](
      "title",
      Gate.anyOf("title")
    )

  /** `arprop=fragment`: the section the redirect leads to. `None` for a redirect to the whole page:
    * the server leaves a null or empty `rd_fragment` out (`ApiQueryAllLinks::run`).
    */
  val fragment: Fields["fragment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("fragment", Gate.anyOf("fragment"))

  /** `arprop=interwiki`: the interwiki prefix of a redirect to another wiki, whose [[title]] is
    * that wiki's. `None` for a redirect on the wiki: the server leaves a null or empty
    * `rd_interwiki` out (`ApiQueryAllLinks::run`).
    */
  val interwiki: Fields["interwiki" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("interwiki", Gate.anyOf("interwiki"))

  /** The server's default prop, `title`. */
  val default: Fields["ns" *: "title" *: EmptyTuple, Namespace *: PageTitle *: EmptyTuple] = title

  /** Every redirect into the article namespace, the [[default]] selection, `arlimit=max`. */
  def apply(): ListModule[default.Row] & GeneratorModule = apply(default)

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    apply(fields, AllRedirectsParams())

  /** `arlimit=max` is sent unless `params` set a limit. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AllRedirectsParams
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    val meta = AllRedirectsParams.meta
    selectedGenerator(meta, fields, sized(meta, params.toParams))
