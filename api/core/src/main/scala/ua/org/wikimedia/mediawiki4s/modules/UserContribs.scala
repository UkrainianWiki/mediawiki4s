package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, optional, optionalId, required}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

import BindingSupport.{requiredActorById, selectedList, sized}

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

  /** Always sent: the user's id and the user; `userid` is `None` for an unregistered (IP)
    * contributor, for whom MediaWiki sends 0. The answer has no `anon` or `temp`, so the user is
    * read by its id ([[BindingSupport.requiredActorById]]): 0 is an IP address (or an imported
    * author, `>` in the name), any other id a [[UserTarget.Name]], a temporary account among them.
    */
  val user: Fields[
    "userid" *: "user" *: EmptyTuple,
    Option[UserId] *: UserTarget.Actor *: EmptyTuple
  ] =
    optionalId[UserId]("userid", Gate.Always) ++ requiredActorById("user", Gate.Always, "userid")

  /** `ucprop=ids`: the page and revision ids; `parentid` is `None` for a page creation (0). */
  val ids: Fields[
    "pageid" *: "revid" *: "parentid" *: EmptyTuple,
    PageId *: RevisionId *: Option[RevisionId] *: EmptyTuple
  ] =
    required[PageId]("pageid", Gate.anyOf("ids")) ++ required[RevisionId](
      "revid",
      Gate.anyOf("ids")
    ) ++
      optionalId[RevisionId]("parentid", Gate.anyOf("ids"))

  /** `ucprop=title`: the page's namespace and prefixed title. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Namespace *: PageTitle *: EmptyTuple] =
    required[Namespace]("ns", Gate.anyOf("title")) ++ required[PageTitle](
      "title",
      Gate.anyOf("title")
    )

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
        Option[UserId],
        UserTarget.Actor,
        PageId,
        RevisionId,
        Option[RevisionId],
        Namespace,
        PageTitle,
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
  def byUser(user: UserName | UserTarget.Actor): ListModule[default.Row] = byUser(user, default)

  def byUser[N <: Tuple, V <: Tuple](
      user: UserName | UserTarget.Actor,
      fields: Fields[N, V]
  ): ListModule[RowOf[N, V]] =
    apply(fields, UserContribsParams(UserContribsParams.By.Users(Seq(user))))
