package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.{PageRevisions, RevisionSlot}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, flag, optional, optionalId, required}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.record.{Contributor, RevisionRecord, Sha1, Visibility}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.title.Namespace

import BindingSupport.{SelectedRows, mainSlot, objectOf, propParameter, sized}

/** The parameters of `prop=revisions`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Revisions
  *
  * `rvprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.RevisionsParams

/** Response tier: selected.
  *
  * A row holds exactly the fields that were selected, combined with `++`:
  * {{{
  * val meta = Revisions.ids ++ Revisions.timestamp ++ Revisions.user
  * wiki.query.titles(Seq("Main Page")).prop(Revisions(meta)).pages   // the latest revision
  * wiki.pager(Revisions.history("Main Page", meta)).take(100)        // the 100 latest revisions
  * }}}
  * A history has three limits: `take(n)` on its pager is the total cap, `RevisionsParams.limit(n)`
  * the size of one request, and `limitMax()` (the default) the server's ceiling.
  */
object Revisions:

  /** Most pages one request carries when revision content is selected. */
  val ContentPageLimit: Int = 50

  // The fields. A label is the response key; `size` is labelled `bytes` (a reserved name), and
  // `flags` reads the key `minor`. `parentid` and `userid` read 0 (a page creation, an anonymous
  // edit) as None; `unregistered` tells an id 0 from an absent one.

  val ids: Fields[
    "revid" *: "parentid" *: EmptyTuple,
    RevisionId *: Option[RevisionId] *: EmptyTuple
  ] =
    required[RevisionId]("revid", Gate.anyOf("ids")) ++
      optionalId[RevisionId]("parentid", Gate.anyOf("ids"))

  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp")

  val user: Fields["user" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("user")

  val userid: Fields["userid" *: EmptyTuple, Option[UserId] *: EmptyTuple] =
    optionalId[UserId]("userid")

  /** true when the server reports user id 0: an IP address or a name without a local account. */
  val unregistered: Fields["unregistered" *: EmptyTuple, Boolean *: EmptyTuple] =
    computed("unregistered", Gate.anyOf("userid"))(reportsUserIdZero)

  /** The user is suppressed: `user` and `userid` are then `None`. */
  val userhidden: Fields["userhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("userhidden", Gate.anyOf("user", "userid"))

  val anon: Fields["anon" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("anon", Gate.anyOf("user", "userid"))

  /** The edit was made by a temporary account. */
  val temp: Fields["temp" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("temp", Gate.anyOf("user", "userid"))

  val comment: Fields["comment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("comment")

  val parsedcomment: Fields["parsedcomment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("parsedcomment")

  /** The comment is suppressed: `comment` and `parsedcomment` are then `None`. */
  val commenthidden: Fields["commenthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))

  val sha1: Fields["sha1" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("sha1")

  /** The content is suppressed: `sha1` is then `None`. */
  val sha1hidden: Fields["sha1hidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("sha1hidden", Gate.anyOf("sha1"))

  /** The size in bytes. The server sends `size` for every revision when `size` is requested, a
    * revision whose text is hidden or deleted included (the size is not a hidden part), and 0 when
    * the size cannot be read (`ApiQueryRevisionsBase::extractRevisionInfo` catches the
    * `RevisionAccessException`), so a revision without it fails to decode. That 0 cannot be told
    * apart from the size of an empty revision, so [[toRecord]] gives `Some(0)` for both.
    */
  val size: Fields["bytes" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("bytes", Gate.anyOf("size"), "size")

  /** Whether the edit is marked minor. */
  val flags: Fields["minor" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("minor", Gate.anyOf("flags"))

  /** The change tags, empty when there are none. The server sends `tags` for every revision when
    * `tags` is requested, `[]` when the revision has none
    * (`ApiQueryRevisionsBase::extractRevisionInfo`), so a revision without it fails to decode.
    */
  val tags: Fields["tags" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("tags")

  /** The content of the main slot; `None` when it is hidden or missing. */
  val content: Fields["content" *: EmptyTuple, Option[String] *: EmptyTuple] =
    computed("content", Gate.anyOf("content"))(slotsOf(_).get("main").flatMap(_.content))

  /** The main slot's text is hidden (`slots.main.texthidden`); `content` is then `None` unless the
    * user may see it. The server sends the key only as `true` and only when content is requested
    * (`ApiQueryRevisionsBase::extractSlotInfo`), so a revision without it reads `false`; the field
    * itself is never absent.
    */
  val texthidden: Fields["texthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    computed("texthidden", Gate.anyOf("content"))(slotsOf(_).get("main").exists(_.texthidden))

  /** Some part of the revision is suppressed (`suppressed`), not merely deleted. The server sends
    * `true` only when it also sent a hidden flag (`userhidden`, `commenthidden`, `sha1hidden` or
    * `texthidden`) for a prop that was requested, and the revision is restricted
    * (`ApiQueryRevisionsBase::extractRevisionInfo`): `anyHidden` is set by `user`, `userid`,
    * `sha1`, `comment` and `parsedcomment` when their part is deleted, and by `content` or
    * `slotsha1` when the text is deleted. It never sends `false`, so a revision without it reads
    * `false` and the field is never absent. Selected alone it asks for `user`.
    */
  val suppressed: Fields["suppressed" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag(
      "suppressed",
      Gate.anyOf("user", "userid", "sha1", "slotsha1", "comment", "parsedcomment", "content")
    )

  /** Every slot that was sent, by role; empty when there are none. All roles need
    * `RevisionsParams().slotsAll()`; without `rvslots` only `main` is sent.
    */
  val slots: Fields["slots" *: EmptyTuple, Map[String, RevisionSlot] *: EmptyTuple] =
    computed("slots", Gate.anyOf("content"))(slotsOf)

  /** What a [[RevisionRecord]] needs, without the content; convert a row with [[toRecord]]. */
  val recordFields: Fields[
    "revid" *: "parentid" *: "timestamp" *: "user" *: "userid" *: "unregistered" *: "userhidden" *:
      "anon" *: "temp" *: "comment" *: "commenthidden" *: "bytes" *: "sha1" *: "sha1hidden" *:
      "minor" *: EmptyTuple,
    RevisionId *: Option[RevisionId] *: Instant *: Option[String] *: Option[UserId] *: Boolean *:
      Boolean *: Boolean *: Boolean *: Option[String] *: Boolean *: Long *: Option[String] *:
      Boolean *: Boolean *: EmptyTuple
  ] =
    ids ++ timestamp ++ user ++ userid ++ unregistered ++ userhidden ++ anon ++ temp ++ comment ++
      commenthidden ++ size ++ sha1 ++ sha1hidden ++ flags

  /** [[recordFields]] with the main slot's content; convert a row with [[toRecordWithContent]]. */
  val recordFieldsWithContent: Fields[
    "revid" *: "parentid" *: "timestamp" *: "user" *: "userid" *: "unregistered" *: "userhidden" *:
      "anon" *: "temp" *: "comment" *: "commenthidden" *: "bytes" *: "sha1" *: "sha1hidden" *:
      "minor" *: "content" *: "slots" *: EmptyTuple,
    RevisionId *: Option[RevisionId] *: Instant *: Option[String] *: Option[UserId] *: Boolean *:
      Boolean *: Boolean *: Boolean *: Option[String] *: Boolean *: Long *: Option[String] *:
      Boolean *: Boolean *: Option[String] *: Map[String, RevisionSlot] *: EmptyTuple
  ] =
    recordFields ++ content ++ slots

  /** The record of a revision without its content: `content` and `contentModel` are `None`, and the
    * content counts as hidden when the server hid its `sha1`.
    */
  def toRecord(row: recordFields.Row, pageId: Option[PageId] = None): RevisionRecord =
    revisionRecord(
      pageId,
      row.revid,
      row.parentid,
      row.timestamp,
      contributorOf(row.user, row.userid, row.unregistered, row.userhidden, row.anon, row.temp),
      row.userhidden,
      row.comment,
      row.commenthidden,
      Some(row.bytes),
      row.sha1,
      row.sha1hidden,
      row.minor,
      None
    )

  /** The record of a revision with the main slot's text and content model; the content counts as
    * hidden when the server hid its `sha1` or the main slot's text.
    */
  def toRecordWithContent(
      row: recordFieldsWithContent.Row,
      pageId: Option[PageId] = None
  ): RevisionRecord =
    revisionRecord(
      pageId,
      row.revid,
      row.parentid,
      row.timestamp,
      contributorOf(row.user, row.userid, row.unregistered, row.userhidden, row.anon, row.temp),
      row.userhidden,
      row.comment,
      row.commenthidden,
      Some(row.bytes),
      row.sha1,
      row.sha1hidden,
      row.minor,
      Some(row.slots.get("main"))
    )

  /** The latest revision of each page in a query: a page's row is `(revisions: Vector[row])`, empty
    * for a page without revisions.
    */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["revisions", Vector[RowOf[N, V]], Vector[RowOf[N, V]]] =
    apply(fields, RevisionsParams())

  /** A limit, a direction, a start or end (time or id), a user or an excluded user in `params`
    * fails inside `F` when the query runs: it would page through the history of every page; use
    * [[history]].
    */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: RevisionsParams
  ): PropModule["revisions", Vector[RowOf[N, V]], Vector[RowOf[N, V]]] =
    new SelectedRows(
      "revisions",
      "revisions",
      RevisionsParams.meta,
      fields,
      () => propForm(fields, params)
    ):
      override def pageLimit: Option[Int] = Option.when(fields.values("content"))(ContentPageLimit)

  /** The revisions of one page, latest first; no page, or a missing one, gives no items. */
  def history[N <: Tuple, V <: Tuple](title: String, fields: Fields[N, V]): PagedCall[RowOf[N, V]] =
    history(title, fields, RevisionsParams())

  /** Oldest first when `params` set `dir(RevisionsParams.Dir.Newer)`. Without a limit in `params`,
    * `rvlimit=max` is sent.
    */
  def history[N <: Tuple, V <: Tuple](
      title: String,
      fields: Fields[N, V],
      params: RevisionsParams
  ): PagedCall[RowOf[N, V]] =
    historyOf("titles" -> Multi(Seq(title)), fields, params)

  /** [[history]] of the page with this id. */
  def historyById[N <: Tuple, V <: Tuple](
      pageId: PageId,
      fields: Fields[N, V]
  ): PagedCall[RowOf[N, V]] =
    historyById(pageId, fields, RevisionsParams())

  def historyById[N <: Tuple, V <: Tuple](
      pageId: PageId,
      fields: Fields[N, V],
      params: RevisionsParams
  ): PagedCall[RowOf[N, V]] =
    historyOf("pageids" -> Multi(Seq(pageId.value.toString)), fields, params)

  /** [[history]] with the page: one [[model.PageRevisions]] per answer, the page's id, namespace
    * and prefixed title (as the wiki writes it: normalised, or after a move) with the answer's
    * rows. A missing or special page gives nothing; a page whose rows the params filter out all
    * (`user`) gives its page with no rows.
    */
  def historyWithPage[N <: Tuple, V <: Tuple](
      title: String,
      fields: Fields[N, V]
  ): PagedCall[PageRevisions[RowOf[N, V]]] =
    historyWithPage(title, fields, RevisionsParams())

  def historyWithPage[N <: Tuple, V <: Tuple](
      title: String,
      fields: Fields[N, V],
      params: RevisionsParams
  ): PagedCall[PageRevisions[RowOf[N, V]]] =
    pagesOf("titles" -> Multi(Seq(title)), fields, params)

  /** [[historyWithPage]] of the page with this id. */
  def historyWithPageById[N <: Tuple, V <: Tuple](
      pageId: PageId,
      fields: Fields[N, V]
  ): PagedCall[PageRevisions[RowOf[N, V]]] =
    historyWithPageById(pageId, fields, RevisionsParams())

  def historyWithPageById[N <: Tuple, V <: Tuple](
      pageId: PageId,
      fields: Fields[N, V],
      params: RevisionsParams
  ): PagedCall[PageRevisions[RowOf[N, V]]] =
    pagesOf("pageids" -> Multi(Seq(pageId.value.toString)), fields, params)

  /** The parameters `RevisionsParams` can set that put the module in enumeration mode, where it
    * pages through one page's history (paraminfo marks them `singlepageonly`); the prop form
    * refuses them.
    */
  private val EnumerationOnly: Seq[String] =
    Seq("rvlimit", "rvdir", "rvstart", "rvend", "rvstartid", "rvendid", "rvuser", "rvexcludeuser")

  /** The parameters of the prop form; an enumeration parameter fails. */
  private def propForm(
      fields: Fields[?, ?],
      params: RevisionsParams
  ): Vector[(String, ParamValue)] =
    EnumerationOnly.find(params.contains).foreach { name =>
      throw IllegalArgumentException(s"$name pages one page's history: use Revisions.history")
    }
    wire(fields, params.toParams)

  private def historyOf[N <: Tuple, V <: Tuple](
      target: (String, ParamValue),
      fields: Fields[N, V],
      params: RevisionsParams
  ): PagedCall[RowOf[N, V]] =
    PagedCall(historyRequest(target, fields, params)) { response =>
      pagesIn(response).flatMap(page => fields.decodeArray(page, "revisions"))
    }

  /** The history's answers with their page; a missing, invalid or special page gives nothing (its
    * object has `missing`, `invalid` or `special` and no `pageid`, nor a namespace and title when
    * it was asked by id).
    */
  private def pagesOf[N <: Tuple, V <: Tuple](
      target: (String, ParamValue),
      fields: Fields[N, V],
      params: RevisionsParams
  ): PagedCall[PageRevisions[RowOf[N, V]]] =
    PagedCall(historyRequest(target, fields, params)) { response =>
      pagesIn(response).flatMap { value =>
        val page = objectOf(value, "page")
        val absent = NoPage.exists(page.value.contains)
        Option.unless(absent)(PageId(page("pageid").num.toLong)).map { id =>
          PageRevisions(
            id,
            Namespace(page("ns").num.toInt),
            page("title").str,
            fields.decodeArray(page, "revisions")
          )
        }
      }
    }

  /** The keys of a page object that stands for no page with a history. */
  private val NoPage = Seq("missing", "invalid", "special")

  private def historyRequest(
      target: (String, ParamValue),
      fields: Fields[?, ?],
      params: RevisionsParams
  ): ApiRequest =
    val own = sized(RevisionsParams.meta, params.toParams)
    ApiRequest("query", Vector("prop" -> Single("revisions"), target) ++ wire(fields, own))

  /** The page objects of an answer; an absent `query` or `pages` means none. */
  private def pagesIn(response: ApiResponse): Vector[ujson.Value] =
    response.body.obj.get("query").flatMap(_.obj.get("pages")).fold(Vector.empty)(_.arr.toVector)

  /** `rvprop` from the fields, then `own` (the params' parameters, perhaps sized), then
    * `rvslots=main` for content unless the params name the slots.
    */
  private def wire(
      fields: Fields[?, ?],
      own: Vector[(String, ParamValue)]
  ): Vector[(String, ParamValue)] =
    propParameter(RevisionsParams.meta, fields, own) ++ mainSlot(RevisionsParams.meta, fields, own)

  /** `mainSlot` is `None` when no content was selected, `Some(None)` when no main slot was sent. */
  private def revisionRecord(
      pageId: Option[PageId],
      revid: RevisionId,
      parentid: Option[RevisionId],
      timestamp: Instant,
      contributor: Option[Contributor],
      userhidden: Boolean,
      comment: Option[String],
      commenthidden: Boolean,
      bytes: Option[Long],
      sha1: Option[String],
      sha1hidden: Boolean,
      minor: Boolean,
      mainSlot: Option[Option[RevisionSlot]]
  ): RevisionRecord =
    val slot = mainSlot.flatten
    RevisionRecord(
      revId = revid,
      pageId = pageId,
      parentId = parentid,
      timestamp = timestamp,
      contributor = contributor,
      comment = comment,
      minor = Some(minor),
      bytes = bytes,
      sha1 = sha1.flatMap(Sha1.fromHex),
      content = slot.flatMap(_.content),
      contentModel = slot.flatMap(_.contentmodel),
      visibility = Visibility(
        contentHidden = sha1hidden || slot.exists(_.texthidden),
        commentHidden = commenthidden,
        contributorHidden = userhidden
      )
    )

  /** The contributor of a revision or an upload (`ImageInfo` uses it too); `unregistered` tells the
    * id 0, which `userid` reads as `None`, from an absent id.
    */
  private[modules] def contributorOf(
      user: Option[String],
      userid: Option[UserId],
      unregistered: Boolean,
      userhidden: Boolean,
      anon: Boolean,
      temp: Boolean
  ): Option[Contributor] =
    val actor = user.map { name =>
      if temp then UserTarget.Temp(UserName(name))
      else if anon then
        if name.contains('>') then UserTarget.Interwiki(name) else UserTarget.Ip(name)
      else UserTarget.Name(UserName(name))
    }
    Contributor.from(actor, userid, unregistered = unregistered, hidden = userhidden)

  /** The object holds `"userid": 0`. */
  private[modules] def reportsUserIdZero(obj: ujson.Obj): Boolean =
    obj.value.get("userid") match
      case Some(ujson.Num(id)) => id == 0
      case _                   => false

  private def slotsOf(revision: ujson.Obj): Map[String, RevisionSlot] =
    revision.value.get("slots") match
      case None | Some(ujson.Null) => Map.empty
      case Some(slots)             =>
        slots.obj.iterator
          .map((role, slot) => role -> upickle.default.read[RevisionSlot](slot))
          .toMap
