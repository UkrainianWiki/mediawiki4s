package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.optional
import ua.org.wikimedia.mediawiki4s.query.Fields.optionalId
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.ListModule
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.selectedList
import BindingSupport.sized

/** The parameters of `list=usercontribs`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Usercontribs
  *
  * `ucprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.UserContribsParams

/** Response tier: selected.
  *
  * The edits of one or more users, newest first unless the params say otherwise; a row is a named
  * tuple of the selected fields. MediaWiki continues the list with `uccontinue`; it is not a
  * generator.
  *
  * `size` is labelled `bytes` (`size` is a member of every named tuple).
  * {{{
  * wiki.pager(UserContribs.byUser("ExampleUser", UserContribs.user ++ UserContribs.title)).take(10)
  * }}}
  */
object UserContribs:

  /** Always sent: the user's id and name; `userid` is `None` for an unregistered (IP) contributor,
    * for whom MediaWiki sends 0.
    */
  val user: Fields["userid" *: "user" *: EmptyTuple, Option[Long] *: String *: EmptyTuple] =
    optionalId("userid", Gate.Always) ++ required[String]("user", Gate.Always)

  /** `ucprop=ids`: the page and revision ids; `parentid` is `None` for a page creation (0). */
  val ids: Fields[
    "pageid" *: "revid" *: "parentid" *: EmptyTuple,
    Long *: Long *: Option[Long] *: EmptyTuple
  ] =
    required[Long]("pageid", Gate.anyOf("ids")) ++ required[Long]("revid", Gate.anyOf("ids")) ++
      optionalId("parentid", Gate.anyOf("ids"))

  /** `ucprop=title`: the page's namespace and prefixed title. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Int *: String *: EmptyTuple] =
    required[Int]("ns", Gate.anyOf("title")) ++ required[String]("title", Gate.anyOf("title"))

  /** `ucprop=timestamp`. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `ucprop=flags`: the edit created the page (`newpage`, the key `new`), is minor, or is the
    * page's latest revision.
    */
  val flags: Fields[
    "newpage" *: "minor" *: "top" *: EmptyTuple,
    Boolean *: Boolean *: Boolean *: EmptyTuple
  ] =
    flag("newpage", Gate.anyOf("flags"), "new") ++ flag("minor", Gate.anyOf("flags")) ++
      flag("top", Gate.anyOf("flags"))

  /** `ucprop=comment`: `comment` is `None` when the comment is hidden (`commenthidden`). */
  val comment: Fields["comment" *: "commenthidden" *: EmptyTuple, Option[
    String
  ] *: Boolean *: EmptyTuple] =
    optional[String]("comment", Gate.anyOf("comment")) ++
      flag("commenthidden", Gate.anyOf("comment"))

  /** `ucprop=size`, labelled `bytes`: `None` for a revision whose length the wiki does not have. */
  val size: Fields["bytes" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optional[Long]("bytes", Gate.anyOf("size"), "size")

  /** `ucprop=sizediff`: the change in bytes, `None` where the wiki cannot compute it. */
  val sizediff: Fields["sizediff" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optional[Long]("sizediff", Gate.anyOf("sizediff"))

  /** `ucprop=tags`. */
  val tags: Fields["tags" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("tags", Gate.anyOf("tags"))

  /** What MediaWiki sends without `ucprop`. */
  val default: Fields[
    (
        "userid",
        "user",
        "pageid",
        "revid",
        "parentid",
        "ns",
        "title",
        "timestamp",
        "comment",
        "commenthidden",
        "bytes",
        "newpage",
        "minor",
        "top"
    ),
    (
        Option[Long],
        String,
        Long,
        Long,
        Option[Long],
        Int,
        String,
        Instant,
        Option[String],
        Boolean,
        Option[Long],
        Boolean,
        Boolean,
        Boolean
    )
  ] = user ++ ids ++ title ++ timestamp ++ comment ++ size ++ flags

  /** `uclimit=max` is sent unless `params` set a limit; `params` name the users. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: UserContribsParams
  ): ListModule[RowOf[N, V]] =
    val meta = UserContribsParams.meta
    selectedList(meta, fields, sized(meta, params.toParams))

  /** The user's contributions with the [[default]] selection, `uclimit=max`. */
  def byUser(user: String): ListModule[default.Row] = byUser(user, default)

  def byUser[N <: Tuple, V <: Tuple](user: String, fields: Fields[N, V]): ListModule[RowOf[N, V]] =
    apply(fields, UserContribsParams().user(user))
