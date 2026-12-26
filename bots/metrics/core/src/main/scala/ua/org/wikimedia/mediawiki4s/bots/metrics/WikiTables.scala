package ua.org.wikimedia.mediawiki4s.bots.metrics

import scala.concurrent.duration.FiniteDuration

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.record.FileSummary
import ua.org.wikimedia.mediawiki4s.replicas.{Account, Page, WikiReplica}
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
