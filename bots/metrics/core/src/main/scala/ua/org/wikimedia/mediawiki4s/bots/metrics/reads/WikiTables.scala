package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import scala.concurrent.duration.FiniteDuration

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Period
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.{Contributor, FileSummary}
import ua.org.wikimedia.mediawiki4s.replicas.{Account, Page, Revision, WikiReplica}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, Namespace, Title}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** What the bot asks of the replica of one wiki, with the promises of the lookups of
  * [[ua.org.wikimedia.mediawiki4s.replicas.WikiReplica]]. An empty list asks nothing. A lookup that
  * fails throws a `ReplicaError`.
  */
private[metrics] trait WikiTables:

  /** How far the replica is behind the wiki. */
  def lag: FiniteDuration

  /** How far what [[members]] and [[withTemplate]] read is behind the wiki. */
  def linksLag: FiniteDuration

  def accounts(names: Vector[UserName]): Map[UserName, Account]

  def accountsById(ids: Vector[UserId]): Map[UserId, Account]

  /** The members of `category`, in every namespace. */
  def members(category: CategoryName): Vector[Page]

  /** The members of `category` in `namespace`. */
  def members(category: CategoryName, namespace: Namespace): Vector[Page]

  /** The pages of `namespace` that show `template`. */
  def withTemplate(template: Title, namespace: Namespace): Vector[Page]

  /** The versions of `files`, without those that the wiki does not have itself. */
  def uploads(files: Vector[FileName]): Map[FileName, FileSummary]

  def pages(ids: Vector[PageId]): Map[PageId, Page]

  def firstRevisions(pages: Vector[PageId]): Map[PageId, Revision]

  /** The revisions of `pages` in `period`, in no particular order. */
  def revisionsOf(pages: Vector[PageId], period: Period): Vector[Revision]

  /** The revisions in `period` whose summary holds `text`, in any case, and for which `isWanted`
    * holds; the others are not kept in memory.
    */
  def mentioning(text: String, period: Period)(isWanted: Revision => Boolean): Vector[Revision]

  /** Who of `users` made a revision in `period`. */
  def editorsAmong(users: Vector[UserName], period: Period): Set[Contributor]

  /** The tags of `revisions`; one without a tag is not in the map. */
  def tagsOf(revisions: Vector[RevisionId]): Map[RevisionId, Set[String]]

/** The tables of a replica. */
private[metrics] final class LiveTables(replica: WikiReplica) extends WikiTables:

  def lag: FiniteDuration = replica.lag

  def linksLag: FiniteDuration = replica.linksLag

  def accounts(names: Vector[UserName]): Map[UserName, Account] = replica.accounts(names)

  def accountsById(ids: Vector[UserId]): Map[UserId, Account] = replica.accountsById(ids)

  def members(category: CategoryName): Vector[Page] = replica.categoryMembers(category).toVector

  def members(category: CategoryName, namespace: Namespace): Vector[Page] =
    replica.categoryMembers(category, namespace).toVector

  def withTemplate(template: Title, namespace: Namespace): Vector[Page] =
    replica.embeddedIn(template, namespace).toVector

  def uploads(files: Vector[FileName]): Map[FileName, FileSummary] = replica.uploads(files)

  def pages(ids: Vector[PageId]): Map[PageId, Page] = replica.pages(ids)

  def firstRevisions(pages: Vector[PageId]): Map[PageId, Revision] = replica.firstRevisions(pages)

  def revisionsOf(pages: Vector[PageId], period: Period): Vector[Revision] =
    replica.revisionsOf(pages, period.from, period.until).toVector

  def mentioning(text: String, period: Period)(isWanted: Revision => Boolean): Vector[Revision] =
    replica
      .revisionsMentioning(text, period.from, period.until)
      .foldLeft(Vector.empty[Revision])((kept, one) => if isWanted(one) then kept :+ one else kept)

  def editorsAmong(users: Vector[UserName], period: Period): Set[Contributor] =
    replica
      .revisionsBy(users, period.from, period.until)
      .foldLeft(Set.empty[Contributor])((found, one) => found ++ one.record.contributor)

  def tagsOf(revisions: Vector[RevisionId]): Map[RevisionId, Set[String]] =
    replica.tagsOf(revisions)
