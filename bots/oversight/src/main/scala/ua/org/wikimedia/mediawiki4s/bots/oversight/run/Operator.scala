package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.{Plan, SitePlan, Stop}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{CleanKind, Outcome}
import ua.org.wikimedia.mediawiki4s.bots.oversight.write.{SiteOutcome, Verification}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The person running the bot, as a [[Run]] sees them: the questions it asks, as typed answers, and
  * what it tells, as [[RunEvent]] values. The console ([[ConsoleOperator]]) asks and prints; a web
  * application would ask with forms and show pages. Nothing given to an operator holds a sensitive
  * string unmasked: titles and previews are masked before they reach it.
  */
trait Operator:

  /** The sensitive strings, typed with the echo off (asked only without a strings file). */
  def sensitiveStrings(): Vector[String]

  /** Whether to apply the stop shown by [[RunEvent.StopFirstPlan]] before the search. */
  def confirmStopFirst(): Boolean

  /** Whether, and how, to apply the plan shown by [[RunEvent.PlanShown]]. */
  def chooseApply(): ApplyChoice

  /** Whether to send the planned global lock (asked with [[ApplyChoice.PerWiki]]). */
  def confirmGlobalLock(): Boolean

  /** Whether to apply the plan of the wiki `siteId`. */
  def confirmSite(siteId: String): Boolean

  def tell(event: RunEvent): Unit

  /** The run's end, told once, last. */
  def finished(result: RunResult): Unit

/** The answer to "apply?". */
enum ApplyChoice:
  case Yes, PerWiki, No

/** What a run tells its operator, in order. */
enum RunEvent:

  /** `--search-strings`: the strings will reach the wikis' search, whose logs keep them. */
  case SearchWarning

  case StringsReadFromFile
  case NoGlobalAccount
  case LoggedIn(siteId: String, writers: Int)

  /** A stop first could not read the wiki `siteId`; `why` is a `SafeError` description. */
  case CannotStopFirst(siteId: String, why: String)

  case NothingToStop

  /** The stop to apply before the search: the global lock and the local blocks. */
  case StopFirstPlan(lock: Option[Stop.GlobalLock], blocks: Vector[Stop.LocalBlock])

  case NotStoppedFirst

  /** The global lock was sent; its outcome. */
  case GlobalLockSent(outcome: Outcome)

  /** A block of the stop first was sent; its outcome, and that of hiding its log entry. */
  case StopFirstBlock(block: Stop.LocalBlock, outcome: Outcome, entry: Option[Outcome])

  /** The operator's rights on the wiki `siteId` that bear on the run. */
  case RightsShown(siteId: String, rights: Vector[RightShown])

  case PlanShown(plan: PlanView)
  case NothingToApply

  /** The wikis are planned again without the global lock, because it was declined or not done. */
  case Replanned(reason: ReplanReason)

  /** A wiki's plan shown again before it is asked about. */
  case SitePlanShown(site: SiteView)

  case NothingApplied

  /** The operator asked the run to stop (Ctrl-C) and the writes then in flight have ended: nothing
    * more is read, asked or written, and the run ends with what is left.
    */
  case RunStopped

  /** The apply on the wiki `siteId` stopped; `why` is a `SafeError` description. */
  case ApplyStopped(siteId: String, why: String)

  /** The wiki `siteId` could not be read again; `why` is a `SafeError` description. */
  case NotVerified(siteId: String, why: String)

  /** The run report, the hand-offs and the plan's state, ready for the operator. */
  case Reported(report: RunReport)

  case PlanSaved

  /** The plan could not be saved; `why` is a `SafeError` description. */
  case PlanNotSaved(why: String)

/** Whether the operator has the right `right` on a wiki. */
final case class RightShown(right: String, has: Boolean)

/** Why the wikis were planned again without the global lock. */
enum ReplanReason:
  case LockDeclined, LockNotDone

/** A wiki not searched, with why: the bot's own text or a `SafeError` description. */
final case class NotSearched(siteId: String, why: String)

/** The plan as the operator reviews it. `lockDoneBeforeSearch`: a stop first already locked. */
final case class PlanView(
    global: Option[Stop.GlobalLock],
    lockDoneBeforeSearch: Boolean,
    sites: Vector[SiteView],
    notSearched: Vector[NotSearched]
)

/** One wiki's plan as the operator reviews it, each clean edit's title masked ([[Display]]).
  * `blockDoneBeforeSearch`: a stop first already blocked the account there.
  */
final case class SiteView(plan: SitePlan, blockDoneBeforeSearch: Boolean, clean: Vector[CleanView])

/** A clean edit as the operator reviews it: its page's title masked whole, its preview masked
  * before it was cut ([[PlannerSite]]).
  */
final case class CleanView(pageId: PageId, maskedTitle: String, kind: CleanKind, preview: String)

/** What a run did, for [[Report]]: the plan applied, the global lock's outcome, each wiki's outcome
  * and verification, the wikis not searched and what the operator declined.
  */
final case class RunReport(
    plan: Plan,
    global: Option[Outcome],
    outcomes: Vector[SiteOutcome],
    checks: Vector[Verification],
    notSearched: Vector[NotSearched],
    declined: Declined
)
