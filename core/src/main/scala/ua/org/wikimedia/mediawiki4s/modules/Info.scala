package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.Protection
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, optional, optionalId}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule, RowOf, SliceOf}
import ua.org.wikimedia.mediawiki4s.record.PageRecord
import ua.org.wikimedia.mediawiki4s.title.Title

import BindingSupport.{propForm, propParameter}

/** The parameters of `prop=info`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Info
  *
  * `inprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.InfoParams

/** Response tier: selected.
  *
  * The fields are read from the page object itself, so a page's row is `(info: row)`, read from the
  * page's answers merged; a fragment or a known page has the slice row, every field an `Option`.
  * {{{
  * wiki.query.titles(Seq("Example")).prop(Info(Info.default ++ Info.url)).pages
  * }}}
  */
object Info:

  /** Always sent. `newpage` reads the key `new`. */
  val default: Fields[
    "contentmodel" *: "pagelanguage" *: "touched" *: "lastrevid" *: "length" *: "redirect" *:
      "newpage" *: EmptyTuple,
    Option[String] *: Option[String] *: Option[Instant] *: Option[RevisionId] *: Option[Int] *:
      Boolean *: Boolean *: EmptyTuple
  ] =
    optional[String]("contentmodel", Gate.Always) ++
      optional[String]("pagelanguage", Gate.Always) ++
      optional[Instant]("touched", Gate.Always) ++
      optionalId[RevisionId]("lastrevid", Gate.Always) ++
      optional[Int]("length", Gate.Always) ++
      flag("redirect", Gate.Always) ++
      flag("newpage", Gate.Always, "new")

  /** The page's addresses. */
  val url: Fields[
    "fullurl" *: "editurl" *: "canonicalurl" *: EmptyTuple,
    Option[String] *: Option[String] *: Option[String] *: EmptyTuple
  ] =
    optional[String]("fullurl", Gate.anyOf("url")) ++
      optional[String]("editurl", Gate.anyOf("url")) ++
      optional[String]("canonicalurl", Gate.anyOf("url"))

  val protection: Fields[
    "protection" *: "restrictiontypes" *: EmptyTuple,
    Option[Vector[Protection]] *: Option[Vector[String]] *: EmptyTuple
  ] =
    optional[Vector[Protection]]("protection") ++
      optional[Vector[String]]("restrictiontypes", Gate.anyOf("protection"))

  val talkid: Fields["talkid" *: EmptyTuple, Option[PageId] *: EmptyTuple] =
    optionalId[PageId]("talkid")

  val displaytitle: Fields["displaytitle" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("displaytitle")

  /** The record of a page from its `pageid`, `ns` and `title` (prefixed, as the API gives it) and
    * its [[default]] row. The API tells no redirect target: `redirectTarget` is `None`.
    */
  def toRecord(pageId: PageId, ns: Int, title: String, info: default.Row): PageRecord =
    PageRecord(
      pageId = pageId,
      title = Title.fromPrefixed(ns, title),
      redirect = Some(info.redirect),
      redirectTarget = None,
      latestRevId = info.lastrevid,
      length = info.length.map(_.toLong),
      contentModel = info.contentmodel,
      touched = info.touched
    )

  def apply(): PropModule["info", default.Row, default.Slice] = Prop(default, InfoParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["info", RowOf[N, V], SliceOf[N, V]] =
    Prop(fields, InfoParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: InfoParams
  ): PropModule["info", RowOf[N, V], SliceOf[N, V]] = Prop(fields, params)

  private final class Prop[N <: Tuple, V <: Tuple](fields: Fields[N, V], options: InfoParams)
      extends PropModule["info", RowOf[N, V], SliceOf[N, V]]:
    def name: "info" = "info"

    def params: Vector[(String, ParamValue)] =
      propForm(
        InfoParams.meta,
        propParameter(InfoParams.meta, fields, options.toParams)
      )

    def decode(page: ujson.Obj): RowOf[N, V] = fields.decode(page)

    def decodeSlice(page: ujson.Obj): SliceOf[N, V] = fields.decodeSlice(page)
