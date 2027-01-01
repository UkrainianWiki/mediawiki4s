package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.Protection
import ua.org.wikimedia.mediawiki4s.query.*
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, optional, optionalId, required}
import ua.org.wikimedia.mediawiki4s.record.PageRecord
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title}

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
  * wiki.query.titles(Seq(PageTitle("Example"))).prop(Info(Info.default ++ Info.url)).pages
  * }}}
  */
object Info:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =
    Protection.keys.map(_.at("protection[]"))

  /** Always sent. `newpage` reads the key `new`.
    *
    * `ApiQueryInfo::extractPageInfo` (REL1_35, REL1_39, REL1_43 and master) writes `contentmodel`
    * and `pagelanguage` for every title, and `touched`, `lastrevid` and `length` for every page
    * whose id is above 0, from `page_touched`, `page_latest` and `page_len`, which
    * `requestExtraData` always asks of the page set: a found page has all five, so they read plain.
    * The page's whole `info` goes into one answer (`addValue` of the page, else a continuation
    * before it), so a found page's merged answers hold them; a found page without one fails its
    * step with a `DecodeError`. A known page (a file of a shared repository) and a fragment have
    * the slice row, where each is `None` when the answer did not carry it. `redirect` and `new` are
    * written only when true.
    */
  val default: Fields[
    "contentmodel" *: "pagelanguage" *: "touched" *: "lastrevid" *: "length" *: "redirect" *:
      "newpage" *: EmptyTuple,
    String *: String *: Instant *: RevisionId *: Int *: Boolean *: Boolean *: EmptyTuple
  ] =
    required[String]("contentmodel", Gate.Always) ++
      required[String]("pagelanguage", Gate.Always) ++
      required[Instant]("touched", Gate.Always) ++
      required[RevisionId]("lastrevid", Gate.Always) ++
      required[Int]("length", Gate.Always) ++
      flag("redirect", Gate.Always) ++
      flag("newpage", Gate.Always, "new")

  /** The page's addresses.
    *
    * `ApiQueryInfo::extractPageInfo` (REL1_35, REL1_39, REL1_43 and master) writes all three for
    * every title whenever `inprop=url` is asked, so they read plain. Before 1.43 (REL1_35 and
    * REL1_39 read) it writes the value of `wfExpandUrl`, which is `false` only for an address that
    * cannot be made valid (a broken `$wgServer`); such an answer fails with a `DecodeError`.
    * REL1_43 and master cast the expanded address to a string.
    */
  val url: Fields[
    "fullurl" *: "editurl" *: "canonicalurl" *: EmptyTuple,
    String *: String *: String *: EmptyTuple
  ] =
    required[String]("fullurl", Gate.anyOf("url")) ++
      required[String]("editurl", Gate.anyOf("url")) ++
      required[String]("canonicalurl", Gate.anyOf("url"))

  /** The page's protections and the actions it can be protected for.
    *
    * `ApiQueryInfo::extractPageInfo` (REL1_35, REL1_39, REL1_43 and master) writes both for every
    * title whenever `inprop=protection` is asked, an empty array when there are none, so they read
    * plain.
    */
  val protection: Fields[
    "protection" *: "restrictiontypes" *: EmptyTuple,
    Vector[Protection] *: Vector[String] *: EmptyTuple
  ] =
    required[Vector[Protection]]("protection") ++
      required[Vector[String]]("restrictiontypes", Gate.anyOf("protection"))

  /** The id of the page's talk page. `ApiQueryInfo::extractPageInfo` writes it only when the talk
    * page exists, and a talk page has `subjectid` instead.
    */
  val talkid: Fields["talkid" *: EmptyTuple, Option[PageId] *: EmptyTuple] =
    optionalId[PageId]("talkid")

  /** The title as the page displays it. `ApiQueryInfo::extractPageInfo` (REL1_35, REL1_39, REL1_43
    * and master) writes it for every title whenever `inprop=displaytitle` is asked, the page's
    * `DISPLAYTITLE` or else its prefixed title, so it reads plain.
    */
  val displaytitle: Fields["displaytitle" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("displaytitle")

  /** The CSS classes that a link to the page has, which extensions add to: `mw-redirect`, and
    * `mw-disambig` for a page of disambiguation or a redirect to one (Disambiguator).
    *
    * `ApiQueryInfo::extractPageInfo` (REL1_43 and master) writes it for every page that is there
    * when `inprop=linkclasses` is asked, an empty array without a class. REL1_35 does not have the
    * value and only warns of it: `None`.
    */
  val linkclasses: Fields["linkclasses" *: EmptyTuple, Option[Vector[String]] *: EmptyTuple] =
    optional[Vector[String]]("linkclasses")

  /** The record of a page from its `pageid`, `ns` and `title` (prefixed, as the API gives it) and
    * its [[default]] row. The API tells no redirect target: `redirectTarget` is `None`.
    */
  def toRecord(pageId: PageId, ns: Namespace, title: PageTitle, info: default.Row): PageRecord =
    PageRecord(
      pageId = pageId,
      title = Title.fromPrefixed(ns, title.value),
      redirect = Some(info.redirect),
      redirectTarget = None,
      latestRevId = Some(info.lastrevid),
      length = Some(info.length.toLong),
      contentModel = Some(info.contentmodel),
      touched = Some(info.touched)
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

    def decode(page: ujson.Obj): RowOf[N, V] = KeyFailure.within(name)(fields.decode(page))

    def decodeSlice(page: ujson.Obj): SliceOf[N, V] =
      KeyFailure.within(name)(fields.decodeSlice(page))
