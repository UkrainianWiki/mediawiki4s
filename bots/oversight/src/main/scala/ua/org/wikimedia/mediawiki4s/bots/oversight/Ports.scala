package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.session.UserInfo

/** What the engine reads from one wiki. Every method runs in `F`; callers bring a
  * `sttp.monad.MonadError[F]`.
  */
trait SiteReader[F[_]]:
  def site: Site
  def operator: F[UserInfo]

  /** Members of the `suppress` group. */
  def oversighters: F[Int]
  def account(name: String): F[Option[LocalAccount]]

  /** Oldest first. */
  def contributions(name: String): F[Vector[Rev]]
  def deletedContributions(name: String): F[Vector[ArchivedRev]]
  def deletedOf(ns: Int, title: String): F[Vector[ArchivedRev]]
  def logsBy(name: String): F[Vector[Log]]
  def logsAbout(title: String): F[Vector[Log]]

  /** Every change since `since`, all types, folded into `zero` one answer of the wiki at a time by
    * `step`, which may read from the wiki itself; the window is never held whole. The batches come
    * oldest first; where the recent changes do not reach `since`, every edit comes before every log
    * entry. A read that must start over (rows expired during it) folds again from `zero`.
    */
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => F[S]): F[S]

  /** The last revision before `since` (if any) first, then every later one. */
  def history(pageId: Long, since: Instant): F[Vector[Rev]]
  def revisions(revIds: Seq[Long]): F[Vector[Rev]]

  /** `None`: the reader may not see the text. */
  def content(revIds: Seq[Long]): F[Map[Long, Option[String]]]

  /** `None`: the reader may not see one side. */
  def diff(from: Long, to: Long): F[Option[Diff]]
  def backlinks(title: String): F[Vector[PageRef]]
  def subpages(ns: Int, prefix: String): F[Vector[PageRef]]
  def search(query: String): F[Vector[PageRef]]

  /** Empty without AbuseFilter. */
  def abuseLog(name: String): F[Vector[Long]]

  /** Those of `names` that are in the group `bot`. */
  def bots(names: Seq[String]): F[Set[String]]

  /** Those of `pageIds` that are pages now. */
  def existing(pageIds: Seq[Long]): F[Set[Long]]

  /** Those of `titles` (prefixed) that are pages now. */
  def pages(titles: Seq[String]): F[Vector[PageRef]]

trait SiteWriter[F[_]]:
  def site: Site
  def block(name: String, hideName: Boolean, reblock: Boolean, reason: String): F[Outcome]

  /** The id of the latest block log entry the operator made for the account `name`, if any. */
  def blockEntry(name: String): F[Option[Long]]
  def suppress(s: Suppression, reason: String): F[Vector[ItemOutcome]]

  /** The clean edit of one page; [[CleanResult.carrying]] names the revisions it saved before its
    * last whose text `matcher` still matches.
    */
  def clean(edit: CleanEdit, summary: String, matcher: Matcher): F[CleanResult]

trait Central[F[_]]:
  def account(name: String): F[Option[GlobalAccount]]
  def rights: F[Set[String]]
  def lock(name: String, hide: Boolean, reason: String): F[Outcome]
