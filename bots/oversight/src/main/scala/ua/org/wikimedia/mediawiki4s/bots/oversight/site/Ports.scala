package ua.org.wikimedia.mediawiki4s.bots.oversight.site

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, LogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** What the engine reads from one wiki. Every method blocks until the wiki has answered; a read
  * that fails throws.
  */
trait SiteReader:
  def site: Site
  def operator: UserInfo

  /** Members of the `suppress` group. */
  def oversighters: Int
  def account(name: UserName): Option[LocalAccount]

  /** Oldest first. */
  def contributions(name: UserName): Vector[Rev]
  def deletedContributions(name: UserName): Vector[ArchivedRev]
  def deletedOf(ns: Namespace, title: PageTitle): Vector[ArchivedRev]
  def logsBy(name: UserName): Vector[Log]
  def logsAbout(title: PageTitle): Vector[Log]

  /** Every change since `since`, all types, folded into `zero` one answer of the wiki at a time by
    * `step`, which may read from the wiki itself; the window is never held whole. The batches come
    * oldest first; where the recent changes do not reach `since`, every edit comes before every log
    * entry. A read that must start over (rows expired during it) folds again from `zero`.
    */
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S

  /** The last revision before `since` (if any) first, then every later one. */
  def history(pageId: PageId, since: Instant): Vector[Rev]
  def revisions(revIds: Seq[RevisionId]): Vector[Rev]

  /** `None`: the reader may not see the text. */
  def content(revIds: Seq[RevisionId]): Map[RevisionId, Option[String]]

  /** `None`: the reader may not see one side. */
  def diff(from: RevisionId, to: RevisionId): Option[Diff]
  def backlinks(title: PageTitle): Vector[PageRef]
  def subpages(ns: Namespace, prefix: PageTitle): Vector[PageRef]
  def search(query: String): Vector[PageRef]

  /** Empty without AbuseFilter. */
  def abuseLog(name: UserName): Vector[AbuseLogId]

  /** Those of `names` that are in the group `bot`. */
  def bots(names: Seq[UserName]): Set[UserName]

  /** Those of `pageIds` that are pages now. */
  def existing(pageIds: Seq[PageId]): Set[PageId]

  /** Those of `titles` (prefixed) that are pages now. */
  def pages(titles: Seq[PageTitle]): Vector[PageRef]

trait SiteWriter:
  def site: Site
  def block(name: UserName, hideName: Boolean, reblock: Boolean, reason: String): Outcome

  /** The id of the latest block log entry the operator made for the account `name`, if any. */
  def blockEntry(name: UserName): Option[LogId]
  def suppress(s: Suppression[?], reason: String): Vector[ItemOutcome]

  /** The clean edit of one page; [[CleanResult.carrying]] names the revisions it saved before its
    * last whose text `matcher` still matches.
    */
  def clean(edit: CleanEdit, summary: String, matcher: Matcher): CleanResult

trait Central:
  def account(name: UserName): Option[GlobalAccount]
  def rights: Set[String]
  def lock(name: UserName, hide: Boolean, reason: String): Outcome
