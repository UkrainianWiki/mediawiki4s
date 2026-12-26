package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.{Contributor, FileSummary, FileVersionRecord}
import ua.org.wikimedia.mediawiki4s.replicas.{Account, Page, ReplicaError}
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A replica in memory. Names and titles are looked for as written. Each of its questions, the lags
  * left out, is noted by its name; `failing` fails them, and `broken` the lags too.
  */
final class FakeTables(
    people: Vector[Account] = Vector.empty,
    categories: Map[CategoryName, Vector[Page]] = Map.empty,
    templates: Map[TitleText, Vector[Page]] = Map.empty,
    files: Map[FileName, FileSummary] = Map.empty,
    behind: FiniteDuration = Duration.Zero,
    linksBehind: FiniteDuration = Duration.Zero,
    broken: Option[ReplicaError] = None,
    failing: Option[ReplicaError] = None
) extends WikiTables:

  private val asked = AtomicReference(Vector.empty[String])

  def calls: Vector[String] = asked.get

  private def ask[A](what: String)(answer: => A): A =
    asked.updateAndGet(_ :+ what): Unit
    failing.foreach(e => throw e)
    orBroken(answer)

  private def orBroken[A](answer: => A): A =
    broken.foreach(e => throw e)
    answer

  def lag: FiniteDuration = orBroken(behind)

  def linksLag: FiniteDuration = orBroken(linksBehind)

  def accounts(names: Vector[UserName]): Map[UserName, Account] =
    ask("accounts")(people.filter(of => names.contains(of.name)).map(of => of.name -> of).toMap)

  def accountsById(ids: Vector[UserId]): Map[UserId, Account] =
    ask("accountsById")(people.filter(of => ids.contains(of.id)).map(of => of.id -> of).toMap)

  def members(category: CategoryName): Vector[Page] =
    ask("members")(categories.getOrElse(category, Vector.empty))

  def members(category: CategoryName, namespace: Namespace): Vector[Page] =
    ask("members")(categories.getOrElse(category, Vector.empty).filter(_.title.ns == namespace))

  def withTemplate(template: Title, namespace: Namespace): Vector[Page] =
    ask("withTemplate")(
      templates.getOrElse(template.text, Vector.empty).filter(_.title.ns == namespace)
    )

  def uploads(asked: Vector[FileName]): Map[FileName, FileSummary] =
    ask("uploads")(files.filter((name, _) => asked.contains(name)))

object FakeTables:

  def page(id: Long, ns: Namespace, text: String, redirect: Boolean = false): Page =
    Page(PageId(id), Title(ns, TitleText(text)), redirect, 100, RevisionId(id + 7000))

  /** The versions of a file by its first, uploaded `at` by `contributor`. */
  def file(
      name: String,
      at: Instant,
      contributor: Contributor
  ): (FileName, FileSummary) =
    val title = Title(Namespace.File, TitleText(name))
    val first = FileVersionRecord(
      title,
      Some(at),
      Some(contributor),
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None
    )
    FileName(name) -> FileSummary(title, first = Some(first), versions = Some(1))
