package ua.org.wikimedia.mediawiki4s.bots.oversight.site

import java.time.Instant

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Site}
import ua.org.wikimedia.mediawiki4s.id.{LogId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.{BlockResult, EditResult, RevisionDeleteResult}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName
import ua.org.wikimedia.mediawiki4s.{ApiError, ModuleError, PageOps, RetriesExhausted, Wiki}

/** The [[SiteWriter]] of one wiki, on the library's typed writes. A typed refusal (a `ModuleError`)
  * is `Outcome.Refused` with its code only ([[WikiSiteWriter.refusal]]); any other failure
  * (transport, HTTP, an unreadable answer) is thrown, for the applier to report.
  */
final class WikiSiteWriter(val site: Site, wiki: Wiki[Identity]) extends SiteWriter:
  import WikiSiteWriter.*

  /** An infinite block of the account, its name hidden when `hideName`, replacing the account's
    * block when `reblock` (one that does not stop it; without `reblock` the wiki answers
    * `alreadyblocked`).
    */
  def block(name: UserName, hideName: Boolean, reblock: Boolean, reason: String): Outcome =
    val target = if reblock then BlockParams.Target.Reblock(name) else BlockParams.Target.User(name)
    val params = BlockParams(target).expiry("infinite").reason(reason)
    refused(wiki.call(Block(if hideName then params.hidename() else params)) match
      case BlockResult.Blocked(_, _, _, _) => Outcome.Done
      case BlockResult.DryRun(_)           => DryRunOutcome)

  /** The latest block log entry the session's user made for `User:{name}` (`list=logevents`,
    * `letype=block`, `letitle`, `leuser`, newest first, one row).
    */
  def blockEntry(name: UserName): Option[LogId] =
    val me = wiki.session.userInfo
    val params = LogEventsParams()
      .`type`(LogEventsParams.Type.Block)
      .page(LogEventsParams.Page.Title(AccountPages(name).user.title))
      .user(me.user)
      .dir(LogEventsParams.Dir.Older)
      .limit(1)
    wiki.pager(LogEvents(LogEvents.ids, params)).take(1).headOption.map(_.logid)

  /** One `revisiondelete` with suppression for the suppression's ids: `Text` and `Target` hide the
    * content (a log entry's action and target), `Summary` the comment, `Author` the user. The
    * target is sent when the suppression has one (a revision's or an archived revision's page).
    *
    * A deleted revision is known to `revisiondelete` by its timestamp: `RevDelArchiveList`
    * (MediaWiki 1.43 to 1.47) selects archived revisions of the target page by `ar_timestamp`, and
    * `ApiRevisionDelete` names each item of its answer by that timestamp (`yyyyMMddHHmmss`), every
    * revision of one second being one item. So the target page's deleted revisions are read first
    * (`AllDeletedRevisions` by page, its namespace from the wiki's title codec), and then:
    *   - a planned id that is not a deleted revision of the target is `Refused("notarchived")`;
    *   - a planned id whose timestamp is shared with a deleted revision of the target that is not
    *     planned is `Refused("sametimestamp")`, since hiding it would hide that other revision too;
    *   - the rest are sent by their timestamps, and each takes the outcome of its timestamp's item.
    *
    * A refused read of the deleted revisions (an `ApiError`, such as `permissiondenied`) refuses
    * every id with its code; nothing is sent.
    */
  def suppress(s: Suppression[?], reason: String): Vector[ItemOutcome] = suppressOf(s, reason)

  /** [[suppress]] of one kind, its ids of that kind's type. */
  private def suppressOf[Id](s: Suppression[Id], reason: String): Vector[ItemOutcome] =
    def ref(id: Id) = ItemRef(site, s.kind, id, None, s.target)
    def each(answer: Either[String, Id => Outcome]) =
      s.ids.map(id => ItemOutcome(ref(id), answer.fold(Outcome.Refused(_), _(id))))
    val hide = hidden(s.hide)
    val yes = RevisionDeleteParams.Suppress.Yes
    s.kind match
      case Kind.Revision =>
        each(
          outcomes(
            RevisionDelete.revisions(s.target, s.ids, hide, Vector.empty, yes, reason)
          )
        )
      case Kind.Logging =>
        each(outcomes(RevisionDelete.logEntries(s.ids, hide, Vector.empty, yes, reason)))
      case Kind.Archive =>
        archived(s.target) match
          case Left(code)   => s.ids.map(id => ItemOutcome(ref(id), Outcome.Refused(code)))
          case Right(found) =>
            val stamps = found.map(a => a.revId -> a.timestamp).toMap
            val planned = s.ids.toSet
            val shared = found.collect { case Stamped(id, at) if !planned(id) => at }.toSet
            val (sendable, held) = s.ids.partition(id => stamps.get(id).exists(t => !shared(t)))
            val sent = s.target.filter(_ => sendable.nonEmpty)
            val answer = sent.fold(Right((_: Instant) => Outcome.Refused(NotInAnswer))) { target =>
              val at = sendable.map(stamps).distinct
              outcomes(RevisionDelete.archived(target, at, hide, Vector.empty, yes, reason))
            }
            s.ids.map { id =>
              val outcome =
                if !stamps.contains(id) then Outcome.Refused(NotArchived)
                else if held.contains(id) then Outcome.Refused(SameTimestamp)
                else answer.fold(Outcome.Refused(_), _(stamps(id)))
              ItemOutcome(ref(id), outcome)
            }

  /** The deleted revisions of the page `target` (prefixed), with their timestamps; `Left` the code
    * of a refused read.
    */
  private def archived(
      target: Option[PageTitle]
  ): Either[String, Vector[Stamped]] =
    target match
      case None        => Right(Vector.empty)
      case Some(title) =>
        try
          wiki.site.titleCodec.parse(title.value) match
            case Left(_)       => Right(Vector.empty)
            case Right(parsed) =>
              val list = AllDeletedRevisions.ofPage(
                parsed.ns,
                parsed.text,
                Revisions.ids ++ Revisions.timestamp
              )
              val pages = wiki.pager(list).all
              Right(pages.flatMap(_.revisions).map(r => Stamped(r.revid, r.timestamp)))
        catch case ApiError(code, _, _, _, _) => Left(SafeError.code(code))

  /** One `revisiondelete`: the outcome of each item the answer names (`Refused("notinanswer")` for
    * any other), or `Left` the code of a refusal of the whole request.
    */
  private def outcomes[Id](call: ApiCall[RevisionDeleteResult[Id]]): Either[String, Id => Outcome] =
    try
      wiki.call(call) match
        case RevisionDeleteResult.Done(items) =>
          val byId = items.map(i => i.id -> i).toMap
          Right((id: Id) =>
            byId.get(id) match
              case Some(item) if item.ok => Outcome.Done
              case Some(item)            =>
                Outcome.Refused(item.errors.headOption.fold(NoCode)(SafeError.code))
              case None => Outcome.Refused(NotInAnswer)
          )
        case RevisionDeleteResult.DryRun(_) => Right((_: Id) => DryRunOutcome)
    catch case e: ModuleError => Left(refusal(e))

  /** `Restore`: the clean revision's text (which must belong to the page) saved over the page,
    * guarded by `baseRevId`. `Undo`: an undo of each revision, newest first (the server undoes a
    * revision against the one before it; an undo sends no guard, since later edits are what it
    * keeps), then the redaction of what still matches; an undo the wiki refuses with `nosuchrevid`
    * (it does for a revision whose text is hidden, `ApiEditPage`, MediaWiki 1.43 to 1.47) or
    * `undofailure` (later edits conflict with it) is passed over, and the redaction, which keeps
    * the later edits, removes every match it would have. `Redact`: the page's current text, read by
    * its id, with every match replaced, saved over that page guarded by the revision read
    * (`baserevid`, `starttimestamp`); an edit conflict reads it again, at most
    * `PageOps.ConflictRetries` times.
    *
    * `Done` only when something was saved: a page whose title is not the plan's any more is
    * `Refused("moved")` (its title may now be a redirect to it), a text with nothing to redact
    * after no undo saved anything is `Refused("nochange")`, and nothing is sent in either case.
    *
    * Every revision saved is named, oldest first, also when a later step is refused. An undo's
    * revision is public history once a later one is saved over it, and may still carry a string
    * (undoing the newer of two edits leaves the older one's): the texts of the revisions saved
    * before the last are read back (one request) and those that `matcher` matches, or that cannot
    * be read, are `carrying`.
    */
  def clean(edit: CleanEdit, summary: String, matcher: Matcher): CleanResult =
    val result = edit.kind match
      case CleanKind.Restore(revId) => restore(edit, revId, summary).all
      case CleanKind.Undo(revIds)   =>
        undoAll(edit, revIds.distinct.sorted.reverse, summary) match
          case Right(saved) =>
            val step = redact(edit, summary, matcher, wroteBefore = saved.nonEmpty)
            Saved(step.outcome, saved ++ step.revId)
          case Left(refusal) => refusal
      case CleanKind.Redact => redact(edit, summary, matcher, wroteBefore = false).all
    val carrying = stillCarrying(result.revIds.dropRight(1), matcher)
    CleanResult(result.outcome, result.revIds, carrying)

  /** Those of `revIds` whose text `matcher` matches or this reader cannot read. */
  private def stillCarrying(revIds: Vector[RevisionId], matcher: Matcher): Vector[RevisionId] =
    if revIds.isEmpty then Vector.empty
    else
      val read = wiki.query.revIds(revIds).prop(Revisions(Revisions.ids ++ Revisions.content))
      val texts = read.pages.all.flatMap {
        case PageResult.Found(_, _, _, props, _) => props.revisions.map(r => r.revid -> r.content)
        case _                                   => Vector.empty
      }.toMap
      revIds.filter(id => texts.get(id).flatten.forall(matcher.matches))

  private def restore(edit: CleanEdit, revId: RevisionId, summary: String): EditStep =
    val text = wiki.query.revIds(Seq(revId)).prop(Revisions(Revisions.ids ++ Revisions.content))
    refusedStep {
      val found = text.pages.all.collectFirst {
        case PageResult.Found(pageId, _, _, props, _) if props.revisions.exists(_.revid == revId) =>
          pageId -> props.revisions.find(_.revid == revId).flatMap(_.content)
      }
      found match
        case None                                       => EditStep.refused(NoText)
        case Some((pageId, _)) if pageId != edit.pageId => EditStep.refused(OtherPage)
        case Some((_, None))                            => EditStep.refused(NoText)
        case Some((_, Some(content)))                   =>
          val params = EditParams(PageRef.Id(edit.pageId))
            .text(content)
            .summary(summary)
            .baserevid(edit.baseRevId)
            .nocreate()
          saved(wiki.call(Edit(params)))
    }

  /** Each undo in turn; `Right` the revisions saved, `Left` the first refusal with the revisions
    * saved before it.
    */
  private def undoAll(
      edit: CleanEdit,
      newestFirst: Vector[RevisionId],
      summary: String
  ): Either[Saved, Vector[RevisionId]] =
    val start: Either[Saved, Vector[RevisionId]] = Right(Vector.empty)
    // Once an undo is refused, the rest are not sent.
    newestFirst.foldLeft(start) {
      case (Right(wrote), revId) =>
        val params =
          EditParams(PageRef.Id(edit.pageId)).undo(revId).summary(summary).nocreate()
        val step = refusedStep(saved(wiki.call(Edit(params))))
        step.outcome match
          case Outcome.Done                        => Right(wrote ++ step.revId)
          case Outcome.Refused(NoChange)           => Right(wrote)
          case Outcome.Refused(c) if Unundoable(c) => Right(wrote)
          case other                               => Left(Saved(other, wrote))
      case (refusal, _) => refusal
    }

  private def redact(
      edit: CleanEdit,
      summary: String,
      matcher: Matcher,
      wroteBefore: Boolean
  ): EditStep =
    def once: EditStep = wiki.withWriteSlot { pacing =>
      current(edit) match
        case Left(code)  => EditStep.refused(code)
        case Right(page) =>
          val text = matcher.redact(page.content)
          if text == page.content then
            EditStep(if wroteBefore then Outcome.Done else Outcome.Refused(NoChange), None)
          else
            val params = EditParams(PageRef.Id(edit.pageId))
              .text(text)
              .summary(summary)
              .baserevid(page.revId)
              .starttimestamp(page.timestamp)
              .nocreate()
            saved(wiki.callWith(Edit(params), pacing))
    }
    def attempt(retriesLeft: Int): EditStep =
      if retriesLeft == 0 then once
      else
        try once
        catch case _: EditError.Conflict => attempt(retriesLeft - 1)
    refusedStep(attempt(PageOps.ConflictRetries))

  /** The page's current revision, read by its id; `Left` a refusal code when it is missing, has
    * another title than the plan's, or its text cannot be read.
    */
  private def current(edit: CleanEdit): Either[String, Current] =
    val read = wiki.query
      .pageIds(Seq(edit.pageId))
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
    val found = read.pages.all.collectFirst { case PageResult.Found(pageId, _, title, props, _) =>
      (pageId, title, props.revisions.headOption)
    }
    found match
      case None => Left(MissingTitle)
      case Some((pageId, title, _)) if pageId != edit.pageId || title != edit.title =>
        Left(Moved)
      case Some((_, _, Some(r))) =>
        r.content.fold(Left(NoText))(c => Right(Current(r.revid, r.timestamp, c)))
      case Some(_) => Left(NoText)

  /** A typed refusal as `Outcome.Refused`; anything else is thrown. */
  private def refused(action: => Outcome): Outcome =
    try action
    catch case e: ModuleError => Outcome.Refused(refusal(e))

  /** [[refused]] of a step that may name the revision it saved. */
  private def refusedStep(action: => EditStep): EditStep =
    try action
    catch case e: ModuleError => EditStep.refused(refusal(e))

object WikiSiteWriter:

  /** A deleted revision with its timestamp, the id `revisiondelete` knows it by. */
  private final case class Stamped(revId: RevisionId, timestamp: Instant)

  /** One edit's outcome, with the revision it saved. */
  private final case class EditStep(outcome: Outcome, revId: Option[RevisionId]):
    def all: Saved = Saved(outcome, revId.toVector)

  private object EditStep:
    def refused(code: String): EditStep = EditStep(Outcome.Refused(code), None)

  /** A clean edit's outcome, with every revision it saved, oldest first. */
  private final case class Saved(outcome: Outcome, revIds: Vector[RevisionId])

  /** A page the plan names that is not there any more (`ApiEditPage`'s code). */
  private val MissingTitle = "missingtitle"

  /** How deep [[refusal]] looks for an `ApiError` among an error's causes. */
  private val MaxCauseDepth = 8

  private final case class Current(revId: RevisionId, timestamp: Instant, content: String)

  /** A page whose title is not the plan's any more. */
  private[oversight] val Moved = "moved"

  /** An undo the wiki refuses that the redaction still cleans: `nosuchrevid` (the revision, or the
    * one before it, has its text hidden or is gone) and `undofailure` (later edits conflict with
    * it).
    */
  private val Unundoable: Set[String] = Set("nosuchrevid", "undofailure")

  /** A planned deleted revision that is not a deleted revision of its target page. */
  private val NotArchived = "notarchived"

  /** A planned deleted revision that shares its timestamp, the id `revisiondelete` knows it by,
    * with a deleted revision of its page that is not planned.
    */
  private[oversight] val SameTimestamp = "sametimestamp"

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

  /** The parts to hide as `hide` values, each once, in the enumeration's order. */
  private def hidden(parts: Set[Part]): Vector[RevisionDeleteParams.Hide] =
    parts.toVector.map(hideOf).distinct.sortBy(_.ordinal)

  private def hideOf(p: Part): RevisionDeleteParams.Hide = p match
    case Part.Text | Part.Target => RevisionDeleteParams.Hide.Content
    case Part.Summary            => RevisionDeleteParams.Hide.Comment
    case Part.Author             => RevisionDeleteParams.Hide.User

  /** The outcome of one edit, with the revision it saved. */
  private def saved(result: EditResult): EditStep = result match
    case EditResult.Saved(_, _, _, rev, _, _) => EditStep(Outcome.Done, Some(rev))
    case EditResult.Unchanged(_, _)           => EditStep.refused(NoChange)
    case EditResult.DryRun(_)                 => EditStep(DryRunOutcome, None)

  /** The code of a typed refusal, printable ([[SafeError.code]]): the server's code of the first
    * `ApiError` among its causes (also behind `RetriesExhausted`), else `missingtitle` for a page
    * that `wiki.pages.edit` found missing, else the error's class name.
    */
  private[oversight] def refusal(error: ModuleError): String =
    def apiCode(cause: Option[Throwable], depth: Int): Option[String] = cause.flatMap {
      case _ if depth > MaxCauseDepth       => None
      case ApiError(code, _, _, _, _)       => Some(code)
      case RetriesExhausted(_, last)        => apiCode(Some(last), depth + 1)
      case other if other.getCause ne other => apiCode(Option(other.getCause), depth + 1)
      case _                                => None
    }
    val raw = apiCode(Option(error.getCause), 0).getOrElse(error match
      case _: EditError.Missing => MissingTitle
      case other                => other.getClass.getSimpleName)
    SafeError.code(raw)
