package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule
import ua.org.wikimedia.mediawiki4s.query.PropModule
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.SelectedRows
import BindingSupport.propGenerator
import BindingSupport.propParameter
import BindingSupport.sized

/** The parameters of `prop=categories`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Categories
  *
  * `clprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.CategoriesParams

/** Response tier: selected.
  *
  * Rows are the categories of a page, with the selected fields, in a page's row as
  * `(categories: Vector[row])`, empty for a page without any. `limit` defaults to `max`.
  * {{{
  * wiki.query.titles(Seq("Example")).prop(Categories(Categories.title ++ Categories.hidden)).pages
  * }}}
  */
object Categories:

  /** Always sent: the category's namespace and prefixed title. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Int *: String *: EmptyTuple] =
    required[Int]("ns", Gate.Always) ++ required[String]("title", Gate.Always)

  /** `clprop=sortkey`: the hexadecimal sort key and the prefix the page gave (possibly empty). */
  val sortkey: Fields["sortkey" *: "sortkeyprefix" *: EmptyTuple, String *: String *: EmptyTuple] =
    required[String]("sortkey", Gate.anyOf("sortkey")) ++
      required[String]("sortkeyprefix", Gate.anyOf("sortkey"))

  /** `clprop=timestamp`: when the page was added to the category. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `clprop=hidden`: whether the category is hidden (`false` when the server leaves it out). */
  val hidden: Fields["hidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("hidden", Gate.anyOf("hidden"))

  val default: title.type = title

  def apply(): PropModule["categories", Vector[default.Row]] = module(default, CategoriesParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["categories", Vector[RowOf[N, V]]] = module(fields, CategoriesParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: CategoriesParams
  ): PropModule["categories", Vector[RowOf[N, V]]] = module(fields, params)

  /** The categories of the queried pages as a generator of a query. */
  def generator(): GeneratorModule = generator(CategoriesParams())

  /** `gcllimit=max` unless `params` set a limit. */
  def generator(params: CategoriesParams): GeneratorModule =
    propGenerator(CategoriesParams.meta, params.toParams)

  /** `cllimit=max` unless `params` set a limit; `clprop` from the selection. */
  private def module[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: CategoriesParams
  ): PropModule["categories", Vector[RowOf[N, V]]] =
    SelectedRows(
      "categories",
      "categories",
      CategoriesParams.meta,
      fields,
      () =>
        propParameter(CategoriesParams.meta, fields, sized(CategoriesParams.meta, params.toParams))
    )
