package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.ModuleError
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiResponse}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, optional, optionalId, required}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, RowOf}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageForm, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

import BindingSupport.{actorById, answerObjectOf, propParameter, wireName}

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
  * `ApiError` `missingcontent`, never with an empty [[diff]]. An empty `body` means the two sides
  * do not differ, with one exception: MediaWiki's `DifferenceEngine` skips a side whose contents
  * cannot be loaded (a missing storage blob, unrelated to revision deletion) and the server then
  * answers an empty or partial `body` with the warning `difference-bad-old-revision` or
  * `difference-bad-new-revision`; that answer fails with [[CompareError.IncompleteDiff]]. A reader
  * allowed to see the hidden text gets the diff, with the side's `texthidden` flag in
  * [[visibility]]. Other failures are `ApiError`s too: `nosuchrevid`, `missingtitle`,
  * `nosuchfromsection`, `nosuchtosection`.
  *
  * `slots` is refused inside `F`, before anything is sent: with it the server answers one body per
  * slot (`bodies`) instead of `body`; send it with `wiki.request`.
  * {{{
  * import ua.org.wikimedia.mediawiki4s.id.RevisionId
  *
  * wiki.call(Compare.revisions(RevisionId(5001), RevisionId(5002))).body
  * }}}
  */
object Compare:

  /** One side of a comparison, as the parameters that name it send it: a page by its title
    * (`{side}title`) or its id (`{side}id`), a revision (`{side}rev`), or, on the `to` side only, a
    * revision relative to the `from` side (`torelative`, [[Relative]]). A side given as a text
    * (`{side}slots` with `{side}text-{slot}`) is set with `.param`.
    */
  enum Side:

    /** The page's current revision, by the page's title: `{side}title`. */
    case Title(title: PageTitle)

    /** The page's current revision, by the page's id: `{side}id`. */
    case Id(id: PageId)

    /** The revision of this id: `{side}rev`. */
    case Rev(id: RevisionId)

    /** The revision relative to the `from` side: `torelative`. */
    case Relative(to: Compare.Relative)

  object Side:

    /** A page's side by its title, in any of the forms of [[PageForm]]. The result is a [[Title]],
      * not a [[Side]], so that it fits the `from` side, which takes no [[Relative]].
      */
    def page[A](value: A)(using form: PageForm[A]): Side.Title = Side.Title(form.title(value))

  /** The revision a `to` side is relative to the `from` side's: `torelative`'s values. */
  enum Relative(val wire: String):

    /** The revision before the `from` side's. */
    case Prev extends Relative("prev")

    /** The revision after the `from` side's. */
    case Next extends Relative("next")

    /** The page's current revision. */
    case Cur extends Relative("cur")

  /** `prop=ids`: each side's page id, `None` for a revision of a deleted page (the server sends 0);
    * each side's revision id, `None` when the side has no revision: `torelative=next` of the latest
    * revision (and `prev` of the first) gives a null revision, for which the server sends no `to*`
    * or `from*` field at all, not `null`. All `None` for a side given as a text, which omits them
    * too.
    */
  val ids: Fields[
    "fromid" *: "fromrevid" *: "toid" *: "torevid" *: EmptyTuple,
    Option[PageId] *: Option[RevisionId] *: Option[PageId] *: Option[RevisionId] *: EmptyTuple
  ] =
    optionalId[PageId]("fromid", Gate.anyOf("ids")) ++ optional[RevisionId](
      "fromrevid",
      Gate.anyOf("ids")
    ) ++
      optionalId[PageId]("toid", Gate.anyOf("ids")) ++ optional[RevisionId](
        "torevid",
        Gate.anyOf("ids")
      )

  /** `prop=title`: each side's namespace and prefixed title, `None` for a side given as a text. */
  val title: Fields[
    "fromns" *: "fromtitle" *: "tons" *: "totitle" *: EmptyTuple,
    Option[Namespace] *: Option[PageTitle] *: Option[Namespace] *: Option[PageTitle] *: EmptyTuple
  ] =
    val gate = Gate.anyOf("title")
    optional[Namespace]("fromns", gate) ++
      optional[PageTitle]("fromtitle", gate) ++
      optional[Namespace]("tons", gate) ++
      optional[PageTitle]("totitle", gate)

  /** `prop=diff`: the diff as HTML table rows (`difftype` changes the form), `""` when the two
    * sides do not differ; sent whenever asked for, unless `slots` is set (refused here).
    */
  val diff: Fields["body" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("body", Gate.anyOf("diff"))

  /** `prop=diffsize`: the length of the diff's HTML in bytes, sent whenever asked for. */
  val diffsize: Fields["diffsize" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("diffsize", Gate.anyOf("diffsize"))

  /** `prop=rel`: the revision before the `from` side and the one after the `to` side, `None` when
    * there is none or the side is not a stored revision. Selected alone with neither, the answer is
    * `[]`, read as an empty object (`BindingSupport.answerObjectOf`).
    */
  val rel: Fields[
    "prev" *: "next" *: EmptyTuple,
    Option[RevisionId] *: Option[RevisionId] *: EmptyTuple
  ] =
    optional[RevisionId]("prev", Gate.anyOf("rel")) ++
      optional[RevisionId]("next", Gate.anyOf("rel"))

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

  /** `prop=user`: each side's author and the author's id. The author is `None` when it is hidden
    * from this reader and for a side given as a text; the id is `None` likewise and for an
    * unregistered author (the server sends 0). The answer has no `anon` or `temp`, so the author is
    * read by its id ([[BindingSupport.actorById]]): a temporary account reads as a
    * [[UserTarget.Name]].
    */
  val user: Fields[
    "fromuser" *: "fromuserid" *: "touser" *: "touserid" *: EmptyTuple,
    Option[UserTarget.Actor] *: Option[UserId] *: Option[UserTarget.Actor] *: Option[UserId] *:
      EmptyTuple
  ] =
    actorById("fromuser", Gate.anyOf("user"), "fromuserid") ++ optionalId[UserId](
      "fromuserid",
      Gate.anyOf("user")
    ) ++
      actorById("touser", Gate.anyOf("user"), "touserid") ++ optionalId[UserId](
        "touserid",
        Gate.anyOf("user")
      )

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
  val visibility: Fields[
    "fromtexthidden" *: "fromuserhidden" *: "fromcommenthidden" *: "fromsuppressed" *:
      "totexthidden" *: "touserhidden" *: "tocommenthidden" *: "tosuppressed" *: EmptyTuple,
    Boolean *: Boolean *: Boolean *: Boolean *: Boolean *: Boolean *: Boolean *: Boolean *:
      EmptyTuple
  ] =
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
  val default: Fields[
    "body" *: "fromid" *: "fromrevid" *: "toid" *: "torevid" *: "fromns" *: "fromtitle" *: "tons" *:
      "totitle" *: "fromtexthidden" *: "fromuserhidden" *: "fromcommenthidden" *:
      "fromsuppressed" *: "totexthidden" *: "touserhidden" *: "tocommenthidden" *: "tosuppressed" *:
      "fromarchive" *: "toarchive" *: EmptyTuple,
    String *: Option[PageId] *: Option[RevisionId] *: Option[PageId] *: Option[RevisionId] *:
      Option[Namespace] *: Option[PageTitle] *: Option[Namespace] *: Option[PageTitle] *: Boolean *:
      Boolean *: Boolean *: Boolean *: Boolean *: Boolean *: Boolean *: Boolean *: Boolean *:
      Boolean *: EmptyTuple
  ] = diff ++ ids ++ title ++ visibility ++ archive

  /** Revision `from` against revision `to`, the [[default]] selection. */
  def revisions(from: RevisionId, to: RevisionId): ApiCall[default.Row] =
    revisions(from, to, default)

  /** Revision `from` against revision `to`. */
  def revisions[N <: Tuple, V <: Tuple](
      from: RevisionId,
      to: RevisionId,
      fields: Fields[N, V]
  ): ApiCall[RowOf[N, V]] =
    apply(fields, CompareParams().from(Side.Rev(from)).to(Side.Rev(to)))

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
    } { response =>
      CompareError.check(response)
      fields.decode(answerObjectOf(response.body("compare"), meta.name))
    }

/** What `action=compare` can fail with beyond the errors every request has. */
sealed abstract class CompareError(message: String) extends ModuleError(message)

object CompareError:

  /** The answer's diff is incomplete: the server could not load one side's contents and warned
    * (`code` is `difference-bad-old-revision` or `difference-bad-new-revision`), so an empty `body`
    * would not mean that the sides do not differ.
    */
  final case class IncompleteDiff(code: String, text: String)
      extends CompareError(s"incomplete diff, the server warned $code: $text")

  private val badSide = Set("difference-bad-old-revision", "difference-bad-new-revision")

  private[modules] def check(response: ApiResponse): Unit =
    response.warnings.find(w => badSide.contains(w.code)).foreach { w =>
      throw IncompleteDiff(w.code, w.text)
    }
