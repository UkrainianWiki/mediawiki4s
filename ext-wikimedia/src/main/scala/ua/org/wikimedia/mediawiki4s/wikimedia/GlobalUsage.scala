package ua.org.wikimedia.mediawiki4s.wikimedia

import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.PropModule
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.SelectedRows
import BindingSupport.optionalText
import BindingSupport.propParameter
import BindingSupport.sized
import BindingSupport.wholeInt
import BindingSupport.wholeNumber

/** The parameters of `prop=globalusage` (GlobalUsage), generated from the Wikimedia snapshot.
  * https://www.mediawiki.org/wiki/Extension:GlobalUsage
  *
  * `guprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for (`BindingSupport.propParameter`).
  */
export generated.GlobalUsageParams

/** Response tier: selected.
  *
  * Rows are the pages on other wikis that use a file, with the selected fields, in a page's row as
  * `(globalusage: Vector[row])`; empty for a file used nowhere else and for a page that is not a
  * file. `limit` defaults to `max`; the query engine follows the continuation. On a wiki without
  * GlobalUsage the query fails with `ModuleUnavailable("query+globalusage")`.
  *
  * The fields are decided from GlobalUsage's `ApiQueryGlobalUsage::execute` on its master branch
  * (what the Wikimedia wikis run).
  * {{{
  * wiki.query.titles(Seq("File:Example.jpg")).prop(GlobalUsage(GlobalUsage.page ++ GlobalUsage.url)).pages
  * }}}
  */
object GlobalUsage:

  /** Always sent: the using page's prefixed title (with underscores, as the other wiki stores it)
    * and the wiki's name (`WikiMap::getWikiName`: its host, such as `en.example.org`).
    */
  val page: Fields["title" *: "wiki" *: EmptyTuple, String *: String *: EmptyTuple] =
    required[String]("title", Gate.Always) ++ required[String]("wiki", Gate.Always)

  /** `guprop=url`: the page's address; `None` when the server could not expand it (it then sends
    * the empty string, `?? ''`).
    */
  val url: Fields["url" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optionalText("url", Gate.anyOf("url"), "url")

  /** `guprop=pageid`: the page's id on its wiki, sent as the database gives it (a number or a
    * string of digits).
    */
  val pageid: Fields["pageid" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("pageid", Gate.anyOf("pageid"))(using wholeNumber)

  /** `guprop=namespace`: the page's namespace on its wiki (the key `ns`), sent as the database
    * gives it (a number or a string of digits).
    */
  val namespace: Fields["ns" *: EmptyTuple, Int *: EmptyTuple] =
    required[Int]("ns", Gate.anyOf("namespace"), "ns")(using wholeInt)

  /** What the server sends without `guprop` (its default is `url`); sent explicitly. */
  val default: Fields[
    "title" *: "wiki" *: "url" *: EmptyTuple,
    String *: String *: Option[String] *: EmptyTuple
  ] =
    page ++ url

  def apply(): PropModule["globalusage", Vector[default.Row]] = module(default, GlobalUsageParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["globalusage", Vector[RowOf[N, V]]] = module(fields, GlobalUsageParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: GlobalUsageParams
  ): PropModule["globalusage", Vector[RowOf[N, V]]] = module(fields, params)

  /** `gulimit=max` unless `params` set a limit; `guprop` from the selection. */
  private def module[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: GlobalUsageParams
  ): PropModule["globalusage", Vector[RowOf[N, V]]] =
    val meta = GlobalUsageParams.meta
    SelectedRows(
      "globalusage",
      "globalusage",
      meta,
      fields,
      () => propParameter(meta, fields, sized(meta, params.toParams))
    )
