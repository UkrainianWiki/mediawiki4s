package ua.org.wikimedia.mediawiki4s.replicas

import java.time.Instant
import java.time.temporal.ChronoUnit

import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.modules.CategoryMembersParams.Dir
import ua.org.wikimedia.mediawiki4s.record.PageRecord
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** What the live specs ask about: pages, files and users that the wikis' API names when the specs
  * run, so none is written down here. Each is asked for when first needed.
  */
final class LiveQuestions:
  import LiveQuestions.*

  val uk: WikiAnswers = WikiAnswers(Wiki("uk.wikipedia.org"))
  val commons: WikiAnswers = WikiAnswers(Wiki("commons.wikimedia.org"))

  /** The pages that came into [[PageCategory]] last, the newest page first. */
  lazy val manyPages: Vector[PageRecord] =
    uk.membersByTime(PageCategory, Namespace.Main, Dir.Desc, Many).sortBy(_.pageId.value).reverse

  /** The pages compared. */
  lazy val pages: Vector[PageRecord] = manyPages.take(Few)

  /** The files that came into [[FileCategory]] first, the oldest page first: of old files more have
    * several versions.
    */
  lazy val manyFiles: Vector[PageRecord] =
    commons.membersByTime(FileCategory, Namespace.File, Dir.Asc, Many).sortBy(_.pageId.value)

  /** The files compared. */
  lazy val files: Vector[PageRecord] = manyFiles.take(Few)

  lazy val latestEdits: Map[Long, LatestEdit] = uk.latestEdits(pages.map(_.pageId))

  /** The users who edited the pages last. */
  lazy val users: Vector[UserTarget.Actor] = latestEdits.values.flatMap(_.user).toVector.distinct

  /** Those of the users who have an account. */
  lazy val accounts: Vector[UserName] = users.flatMap(_.account).distinct

  lazy val manyAccounts: Vector[UserName] = uk.someAccounts(Many)

  /** The start of the day, in UTC, on which most of the pages were edited last, of the edits made
    * before `until`.
    */
  def busiestDay(until: Instant): Instant =
    val days = latestEdits.values.toVector
      .map(_.at)
      .filter(_.isBefore(until))
      .map(_.truncatedTo(ChronoUnit.DAYS))
    days.distinct.maxBy(day => (days.count(_ == day), day))

object LiveQuestions:

  /** How many items of a kind are compared with the API's. */
  val Few: Int = 50

  /** How many go out in one query of a lookup, which is timed. */
  val Many: Int = WikiReplica.ListSize

  /** Small rivers of Ukraine. */
  val PageCategory: CategoryName = CategoryName("Малі річки України")

  /** The photos of a castle. */
  val FileCategory: CategoryName = CategoryName("Khotyn Fortress")

  /** The box of a lighthouse, on some fifty pages. */
  val RareTemplate: Title = Title(Namespace.Template, TitleText("Картка:Маяк"))

  /** The list of a page's sources, on over a million pages. */
  val CommonTemplate: Title = Title(Namespace.Template, TitleText("Reflist"))

  /** The name of the file whose page is `file`. */
  def nameOf(file: PageRecord): FileName = FileName(file.title.text.value)

  /** `title` as the API takes it, with its namespace's canonical name. */
  def prefixed(title: Title): PageTitle =
    val name = Namespace.CanonicalNames.get(title.ns)
    PageTitle(name.fold("")(_ + ":") + title.text.value)

  /** `page`'s title as the API takes it. */
  def prefixed(page: PageRecord): PageTitle = prefixed(page.title)
