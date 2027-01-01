package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RecentChangeId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.*
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, keyed, optional, optionalId, required}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

import BindingSupport.{actorByFlags, optionalText, selectedGenerator, sized}

/** The parameters of `list=recentchanges`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:RecentChanges
  *
  * `rcprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.RecentChangesParams

/** Response tier: selected.
  *
  * The recent changes of the wiki (edits, page creations, log entries, …), newest first; read
  * oldest first from a time with `RecentChangesParams().dir(RecentChangesParams.Dir.Newer)
  * .start(time)`. A row is a named tuple of the selected fields.
  *
  * A part of a change can be hidden (revision deletion): the performer, the comment, and for a log
  * entry its action (target and log data). The server then sends a flag and leaves the part out for
  * a reader without the right to see it (`ApiQueryRecentChanges::extractRowInfo`), so those fields
  * are `Option`; [[visibility]] selects the flags.
  *
  * One value is a `list=recentchanges` call for `wiki.pager` and the page set of
  * `wiki.query.generator`; as a generator the selection is not sent (it yields pages).
  */
object RecentChanges:

  /** The kind of a change, as `RecentChangeStore::convertSourceToType` of MediaWiki 1.47 names its
    * source: an edit, a page creation, a log entry, a page added to or removed from a category, and
    * `external` for every other source (Wikibase's changes on a client wiki).
    */
  enum ChangeType(val wire: String):
    case Edit extends ChangeType("edit")
    case New extends ChangeType("new")
    case Log extends ChangeType("log")
    case Categorize extends ChangeType("categorize")
    case External extends ChangeType("external")

  object ChangeType:
    private val byWire: Map[String, ChangeType] = values.map(t => t.wire -> t).toMap

    /** A type the binding does not know fails, naming it: a later MediaWiki that writes another one
      * needs a case here.
      */
    given FieldReader[ChangeType] = value =>
      val wire = value.str
      byWire.getOrElse(
        wire,
        throw IllegalArgumentException(s"unknown change type ${ujson.write(ujson.Str(wire))}")
      )

  /** Always sent: the kind of change (`changetype`, the key `type`). */
  val changetype: Fields["changetype" *: EmptyTuple, ChangeType *: EmptyTuple] =
    required[ChangeType]("changetype", Gate.Always, "type")

  /** `rcprop=title`: the page's namespace and prefixed title, `None` for a log entry whose action
    * is hidden from this reader.
    */
  val title: Fields["ns" *: "title" *: EmptyTuple, Option[
    Namespace
  ] *: Option[PageTitle] *: EmptyTuple] =
    optional[Namespace]("ns", Gate.anyOf("title")) ++ optional[PageTitle](
      "title",
      Gate.anyOf("title")
    )

  /** `rcprop=ids`: the change's id, always sent; the page id, the revision and the previous
    * revision, each `None` where the server sends 0 (a log entry has no revision, a page creation
    * no previous one, a log entry about a missing page no page id) and for a log entry whose action
    * is hidden from this reader.
    */
  val ids: Fields[
    "rcid" *: "pageid" *: "revid" *: "old_revid" *: EmptyTuple,
    RecentChangeId *: Option[PageId] *: Option[RevisionId] *: Option[RevisionId] *: EmptyTuple
  ] =
    required[RecentChangeId]("rcid", Gate.anyOf("ids")) ++ optionalId[PageId](
      "pageid",
      Gate.anyOf("ids")
    ) ++
      optionalId[RevisionId]("revid", Gate.anyOf("ids")) ++ optionalId[RevisionId](
        "old_revid",
        Gate.anyOf("ids")
      )

  /** `rcprop=user`: the performer, read from the flags `VocabFields::userType`, through
    * `VocabConversions` sets (`anon` for no account, `temp` for a temporary one;
    * [[BindingSupport.actorByFlags]]); `None` when it is hidden from this reader.
    */
  val user: Fields["user" *: EmptyTuple, Option[UserTarget.Actor] *: EmptyTuple] =
    actorByFlags("user", Gate.anyOf("user"))

  /** `rcprop=userid`: the performer's id, `None` for an unregistered performer (the server sends 0)
    * and when the performer is hidden from this reader.
    */
  val userid: Fields["userid" *: EmptyTuple, Option[UserId] *: EmptyTuple] =
    optionalId[UserId]("userid", Gate.anyOf("userid"))

  /** `rcprop=flags`: a bot's change, a page creation (`newpage`, the key `new`), a minor edit. */
  val flags: Fields[
    "bot" *: "newpage" *: "minor" *: EmptyTuple,
    Boolean *: Boolean *: Boolean *: EmptyTuple
  ] =
    flag("bot", Gate.anyOf("flags")) ++ flag("newpage", Gate.anyOf("flags"), "new") ++
      flag("minor", Gate.anyOf("flags"))

  /** `rcprop=sizes`: the page's length before and after, in bytes, sent for every change; the
    * server sends 0 for a length it does not have (before a page creation, around a log entry).
    */
  val sizes: Fields["oldlen" *: "newlen" *: EmptyTuple, Long *: Long *: EmptyTuple] =
    required[Long]("oldlen", Gate.anyOf("sizes")) ++ required[Long]("newlen", Gate.anyOf("sizes"))

  /** `rcprop=timestamp`, sent for every change. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `rcprop=comment`: `None` when the comment is hidden from this reader. */
  val comment: Fields["comment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("comment", Gate.anyOf("comment"))

  /** `rcprop=parsedcomment`, HTML: `None` when the comment is hidden from this reader. */
  val parsedcomment: Fields["parsedcomment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("parsedcomment", Gate.anyOf("parsedcomment"))

  /** `rcprop=redirect`: the page is a redirect. */
  val redirect: Fields["redirect" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("redirect", Gate.anyOf("redirect"))

  /** `rcprop=patrolled`: the change is patrolled, is unpatrolled for this reader, was
    * autopatrolled. Only for a reader with the `patrol` or `patrolmarks` right: the wiki refuses
    * the request otherwise (`permissiondenied`).
    */
  val patrolled: Fields[
    "patrolled" *: "unpatrolled" *: "autopatrolled" *: EmptyTuple,
    Boolean *: Boolean *: Boolean *: EmptyTuple
  ] =
    flag("patrolled", Gate.anyOf("patrolled")) ++ flag("unpatrolled", Gate.anyOf("patrolled")) ++
      flag("autopatrolled", Gate.anyOf("patrolled"))

  /** `rcprop=loginfo`: the log entry's id, log, action and parameters (`logparams`, whose shape
    * differs per log type). Sent only for a log entry (`changetype` `log`) whose action this reader
    * may see: `None` for every other change and for a hidden action. A log id of 0 reads `None`
    * too: `ApiQueryRecentChanges::extractRowInfo` writes `rc_logid`, whose schema default is 0.
    */
  val loginfo: Fields[
    "logid" *: "logtype" *: "logaction" *: "logparams" *: EmptyTuple,
    Option[LogId] *: Option[String] *: Option[String] *: Option[ujson.Obj] *: EmptyTuple
  ] =
    optionalId[LogId]("logid", Gate.anyOf("loginfo")) ++
      optional[String]("logtype", Gate.anyOf("loginfo")) ++
      optional[String]("logaction", Gate.anyOf("loginfo")) ++
      optional[ujson.Obj]("logparams", Gate.anyOf("loginfo"))

  /** A change read as its kind, with the ids that kind has ([[change]]). */
  enum Change:

    /** An edit: its revision and the one before it. */
    case Edit(revision: RevisionId, previous: RevisionId)

    /** A page creation: its first revision. */
    case New(revision: RevisionId)

    /** A log entry: its id, and the revision it made (a move's, an upload's or a protection's null
      * revision: `ManualLogEntry::getAssociatedRevId`, written as `rc_this_oldid` by
      * `RecentChangeStore::createLogRecentChange`), `None` where the server sends 0; both `None`
      * when the entry's action is hidden from this reader.
      */
    case Log(id: Option[LogId], revision: Option[RevisionId])

    /** A page added to or removed from a category, under the category's title: the page's revision
      * that did it (`CategoryMembershipChange`, `$revision->getId()`) and that edit's previous
      * revision, `None` for a page creation (`rc_last_oldid` 0).
      */
    case Categorize(revision: RevisionId, previous: Option[RevisionId])

    /** A change of another source: Wikibase's client writes the page's latest revision in both
      * (`Wikibase\Client\RecentChanges\RecentChangeFactory`), another extension what it likes;
      * `None` where the server sends 0.
      */
    case External(revision: Option[RevisionId], previous: Option[RevisionId])

  private[mediawiki4s] val RevIdKey: DeclaredKey[RevisionId] = DeclaredKey[RevisionId]("revid")
  private[mediawiki4s] val OldRevIdKey: DeclaredKey[RevisionId] =
    DeclaredKey[RevisionId]("old_revid")
  private[mediawiki4s] val LogIdKey: DeclaredKey[LogId] = DeclaredKey[LogId]("logid")

  /** `rcprop=ids|loginfo` together: the change read as its kind ([[Change]]), from its type, its
    * revision ids and its log id. A log entry whose action is hidden from this reader has neither
    * its revision ids nor its log id (`ApiQueryRecentChanges::extractRowInfo`). An edit or a page
    * creation without its revision fails, naming the key.
    */
  val change: Fields["change" *: EmptyTuple, Change *: EmptyTuple] =
    keyed(
      "change",
      Gate.allOf("ids", "loginfo"),
      Vector("type", RevIdKey.key, OldRevIdKey.key, LogIdKey.key)
    )(changeOf)

  private def changeOf(obj: ujson.Obj): Change =
    val kind = obj.value.get("type") match
      case Some(value) => reading("type")(summon[FieldReader[ChangeType]].read(value))
      case None        => throw IllegalArgumentException("field change: key type is absent")
    def id[A: IdNumber](key: DeclaredKey[A]): Option[A] = reading(key.key)(key.optionalId(obj))
    def needed(key: DeclaredKey[RevisionId]): RevisionId =
      id(key).getOrElse(
        throw IllegalArgumentException(
          s"field change: key ${key.key} is absent or 0 for a change of type ${kind.wire}"
        )
      )
    kind match
      case ChangeType.Edit       => Change.Edit(needed(RevIdKey), needed(OldRevIdKey))
      case ChangeType.New        => Change.New(needed(RevIdKey))
      case ChangeType.Log        => Change.Log(id(LogIdKey), id(RevIdKey))
      case ChangeType.Categorize => Change.Categorize(needed(RevIdKey), id(OldRevIdKey))
      case ChangeType.External   => Change.External(id(RevIdKey), id(OldRevIdKey))

  private def reading[A](key: String)(read: => A): A =
    try read
    catch
      case NonFatal(cause) =>
        throw IllegalArgumentException(s"field change: key $key: $cause", cause)

  /** `rcprop=tags`: the change tags, empty when there are none. */
  val tags: Fields["tags" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("tags", Gate.anyOf("tags"))

  /** `rcprop=sha1`: the revision's SHA-1 in hexadecimal, `None` for a change without a revision (a
    * log entry), for a revision whose hash the wiki does not have (it sends `""`) and when the
    * revision's text is hidden from this reader; `sha1hidden` when the text is hidden.
    */
  val sha1: Fields["sha1" *: "sha1hidden" *: EmptyTuple, Option[String] *: Boolean *: EmptyTuple] =
    optionalText("sha1", Gate.anyOf("sha1"), "sha1") ++ flag("sha1hidden", Gate.anyOf("sha1"))

  /** A log entry's action (target and log data) is hidden; sent with `title`, `ids` or `loginfo`.
    */
  val actionhidden: Fields["actionhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("actionhidden", Gate.anyOf("title", "ids", "loginfo"))

  /** The performer is hidden; sent with `user` or `userid`. */
  val userhidden: Fields["userhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("userhidden", Gate.anyOf("user", "userid"))

  /** The comment is hidden; sent with `comment` or `parsedcomment`. */
  val commenthidden: Fields["commenthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))

  /** A hidden part is hidden from administrators too. The server reports it only for the parts the
    * request asked about (`$anyHidden` in `extractRowInfo`), so it is offered only inside
    * [[visibility]], which asks about every part but the text.
    */
  private val suppressed: Fields["suppressed" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag(
      "suppressed",
      Gate.anyOf("title", "ids", "loginfo", "user", "userid", "comment", "parsedcomment", "sha1")
    )

  /** The three part flags and `suppressed`: a hidden part (a log entry's action, the performer or
    * the comment) is hidden from administrators too. Selected alone, it asks for `title`, `user`
    * and `comment`, so that every part but the text is reported; add [[sha1]] for a revision whose
    * text alone is suppressed, which `suppressed` otherwise does not report.
    */
  val visibility: Fields[
    ("actionhidden", "userhidden", "commenthidden", "suppressed"),
    (Boolean, Boolean, Boolean, Boolean)
  ] = actionhidden ++ userhidden ++ commenthidden ++ suppressed

  /** What MediaWiki sends without `rcprop` (`title`, `timestamp`, `ids`), with the flag those bring
    * (`actionhidden`).
    */
  val default: Fields[
    (
        "changetype",
        "ns",
        "title",
        "timestamp",
        "rcid",
        "pageid",
        "revid",
        "old_revid",
        "actionhidden"
    ),
    (
        ChangeType,
        Option[Namespace],
        Option[PageTitle],
        Instant,
        RecentChangeId,
        Option[PageId],
        Option[RevisionId],
        Option[RevisionId],
        Boolean
    )
  ] = changetype ++ title ++ timestamp ++ ids ++ actionhidden

  /** Every change, the [[default]] selection, `rclimit=max`. */
  def apply(): ListModule[default.Row] & GeneratorModule = apply(default)

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    apply(fields, RecentChangesParams())

  /** `rclimit=max` is sent unless `params` set a limit. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: RecentChangesParams
  ): ListModule[RowOf[N, V]] & GeneratorModule =
    val meta = RecentChangesParams.meta
    selectedGenerator(meta, fields, sized(meta, params.toParams))
