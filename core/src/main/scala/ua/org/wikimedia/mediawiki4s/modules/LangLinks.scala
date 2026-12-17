package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.computed
import ua.org.wikimedia.mediawiki4s.query.Fields.optional
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.PropModule
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.SelectedRows
import BindingSupport.propParameter
import BindingSupport.sized

/** The parameters of `prop=langlinks`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Langlinks
  *
  * `llprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.LangLinksParams

/** Response tier: selected.
  *
  * Rows are the interlanguage links of a page, with the selected fields, in a page's row as
  * `(langlinks: Vector[row])`, empty for a page without any. `limit` defaults to `max`. `langlinks`
  * is not a generator.
  */
object LangLinks:

  /** Always sent: the language code and the title on that wiki. */
  val link: Fields["lang" *: "title" *: EmptyTuple, String *: String *: EmptyTuple] =
    required[String]("lang", Gate.Always) ++ required[String]("title", Gate.Always)

  /** `llprop=url`: the address of the page on the other wiki; `None` when the wiki cannot build a
    * title for the link.
    */
  val url: Fields["url" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("url", Gate.anyOf("url"))

  /** `llprop=langname`: the language's name in `inlanguagecode`; `None` for a language code the
    * wiki has no name for, for which MediaWiki sends the empty string.
    */
  val langname: Fields["langname" *: EmptyTuple, Option[String] *: EmptyTuple] =
    computed("langname", Gate.anyOf("langname"))(nonEmptyText("langname"))

  /** `llprop=autonym`: the language's name in itself; `None` for a language code the wiki has no
    * name for, for which MediaWiki sends the empty string.
    */
  val autonym: Fields["autonym" *: EmptyTuple, Option[String] *: EmptyTuple] =
    computed("autonym", Gate.anyOf("autonym"))(nonEmptyText("autonym"))

  val default: link.type = link

  def apply(): PropModule["langlinks", Vector[default.Row]] = module(default, LangLinksParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["langlinks", Vector[RowOf[N, V]]] = module(fields, LangLinksParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: LangLinksParams
  ): PropModule["langlinks", Vector[RowOf[N, V]]] = module(fields, params)

  /** `lllimit=max` unless `params` set a limit; `llprop` from the selection. */
  private def module[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: LangLinksParams
  ): PropModule["langlinks", Vector[RowOf[N, V]]] =
    SelectedRows(
      "langlinks",
      "langlinks",
      LangLinksParams.meta,
      fields,
      () =>
        propParameter(LangLinksParams.meta, fields, sized(LangLinksParams.meta, params.toParams))
    )

  /** The text under `key`: `None` for an absent or `null` key and for the empty string. */
  private def nonEmptyText(key: String)(row: ujson.Obj): Option[String] =
    row.value.get(key) match
      case None | Some(ujson.Null) => None
      case Some(ujson.Str(text))   => Option.when(text.nonEmpty)(text)
      case Some(other)             =>
        throw IllegalArgumentException(s"$key is not a string: ${ApiResponse.shown(other)}")
