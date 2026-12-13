package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{ApiError, ModuleError, PageOps, RetriesExhausted, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Site}
import ua.org.wikimedia.mediawiki4s.model.{BlockResult, EditResult, RevisionDeleteResult}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult

/** The [[SiteWriter]] of one wiki, on the library's typed writes. A typed refusal (a `ModuleError`)
  * is `Outcome.Refused` with its code only ([[WikiSiteWriter.refusal]]); any other failure
  * (transport, HTTP, an unreadable answer) fails in `F`, for the applier to report.
  */
final class WikiSiteWriter[F[_]](val site: Site, wiki: Wiki[F]) extends SiteWriter[F]:
  import WikiSiteWriter.*

  private given m: MonadError[F] = wiki.monad

  /** An infinite block of the account, its name hidden when `hideName`, replacing the account's
    * block when `reblock` (one that does not stop it; without `reblock` the wiki answers
    * `alreadyblocked`).
    */
  def block(name: String, hideName: Boolean, reblock: Boolean, reason: String): F[Outcome] =
    val params = BlockParams().user(name).expiry("infinite").reason(reason)
    val named = if hideName then params.hidename() else params
    refused(m.map(wiki.call(Block(if reblock then named.reblock() else named))) {
      case BlockResult.Blocked(_, _, _, _) => Outcome.Done
      case BlockResult.DryRun(_)           => DryRunOutcome
    })

  /** One `revisiondelete` with suppression for the suppression's ids: `Text` and `Target` hide the
    * content (a log entry's action and target), `Summary` the comment, `Author` the user. The
    * target is sent when the suppression has one (a revision's or an archived revision's page).
    *
    * A deleted revision is named by its timestamp, which is how `revisiondelete` selects archived
    * revisions (`RevDelArchiveList`, MediaWiki 1.43: `ar_timestamp` on the target page; its answer
    * names each item by its revision id): the timestamps are read first by revision id
    * (`prop=deletedrevisions`), and an id the wiki does not hold as deleted is
    * `Refused("notdeleted")` without being sent. Another deleted revision of the page with the same
    * timestamp to the second is hidden with it.
    */
  def suppress(s: Suppression, reason: String): F[Vector[ItemOutcome]] =
    if s.itemType != ItemType.Archive then sendSuppression(s, s.ids.map(_.toString), reason)
    else
      m.flatMap(deletedTimestamps(s.ids)) { stamps =>
        val (known, unknown) = s.ids.partition(stamps.contains)
        val absent = unknown.map(id =>
          ItemOutcome(ItemRef(site, s.itemType, id, None, s.target), Outcome.Refused(NotDeleted))
        )
        val sent =
          if known.isEmpty then m.unit(Vector.empty[ItemOutcome])
          else
            sendSuppression(
              s.copy(ids = known),
              known.map(stamps).distinct.map(TsMw.format),
              reason
            )
        m.map(sent) { done =>
          val byId = (done ++ absent).map(o => o.item.id -> o).toMap
          s.ids.map(byId)
        }
      }

  /** The timestamps of deleted revisions by their ids; an id the wiki does not hold as deleted is
    * left out.
    */
  private def deletedTimestamps(ids: Vector[Long]): F[Map[Long, java.time.Instant]] =
    val request = ApiRequest(
      "query",
      "prop" -> ParamValue.Multi(Seq("deletedrevisions")),
      "revids" -> ParamValue.Multi(ids.map(_.toString)),
      "drvprop" -> ParamValue.Multi(Seq("ids", "timestamp"))
    )
    m.map(wiki.pager(request).all) { responses =>
      responses.flatMap { response =>
        val pages = response.body.objOpt
          .flatMap(_.get("query"))
          .flatMap(_.objOpt)
          .flatMap(_.get("pages"))
          .flatMap(_.arrOpt)
          .fold(Vector.empty[ujson.Value])(_.toVector)
        for
          page <- pages
          revs <- page.objOpt.flatMap(_.get("deletedrevisions")).flatMap(_.arrOpt).toVector
          rev <- revs
          id <- rev.objOpt.flatMap(_.get("revid")).flatMap(_.numOpt)
          time <- rev.objOpt.flatMap(_.get("timestamp")).flatMap(_.strOpt)
        yield id.toLong -> java.time.Instant.parse(time)
      }.toMap
    }

  /** One `revisiondelete` of `ids` (revision or log ids, or archived revisions' timestamps), each
    * outcome keyed by the suppression's id the answer names.
    */
  private def sendSuppression(
      s: Suppression,
      ids: Vector[String],
      reason: String
  ): F[Vector[ItemOutcome]] =
    def ref(id: Long) = ItemRef(site, s.itemType, id, None, s.target)
    val base = RevisionDeleteParams(typeOf(s.itemType), ids)
    val targeted =
      s.target.filter(_ => s.itemType != ItemType.Logging).fold(base)(base.target)
    val params = targeted
      .hide(s.hide.toVector.map(hideOf).distinct.sortBy(_.ordinal)*)
      .suppress(RevisionDeleteParams.Suppress.Yes)
      .reason(reason)
    def sent = m.map(wiki.call(RevisionDelete(params))) {
      case RevisionDeleteResult.Done(items) =>
        val byId = items.map(i => i.id -> i).toMap
        s.ids.map { id =>
          val outcome = byId.get(id) match
            case Some(item) if item.ok => Outcome.Done
            case Some(item) => Outcome.Refused(item.errors.headOption.fold(NoCode)(SafeError.code))
            case None       => Outcome.Refused(NotInAnswer)
          ItemOutcome(ref(id), outcome)
        }
      case RevisionDeleteResult.DryRun(_) => s.ids.map(id => ItemOutcome(ref(id), DryRunOutcome))
    }
    m.handleError(sent) { case e: ModuleError =>
      m.unit(s.ids.map(id => ItemOutcome(ref(id), Outcome.Refused(refusal(e)))))
    }

  /** `Restore`: the clean revision's text (which must belong to the page) saved over the page,
    * guarded by `baseRevId`. `Undo`: an undo of each revision, newest first (the server undoes a
    * revision against the one before it), then the redaction of what still matches; an undo the
    * wiki refuses with `nosuchrevid` (it does for a revision whose text is hidden, `ApiEditPage`,
    * MediaWiki 1.43) is passed over, and the redaction cleans what it would have. `Redact`: the
    * page's current text, read by its id, with every match replaced, saved over that page guarded
    * by the revision read (`baserevid`, `starttimestamp`); an edit conflict reads it again, at most
    * `PageOps.ConflictRetries` times.
    *
    * `Done` only when something was saved: a page whose title is not the plan's any more is
    * `Refused("moved")` (its title may now be a redirect to it), a text with nothing to redact
    * after no undo saved anything is `Refused("nochange")`, and nothing is sent in either case.
    */
  def clean(edit: CleanEdit, summary: String, matcher: Matcher): F[Outcome] =
    def done = edit.kind match
      case CleanKind.Restore(revId) => restore(edit, revId, summary)
      case CleanKind.Undo(revIds)   =>
        m.flatMap(undoAll(edit, revIds.distinct.sorted.reverse, summary)) {
          case Right(wrote) => redact(edit, summary, matcher, wrote)
          case Left(other)  => m.unit(other)
        }
      case CleanKind.Redact => redact(edit, summary, matcher, wroteBefore = false)
    refused(done)

  private def restore(edit: CleanEdit, revId: Long, summary: String): F[Outcome] =
    val text = wiki.query.revIds(Seq(revId)).prop(Revisions(Revisions.ids ++ Revisions.content))
    m.flatMap(text.pages.all) { pages =>
      val found = pages.collectFirst {
        case PageResult.Found(pageId, _, _, props, _) if props.revisions.exists(_.revid == revId) =>
          pageId -> props.revisions.find(_.revid == revId).flatMap(_.content)
      }
      found match
        case None                                       => m.unit(Outcome.Refused(NoText))
        case Some((pageId, _)) if pageId != edit.pageId => m.unit(Outcome.Refused(OtherPage))
        case Some((_, None))                            => m.unit(Outcome.Refused(NoText))
        case Some((_, Some(content)))                   =>
          val params = EditParams()
            .pageid(edit.pageId)
            .text(content)
            .summary(summary)
            .baserevid(edit.baseRevId)
            .nocreate()
          m.map(wiki.call(Edit(params)))(saved)
    }

  /** Each undo in turn; `Right(true)` when one of them saved, `Left` the first refusal. */
  private def undoAll(
      edit: CleanEdit,
      newestFirst: Vector[Long],
      summary: String
  ): F[Either[Outcome, Boolean]] =
    newestFirst.foldLeft(m.unit(Right(false): Either[Outcome, Boolean])) { (acc, revId) =>
      m.flatMap(acc) {
        case Right(wrote) =>
          val params = EditParams().pageid(edit.pageId).undo(revId).summary(summary).nocreate()
          m.map(refused(m.map(wiki.call(Edit(params)))(saved))) {
            case Outcome.Done                    => Right(true)
            case Outcome.Refused(NoChange)       => Right(wrote)
            case Outcome.Refused(HiddenRevision) => Right(wrote)
            case other                           => Left(other)
          }
        case refusal => m.unit(refusal)
      }
    }

  private def redact(
      edit: CleanEdit,
      summary: String,
      matcher: Matcher,
      wroteBefore: Boolean
  ): F[Outcome] =
    def once: F[Outcome] = wiki.withWriteSlot { pacing =>
      m.flatMap(current(edit)) {
        case Left(code)  => m.unit(Outcome.Refused(code))
        case Right(page) =>
          val text = matcher.redact(page.content)
          if text == page.content then
            m.unit(if wroteBefore then Outcome.Done else Outcome.Refused(NoChange))
          else
            val params = EditParams()
              .pageid(edit.pageId)
              .text(text)
              .summary(summary)
              .baserevid(page.revId)
              .starttimestamp(page.timestamp)
              .nocreate()
            m.map(wiki.callWith(Edit(params), pacing))(saved)
      }
    }
    def attempt(retriesLeft: Int): F[Outcome] =
      if retriesLeft == 0 then once
      else m.handleError(once) { case _: EditError.Conflict => attempt(retriesLeft - 1) }
    attempt(PageOps.ConflictRetries)

  /** The page's current revision, read by its id; `Left` a refusal code when it is missing, has
    * another title than the plan's, or its text cannot be read.
    */
  private def current(edit: CleanEdit): F[Either[String, Current]] =
    val read = wiki.query
      .pageIds(Seq(edit.pageId))
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
    m.map(read.pages.all) { pages =>
      val found = pages.collectFirst { case PageResult.Found(pageId, _, title, props, _) =>
        (pageId, title, props.revisions.headOption)
      }
      found match
        case None => Left("missingtitle")
        case Some((pageId, title, _)) if pageId != edit.pageId || title != edit.title =>
          Left(Moved)
        case Some((_, _, Some(r))) =>
          r.content.fold(Left(NoText))(c => Right(Current(r.revid, r.timestamp, c)))
        case Some(_) => Left(NoText)
    }

  /** A typed refusal as `Outcome.Refused`; anything else stays a failure in `F`. */
  private def refused(action: => F[Outcome]): F[Outcome] =
    m.handleError(action) { case e: ModuleError => m.unit(Outcome.Refused(refusal(e))) }

object WikiSiteWriter:

  private final case class Current(revId: Long, timestamp: java.time.Instant, content: String)

  /** A page whose title is not the plan's any more. */
  private[oversight] val Moved = "moved"

  /** An undo the wiki refuses: the revision, or the one before it, has its text hidden or is gone.
    */
  private val HiddenRevision = "nosuchrevid"

  /** A planned deleted revision that the wiki does not hold as deleted. */
  private val NotDeleted = "notdeleted"

  /** The form of a timestamp `revisiondelete` takes as the id of a deleted revision. */
  private val TsMw =
    java.time.format.DateTimeFormatter
      .ofPattern("yyyyMMddHHmmss")
      .withZone(java.time.ZoneOffset.UTC)

  /** A clean edit that would save nothing. */
  private[oversight] val NoChange = "nochange"

  /** A `Restore` whose clean revision belongs to another page. */
  private val OtherPage = "otherpage"

  /** A write under `WikiConfig.dryRun`, which the bot does not use: nothing was done. */
  private val DryRunOutcome = Outcome.Refused("dryrun")

  /** An item the answer of `revisiondelete` does not list. */
  private[oversight] val NotInAnswer = "notinanswer"

  /** A refused item without a code. */
  private val NoCode = "nocode"

  /** A `Restore` whose clean revision has no text this reader can read. */
  private val NoText = "notext"

  private def typeOf(t: ItemType): RevisionDeleteParams.Type = t match
    case ItemType.Revision => RevisionDeleteParams.Type.Revision
    case ItemType.Archive  => RevisionDeleteParams.Type.Archive
    case ItemType.Logging  => RevisionDeleteParams.Type.Logging

  private def hideOf(p: Part): RevisionDeleteParams.Hide = p match
    case Part.Text | Part.Target => RevisionDeleteParams.Hide.Content
    case Part.Summary            => RevisionDeleteParams.Hide.Comment
    case Part.Author             => RevisionDeleteParams.Hide.User

  private def saved(result: EditResult): Outcome = result match
    case EditResult.Saved(_, _, _, _, _, _) => Outcome.Done
    case EditResult.Unchanged(_, _)         => Outcome.Refused(NoChange)
    case EditResult.DryRun(_)               => DryRunOutcome

  /** The code of a typed refusal, printable ([[SafeError.code]]): the server's code of the first
    * `ApiError` among its causes (also behind `RetriesExhausted`), else `missingtitle` for a page
    * that `wiki.pages.edit` found missing, else the error's class name.
    */
  private[oversight] def refusal(error: ModuleError): String =
    def apiCode(e: Throwable, depth: Int): Option[String] = e match
      case null                             => None
      case _ if depth > 8                   => None
      case ApiError(code, _, _, _, _)       => Some(code)
      case RetriesExhausted(_, last)        => apiCode(last, depth + 1)
      case other if other.getCause ne other => apiCode(other.getCause, depth + 1)
      case _                                => None
    val raw = apiCode(error.getCause, 0).getOrElse(error match
      case _: EditError.Missing => "missingtitle"
      case other                => other.getClass.getSimpleName)
    SafeError.code(raw)
