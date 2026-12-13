package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, optional, optionalId, required}

import java.time.Instant

import BindingSupport.{objectOf, propParameter, wireName}

/** The parameters of `action=compare`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Compare
  *
  * `prop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.CompareParams

/** Response tier: selected.
  *
  * The difference between two revisions, pages or texts: the row is a named tuple of the selected
  * fields of the `compare` object. Each side is named in the params by `{side}rev`, `{side}title`,
  * `{side}id` or a text (`{side}slots` with `{side}text-{slot}`); the `to` side also by
  * `torelative`. [[revisions]] compares two revision ids.
  *
  * A side given as a text has no revision, so the server sends none of its fields
  * (`ApiComparePages::setVals` gets no revision for it): every field of a side is `Option`.
  *
  * A side whose text is hidden from this reader (revision deletion) fails the whole call with the
  * `ApiError` `missingcontent`, never with an empty [[diff]]: an empty `body` means the two sides
  * do not differ. A reader allowed to see the hidden text gets the diff, with the side's
  * `texthidden` flag in [[visibility]]. Other failures are `ApiError`s too: `nosuchrevid`,
  * `missingtitle`, `nosuchfromsection`, `nosuchtosection`.
  *
  * `slots` is refused inside `F`, before anything is sent: with it the server answers one body per
  * slot (`bodies`) instead of `body`; send it with `wiki.request`.
  * {{{
  * wiki.call(Compare.revisions(5001L, 5002L)).body
  * }}}
  */
object Compare:

  /** `prop=ids`: each side's page id, `None` for a revision of a deleted page (the server sends 0);
    * each side's revision id, `None` for the `next` side made up when `torelative=next` is asked of
    * the latest revision (the server sends `null`). All `None` for a side given as a text.
    */
  val ids: Fields[
    "fromid" *: "fromrevid" *: "toid" *: "torevid" *: EmptyTuple,
    Option[Long] *: Option[Long] *: Option[Long] *: Option[Long] *: EmptyTuple
  ] =
    optionalId("fromid", Gate.anyOf("ids")) ++ optional[Long]("fromrevid", Gate.anyOf("ids")) ++
      optionalId("toid", Gate.anyOf("ids")) ++ optional[Long]("torevid", Gate.anyOf("ids"))

  /** `prop=title`: each side's namespace and prefixed title, `None` for a side given as a text. */
  val title: Fields[
    "fromns" *: "fromtitle" *: "tons" *: "totitle" *: EmptyTuple,
    Option[Int] *: Option[String] *: Option[Int] *: Option[String] *: EmptyTuple
  ] =
    optional[Int]("fromns", Gate.anyOf("title")) ++
      optional[String]("fromtitle", Gate.anyOf("title")) ++
      optional[Int]("tons", Gate.anyOf("title")) ++ optional[String]("totitle", Gate.anyOf("title"))

  /** `prop=diff`: the diff as HTML table rows (`difftype` changes the form), `""` when the two
    * sides do not differ; sent whenever asked for, unless `slots` is set (refused here).
    */
  val diff: Fields["body" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("body", Gate.anyOf("diff"))

  /** `prop=diffsize`: the length of the diff's HTML in bytes, sent whenever asked for. */
  val diffsize: Fields["diffsize" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("diffsize", Gate.anyOf("diffsize"))

  /** `prop=rel`: the revision before the `from` side and the one after the `to` side, `None` when
    * there is none or the side is not a stored revision.
    */
  val rel: Fields["prev" *: "next" *: EmptyTuple, Option[Long] *: Option[Long] *: EmptyTuple] =
    optional[Long]("prev", Gate.anyOf("rel")) ++ optional[Long]("next", Gate.anyOf("rel"))

  /** `prop=size`: each side's length in bytes, `None` for a side given as a text. */
  val size
      : Fields["fromsize" *: "tosize" *: EmptyTuple, Option[Long] *: Option[Long] *: EmptyTuple] =
    optional[Long]("fromsize", Gate.anyOf("size")) ++ optional[Long]("tosize", Gate.anyOf("size"))

  /** `prop=timestamp`: when each side was saved, `None` for a side given as a text and for one
    * without a timestamp (the server sends it only when the revision has one).
    */
  val timestamp: Fields[
    "fromtimestamp" *: "totimestamp" *: EmptyTuple,
    Option[Instant] *: Option[Instant] *: EmptyTuple
  ] =
    optional[Instant]("fromtimestamp", Gate.anyOf("timestamp")) ++
      optional[Instant]("totimestamp", Gate.anyOf("timestamp"))

  /** `prop=user`: each side's author and the author's id. The name is `None` when the author is
    * hidden from this reader and for a side given as a text; the id is `None` likewise and for an
    * unregistered author (the server sends 0).
    */
  val user: Fields[
    "fromuser" *: "fromuserid" *: "touser" *: "touserid" *: EmptyTuple,
    Option[String] *: Option[Long] *: Option[String] *: Option[Long] *: EmptyTuple
  ] =
    optional[String]("fromuser", Gate.anyOf("user")) ++ optionalId(
      "fromuserid",
      Gate.anyOf("user")
    ) ++
      optional[String]("touser", Gate.anyOf("user")) ++ optionalId("touserid", Gate.anyOf("user"))

  /** `prop=comment`: each side's edit summary, `None` when it is hidden from this reader and for a
    * side given as a text.
    */
  val comment: Fields[
    "fromcomment" *: "tocomment" *: EmptyTuple,
    Option[String] *: Option[String] *: EmptyTuple
  ] =
    optional[String]("fromcomment", Gate.anyOf("comment")) ++
      optional[String]("tocomment", Gate.anyOf("comment"))

  /** `prop=parsedcomment`: each side's edit summary as HTML, `None` when it is hidden from this
    * reader and for a side given as a text.
    */
  val parsedcomment: Fields[
    "fromparsedcomment" *: "toparsedcomment" *: EmptyTuple,
    Option[String] *: Option[String] *: EmptyTuple
  ] =
    optional[String]("fromparsedcomment", Gate.anyOf("parsedcomment")) ++
      optional[String]("toparsedcomment", Gate.anyOf("parsedcomment"))

  /** Always sent for a side that is a revision: its text, author or summary is hidden
    * (`{side}texthidden`, `{side}userhidden`, `{side}commenthidden`), and a hidden part is hidden
    * from administrators too (`{side}suppressed`). The server reads all four from the revision,
    * whatever the props, so `suppressed` is `false` only for a side that is not suppressed. All
    * `false` for a side given as a text.
    */
  val visibility =
    flag("fromtexthidden", Gate.Always) ++ flag("fromuserhidden", Gate.Always) ++
      flag("fromcommenthidden", Gate.Always) ++ flag("fromsuppressed", Gate.Always) ++
      flag("totexthidden", Gate.Always) ++ flag("touserhidden", Gate.Always) ++
      flag("tocommenthidden", Gate.Always) ++ flag("tosuppressed", Gate.Always)

  /** Always sent for a side that is a revision of a deleted page (read from the archive by a reader
    * with the right to see deleted text).
    */
  val archive: Fields[
    "fromarchive" *: "toarchive" *: EmptyTuple,
    Boolean *: Boolean *: EmptyTuple
  ] =
    flag("fromarchive", Gate.Always) ++ flag("toarchive", Gate.Always)

  /** What MediaWiki sends without `prop` (`diff`, `ids`, `title`), with the flags it always sends.
    */
  val default = diff ++ ids ++ title ++ visibility ++ archive

  /** Revision `from` against revision `to`, the [[default]] selection. */
  def revisions(from: Long, to: Long): ApiCall[default.Row] = revisions(from, to, default)

  /** Revision `from` against revision `to`. */
  def revisions[N <: Tuple, V <: Tuple](
      from: Long,
      to: Long,
      fields: Fields[N, V]
  ): ApiCall[RowOf[N, V]] =
    apply(fields, CompareParams().fromrev(from).torev(to))

  /** `params` must name both sides. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: CompareParams
  ): ApiCall[RowOf[N, V]] =
    val meta = CompareParams.meta
    ApiCall {
      val slots = wireName(meta, "slots")
      if params.contains(slots) then
        throw IllegalArgumentException(
          s"$slots is set: the server then answers one body per slot (bodies), not the body a " +
            "selection reads; send it with wiki.request"
        )
      meta.request(propParameter(meta, fields, params.toParams))
    }(response => fields.decode(objectOf(response.body("compare"), meta.name)))
