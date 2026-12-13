package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{ApiError, ModuleError, RetriesExhausted, Wiki}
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

  /** An infinite block of the account, its name hidden when `hideName`. */
  def block(name: String, hideName: Boolean, reason: String): F[Outcome] =
    val params = BlockParams().user(name).expiry("infinite").reason(reason)
    refused(m.map(wiki.call(Block(if hideName then params.hidename() else params))) {
      case BlockResult.Blocked(_, _, _, _) => Outcome.Done
      case BlockResult.DryRun(_)           => DryRunOutcome
    })

  /** One `revisiondelete` with suppression for the suppression's ids: `Text` and `Target` hide the
    * content (a log entry's action and target), `Summary` the comment, `Author` the user. The
    * target is sent when the suppression has one (a revision's or an archived revision's page).
    */
  def suppress(s: Suppression, reason: String): F[Vector[ItemOutcome]] =
    def ref(id: Long) = ItemRef(site, s.itemType, id, None, s.target)
    val base = RevisionDeleteParams(typeOf(s.itemType), s.ids.map(_.toString))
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

  /** `Restore`: the clean revision's text saved over the page, guarded by `baseRevId`. `Undo`: an
    * undo of each revision, newest first (the server undoes a revision against the one before it),
    * then the redaction of what still matches, as `Redact`. `Redact`: the current text with every
    * match replaced, guarded by the revision it read (`wiki.pages.edit`); nothing is sent when
    * nothing matches.
    */
  def clean(edit: CleanEdit, summary: String, matcher: Matcher): F[Outcome] =
    def done = edit.kind match
      case CleanKind.Restore(revId) => restore(edit, revId, summary)
      case CleanKind.Undo(revIds)   =>
        m.flatMap(undoAll(edit, revIds.distinct.sorted.reverse, summary)) {
          case Outcome.Done => redact(edit, summary, matcher)
          case other        => m.unit(other)
        }
      case CleanKind.Redact => redact(edit, summary, matcher)
    refused(done)

  private def restore(edit: CleanEdit, revId: Long, summary: String): F[Outcome] =
    val text = wiki.query.revIds(Seq(revId)).prop(Revisions(Revisions.ids ++ Revisions.content))
    m.flatMap(text.pages.all) { pages =>
      val found = pages.collectFirst {
        case PageResult.Found(_, _, _, props, _) if props.revisions.exists(_.revid == revId) =>
          props.revisions.find(_.revid == revId).flatMap(_.content)
      }.flatten
      found match
        case None          => m.unit(Outcome.Refused(NoText))
        case Some(content) =>
          val params = EditParams()
            .pageid(edit.pageId)
            .text(content)
            .summary(summary)
            .baserevid(edit.baseRevId)
            .nocreate()
          m.map(wiki.call(Edit(params)))(saved)
    }

  private def undoAll(edit: CleanEdit, newestFirst: Vector[Long], summary: String): F[Outcome] =
    newestFirst.foldLeft(m.unit(Outcome.Done: Outcome)) { (acc, revId) =>
      m.flatMap(acc) {
        case Outcome.Done =>
          val params = EditParams().pageid(edit.pageId).undo(revId).summary(summary).nocreate()
          refused(m.map(wiki.call(Edit(params)))(saved))
        case other => m.unit(other)
      }
    }

  private def redact(edit: CleanEdit, summary: String, matcher: Matcher): F[Outcome] =
    m.map(wiki.pages.edit(edit.title, summary)(matcher.redact(_)))(saved)

  /** A typed refusal as `Outcome.Refused`; anything else stays a failure in `F`. */
  private def refused(action: => F[Outcome]): F[Outcome] =
    m.handleError(action) { case e: ModuleError => m.unit(Outcome.Refused(refusal(e))) }

object WikiSiteWriter:

  /** A write under `WikiConfig.dryRun`, which the bot does not use: nothing was done. */
  private val DryRunOutcome = Outcome.Refused("dryrun")

  /** An item the answer of `revisiondelete` does not list. */
  private val NotInAnswer = "notinanswer"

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
    case EditResult.Saved(_, _, _, _, _, _) | EditResult.Unchanged(_, _) => Outcome.Done
    case EditResult.DryRun(_)                                            => DryRunOutcome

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
