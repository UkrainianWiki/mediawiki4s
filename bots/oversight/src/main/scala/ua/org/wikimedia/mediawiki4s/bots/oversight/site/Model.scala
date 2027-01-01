package ua.org.wikimedia.mediawiki4s.bots.oversight.site

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** Which parts of a revision or log entry are hidden (`suppressed`: from administrators too). */
final case class Hidden(text: Boolean, comment: Boolean, user: Boolean, suppressed: Boolean)

object Hidden:
  val Visible: Hidden = Hidden(false, false, false, false)

final case class Rev(
    pageId: PageId,
    ns: Namespace,
    title: PageTitle,
    revId: RevisionId,
    parentId: Option[RevisionId],
    timestamp: Instant,
    user: Option[UserTarget.Actor],
    comment: Option[String],
    hidden: Hidden,
    current: Boolean
)

final case class ArchivedRev(
    ns: Namespace,
    title: PageTitle,
    revId: RevisionId,
    timestamp: Instant,
    user: Option[UserTarget.Actor],
    comment: Option[String],
    content: Option[String],
    hidden: Hidden
)

/** A log entry; `hidden.text` means the action and the target are hidden. `pageId`: the page the
  * entry was made for (`logpage`), which stays with the page through moves; `None` when the entry
  * was made for no page or its action is hidden. The page may no longer exist.
  */
final case class Log(
    logId: LogId,
    logType: String,
    action: String,
    ns: Namespace,
    title: Option[PageTitle],
    user: Option[UserTarget.Actor],
    comment: Option[String],
    params: Vector[String],
    timestamp: Instant,
    hidden: Hidden,
    pageId: Option[PageId] = None
)

/** One row of the window. A log entry's row carries its type and action (`""` when they are hidden
  * from the reader, or for an edit).
  */
final case class Change(
    kind: String,
    ns: Namespace,
    title: PageTitle,
    pageId: Option[PageId],
    revId: Option[RevisionId],
    oldRevId: Option[RevisionId],
    logId: Option[LogId],
    user: Option[UserTarget.Actor],
    comment: Option[String],
    logParams: Vector[String],
    timestamp: Instant,
    logType: String = "",
    logAction: String = ""
)

/** The lines a diff removed and added, and the unchanged lines it shows around them (`context`),
  * which tell whether a change touched a string split over lines.
  */
final case class Diff(
    removed: Vector[String],
    added: Vector[String],
    context: Vector[String] = Vector.empty
)

final case class PageRef(pageId: PageId, ns: Namespace, title: PageTitle)

/** A prefixed title with its namespace, whether or not a page has it now. */
final case class TitleRef(ns: Namespace, title: PageTitle)

/** A local account. `blocked`: any block in force (partial, finite or infinite), so CentralAuth's
  * local suppression of a global hide cannot place its block here and leaves the name visible.
  * `stopped`: a block that stops the account for good, infinite and sitewide, so no block of the
  * bot's is needed.
  */
final case class LocalAccount(id: UserId, editCount: Long, blocked: Boolean, stopped: Boolean)

/** A global account. `unplaced`: ids of wikis the account is attached to or has an unattached
  * account on that the central wiki could not place (no address), so no work runs there; the report
  * lists them as wikis not searched. `hidden`: the account is already hidden (at any level), so a
  * hide asked now changes nothing on the wikis, where its local suppression may not have landed.
  */
final case class GlobalAccount(
    locked: Boolean,
    editCount: Long,
    attached: Vector[Site],
    unattached: Vector[Site],
    unplaced: Vector[String],
    hidden: Boolean = false
)

enum Part:
  case Text, Summary, Author, Target

/** The kind of an item `revisiondelete` hides, and the type of its id: a revision and a deleted
  * revision by their revision id, a log entry by its log id.
  */
enum Kind[Id](val number: Id => Long):
  case Revision extends Kind[RevisionId](_.value)
  case Archive extends Kind[RevisionId](_.value)
  case Logging extends Kind[LogId](_.value)

object Kind:

  /** The item as one of `kind`, when it is one: the one checked narrowing of an item of any kind.
    */
  def refine[Id](kind: Kind[Id], item: ItemRef[?]): Option[ItemRef[Id]] =
    item.kind match
      case `kind` => Some(item.asInstanceOf[ItemRef[Id]]) // the kind fixes the id's type
      case _      => None

/** An item of one wiki: its kind, its id, and the page and target it belongs to where known. */
final case class ItemRef[Id](
    site: Site,
    kind: Kind[Id],
    id: Id,
    pageId: Option[PageId],
    target: Option[PageTitle]
):
  /** The item without its site, page and target: what a wiki's answer names it by. */
  def key: ItemKey[Id] = ItemKey(kind, id)

  /** The id's number, as the wiki writes it. */
  def number: Long = kind.number(id)

/** An item of one wiki by kind and id. */
final case class ItemKey[Id](kind: Kind[Id], id: Id)

final case class Finding(item: ItemRef[?], parts: Set[Part], current: Boolean, preAttack: Boolean)

enum Outcome:
  case Done
  case Refused(code: String)
  case Failed(description: String) // SafeError.describe

  /** Not started: the operator asked the run to stop first
    * ([[ua.org.wikimedia.mediawiki4s.cli.StopSignal]]).
    */
  case NotSent

final case class ItemOutcome(item: ItemRef[?], outcome: Outcome)

/** A planned clean edit with its outcome. */
final case class CleanOutcome(edit: CleanEdit, outcome: Outcome)

/** One `revisiondelete`. `pageId`: the page of a revision suppression (its ids all belong to it),
  * which decides the worker that sends it ([[Dealing]]); `None` for the other types.
  */
final case class Suppression[Id](
    site: Site,
    kind: Kind[Id],
    target: Option[PageTitle],
    ids: Vector[Id],
    hide: Set[Part],
    pageId: Option[PageId] = None
):
  /** Each id as an item of the suppression's kind and target. */
  def items: Vector[ItemRef[Id]] = ids.map(ItemRef(site, kind, _, None, target))

enum CleanKind:
  case Restore(revId: RevisionId)
  case Undo(revIds: Vector[RevisionId])
  case Redact

final case class CleanEdit(
    site: Site,
    pageId: PageId,
    title: PageTitle,
    baseRevId: RevisionId,
    kind: CleanKind,
    preview: String
)

/** What a clean edit did: its outcome and the revisions it saved, oldest first. A clean edit may
  * save more than one (an undo of each of the account's revisions, then a redaction); every saved
  * revision but the last is public history, so `carrying` names those of them whose text still
  * carries a string (or could not be read back), whose text the applier suppresses. Its text shows
  * counts only.
  */
final case class CleanResult(
    outcome: Outcome,
    saved: Vector[RevisionId] = Vector.empty,
    carrying: Vector[RevisionId] = Vector.empty
):
  override def toString: String =
    s"CleanResult(${outcome.toString}, ${saved.size} saved, ${carrying.size} carrying)"
