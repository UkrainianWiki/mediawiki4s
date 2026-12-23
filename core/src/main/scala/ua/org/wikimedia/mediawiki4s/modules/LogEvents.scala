package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import ua.org.wikimedia.mediawiki4s.title.Namespace

import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, optional, optionalId, required}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, ListModule, RowOf}
import ujson.Obj

import BindingSupport.{selectedList, sized}

/** The parameters of `list=logevents`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Logevents
  *
  * `leprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.LogEventsParams

/** Response tier: selected.
  *
  * The entries of the logs, newest first unless the params say otherwise (`ledir`); filter by
  * performer with `LogEventsParams.user`, by target with `title`, by log with `type` or `action`. A
  * row is a named tuple of the selected fields. MediaWiki continues the list with `lecontinue`; it
  * is not a generator.
  *
  * A part of an entry can be hidden (revision deletion of a log entry): the action (its target and
  * details), the performer or the comment. The server then sends a flag and leaves the part out for
  * a reader without the right to see it (`ApiQueryLogEvents::extractRowInfo`), so those fields are
  * `Option`; [[visibility]] selects the flags.
  * {{{
  * wiki.pager(LogEvents(LogEvents.default, LogEventsParams().user("ExampleUser"))).take(10)
  * }}}
  */
object LogEvents:

  /** `leprop=ids`: the log id; the id of the target page, `None` when the target does not exist
    * (the server sends 0) or the action is hidden; `logpage`, the page id the entry was made for
    * (`None` likewise); `revid`, the revision the entry belongs to, sent only when there is one and
    * the action is not hidden.
    */
  val ids: Fields[
    "logid" *: "pageid" *: "logpage" *: "revid" *: EmptyTuple,
    LogId *: Option[PageId] *: Option[PageId] *: Option[RevisionId] *: EmptyTuple
  ] =
    required[LogId]("logid", Gate.anyOf("ids")) ++ optionalId[PageId](
      "pageid",
      Gate.anyOf("ids")
    ) ++
      optionalId[PageId]("logpage", Gate.anyOf("ids")) ++ optional[RevisionId](
        "revid",
        Gate.anyOf("ids")
      )

  /** `leprop=title`: the target's namespace and prefixed title, `None` when the action is hidden
    * from this reader.
    */
  val title
      : Fields["ns" *: "title" *: EmptyTuple, Option[Namespace] *: Option[String] *: EmptyTuple] =
    optional[Namespace]("ns", Gate.anyOf("title")) ++ optional[String]("title", Gate.anyOf("title"))

  /** `leprop=type`: the log (`logtype`, the key `type`) and the action, sent for every entry. */
  val `type`: Fields["logtype" *: "action" *: EmptyTuple, String *: String *: EmptyTuple] =
    required[String]("logtype", Gate.anyOf("type"), "type") ++
      required[String]("action", Gate.anyOf("type"))

  /** `leprop=user`: the performer's name, `None` when it is hidden from this reader; `anon` for an
    * unregistered performer and `temp` for a temporary account, both `false` when the performer is
    * hidden.
    */
  val user: Fields[
    "user" *: "anon" *: "temp" *: EmptyTuple,
    Option[String] *: Boolean *: Boolean *: EmptyTuple
  ] =
    optional[String]("user", Gate.anyOf("user")) ++ flag("anon", Gate.anyOf("user")) ++
      flag("temp", Gate.anyOf("user"))

  /** `leprop=userid`: the performer's id, `None` for an unregistered performer (the server sends 0)
    * and when the performer is hidden from this reader.
    */
  val userid: Fields["userid" *: EmptyTuple, Option[UserId] *: EmptyTuple] =
    optionalId[UserId]("userid", Gate.anyOf("userid"))

  /** `leprop=timestamp`, sent for every entry. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `leprop=comment`: `None` when the comment is hidden from this reader. */
  val comment: Fields["comment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("comment", Gate.anyOf("comment"))

  /** `leprop=parsedcomment`, HTML: `None` when the comment is hidden from this reader. */
  val parsedcomment: Fields["parsedcomment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("parsedcomment", Gate.anyOf("parsedcomment"))

  /** `leprop=details`: the entry's parameters (the key `params`), whose shape differs per log type
    * (`target_title` of a move, `duration` of a block, …); `None` when the action is hidden from
    * this reader, and when only `details` is selected for an entry without parameters (the server
    * then skips the action's block).
    */
  val details: Fields["params" *: EmptyTuple, Option[ujson.Obj] *: EmptyTuple] =
    optional[ujson.Obj]("params", Gate.anyOf("details"))

  /** `leprop=tags`: the change tags, empty when there are none. */
  val tags: Fields["tags" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("tags", Gate.anyOf("tags"))

  /** The action (target, page ids, details) is hidden; sent with `title` or `ids`. */
  val actionhidden: Fields["actionhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("actionhidden", Gate.anyOf("title", "ids"))

  /** The performer is hidden; sent with `user` or `userid`. */
  val userhidden: Fields["userhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("userhidden", Gate.anyOf("user", "userid"))

  /** The comment is hidden; sent with `comment` or `parsedcomment`. */
  val commenthidden: Fields["commenthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))

  /** A hidden part is hidden from administrators too. The server reports it only for the parts the
    * request asked about (`$anyHidden` in `extractRowInfo`), so it is offered only inside
    * [[visibility]], which asks about every part.
    */
  private val suppressed: Fields["suppressed" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("suppressed", Gate.anyOf("title", "ids", "user", "userid", "comment", "parsedcomment"))

  /** The three part flags and `suppressed`: a hidden part (action, performer or comment) is hidden
    * from administrators too. Selected alone, it asks for `title`, `user` and `comment`, so that
    * every part is reported and `suppressed` is `false` only for an entry that is not suppressed.
    */
  val visibility: Fields[
    ("actionhidden", "userhidden", "commenthidden", "suppressed"),
    (Boolean, Boolean, Boolean, Boolean)
  ] = actionhidden ++ userhidden ++ commenthidden ++ suppressed

  /** What MediaWiki sends without `leprop` (`ids`, `title`, `type`, `user`, `timestamp`, `comment`,
    * `details`), with the visibility flags those bring.
    */
  val default: Fields[
    (
        "logid",
        "pageid",
        "logpage",
        "revid",
        "ns",
        "title",
        "logtype",
        "action",
        "user",
        "anon",
        "temp",
        "timestamp",
        "comment",
        "params",
        "actionhidden",
        "userhidden",
        "commenthidden",
        "suppressed"
    ),
    (
        LogId,
        Option[PageId],
        Option[PageId],
        Option[RevisionId],
        Option[Namespace],
        Option[String],
        String,
        String,
        Option[String],
        Boolean,
        Boolean,
        Instant,
        Option[String],
        Option[Obj],
        Boolean,
        Boolean,
        Boolean,
        Boolean
    )
  ] = ids ++ title ++ `type` ++ user ++ timestamp ++ comment ++ details ++ visibility

  /** Every log, the [[default]] selection, `lelimit=max`. */
  def apply(): ListModule[default.Row] = apply(default)

  def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V]): ListModule[RowOf[N, V]] =
    apply(fields, LogEventsParams())

  /** `lelimit=max` is sent unless `params` set a limit. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: LogEventsParams
  ): ListModule[RowOf[N, V]] =
    val meta = LogEventsParams.meta
    selectedList(meta, fields, sized(meta, params.toParams))
