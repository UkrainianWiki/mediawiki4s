package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{AccountName, Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.title.Title
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** The wikis of `under`, with the edits of one activity answered from the edit history files:
  * `indexes` has them by wiki, and they know every edit before `covered`. A wiki without an index
  * is read from `under` in all, and so is every edit of a period that ends after `covered`.
  *
  * The files are as the wikis were at their version. So pages are told by their ids and accounts by
  * theirs, and both have the names that `under` gives them today. What the files cannot answer is
  * asked of `under`; a page or a hashtag that an index was not read for is a fault of the program,
  * and its exception stays one. It stands above the kept answers, so none of its own is kept.
  *
  * One is made for each activity: a page that it looked up by its id, or an account by its name, is
  * not looked up again.
  */
private[metrics] final class HistoryReads(
    under: Wikis,
    indexes: Map[String, EditIndex],
    covered: Instant
) extends Wikis:

  private val lookedUp = ConcurrentHashMap[(String, PageId), Option[PageFacts]]()
  private val idsByName = ConcurrentHashMap[(String, String), Option[UserId]]()
  private val told = ConcurrentHashMap.newKeySet[(String, Period)]()
  private val unsized = ConcurrentHashMap[(String, PageId), Unit]()

  export under.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}

  /** Whether the edits of `period` on `wiki` are read from the files. */
  def usedFor(wiki: String, period: Period): Boolean =
    indexes.contains(wiki) && period.isOverBy(covered)

  /** Whether the files tell who made an edit on `wiki` in `period`, for those whose id there is
    * known.
    */
  def tellsEditors(wiki: String, period: Period): Boolean =
    usedFor(wiki, period) && indexes(wiki).tellsEditors(period)

  /** Whether the files were asked about somebody's edits on `wiki` in `period`, and told. */
  def toldEditors(wiki: String, period: Period): Boolean = told.contains((wiki, period))

  /** How many articles' edits were asked of the wiki because the files lack the change in size of
    * one of them.
    */
  def articlesAskedOfWiki: Int = unsized.size

  def apply(wiki: String): WikiReads =
    indexes.get(wiki).fold(under(wiki))(IndexedWiki(wiki, under(wiki), _))

  /** One wiki, its edits from `index` and all else from `live`. */
  private final class IndexedWiki(wiki: String, live: WikiReads, index: EditIndex)
      extends WikiReads:

    export live.{
      accounts,
      accountsById,
      category,
      categorySizes,
      creators,
      files,
      linkedUsers,
      namesAtOnce,
      pageText,
      pages,
      sourceChanges,
      tagged,
      template,
      temporaryNames,
      userPages,
      works
    }

    /** An account is found by its id, so also one renamed since the files were made. One that the
      * wiki knows no id of is asked of the wiki.
      */
    def editedIn(names: Set[String], period: Period): Set[String] =
      if !tellsEditors(wiki, period) then live.editedIn(names, period)
      else
        val ids = idsOf(names)
        val editors = index.editorsIn(period)
        val (known, unknown) = names.partition(ids.contains)
        if known.nonEmpty then told.add((wiki, period)): Unit
        val asked = if unknown.isEmpty then Set.empty else live.editedIn(unknown, period)
        known.filter(name => editors(ids(name))) ++ asked

    def pagesById(ids: Vector[PageId]): PagesRead =
      val asked = ids.distinct
      val found = factsOf(asked)
      PagesRead(asked.flatMap(found.get), asked.count(id => !found.contains(id)))

    def begun(pages: Vector[PageFacts], period: Period): Map[PageId, Begun] =
      if !usedFor(wiki, period) then live.begun(pages, period)
      else
        val found = index.begun(pages.map(_.id).toSet, period)
        val names = namesOf(found.values.flatMap(_.first).toVector)
        val known =
          found.map((id, of) => id -> Begun(of.at, of.first.map(actor(_, names))))
        known ++ rest(pages.filterNot(page => known.contains(page.id)))(live.begun(_, period))

    /** A page without an edit in the period is asked of the wiki: the index does not tell one that
      * nobody edited from one that was deleted at the files' version and is back since.
      */
    def edits(pages: Vector[PageFacts], period: Period): Map[PageId, Vector[Edit]] =
      if !usedFor(wiki, period) then live.edits(pages, period)
      else
        val found = index.ofPages(pages.map(_.id).toSet, period).filter((_, of) => of.nonEmpty)
        val (lacking, whole) = found.partition((_, of) => of.exists(_.delta.isEmpty))
        lacking.keysIterator.foreach(id => unsized.put((wiki, id), ()))
        val names = namesOf(whole.values.flatten.toVector)
        val known = whole.map { (id, of) =>
          val sized = for
            edit <- of
            delta <- edit.delta
          yield Edit(actor(edit, names), edit.at, delta, edit.reverted, edit.restores)
          id -> sized
        }
        known ++ rest(pages.filterNot(page => known.contains(page.id)))(live.edits(_, period))

    def allTagged(tag: Hashtag, period: Period): Option[AllTagged] =
      if !usedFor(wiki, period) then live.allTagged(tag, period)
      else
        val made = index.tagged(tag, period).filterNot(of => isImported(of.edit))
        val pages = factsOf(made.map(_.page))
        val standing = for
          of <- made
          page <- pages.get(of.page)
        yield of -> page
        val names = namesOf(standing.map((of, _) => of.edit))
        val edits = standing.map { (of, page) =>
          val on = PageRef(page.ns, page.title)
          actor(of.edit, names) -> TaggedEdit(
            Some(page.id),
            on,
            of.revision,
            of.edit.at,
            of.edit.reverted,
            of.edit.restores
          )
        }
        val lost = made.filterNot(of => pages.contains(of.page)).distinctBy(_.page)
        Some(AllTagged(edits, lost.map(gone)))

    def editedPages(accounts: Set[UserId], period: Period): Option[Map[UserId, EditedPages]] =
      Option.when(usedFor(wiki, period))(
        index.pagesEditedBy(accounts, period)
      )

    def proofread(
        works: WorksRead,
        all: Boolean,
        accounts: Set[UserId],
        period: Period
    ): Option[ProofreadRead] =
      Option.when(usedFor(wiki, period))(
        index.proofread(WantedWorks(works, all), accounts, period)
      )

    def editedWorks(
        works: WorksRead,
        all: Boolean,
        accounts: Set[UserId],
        period: Period
    ): Option[WorksEditors] =
      Option.when(usedFor(wiki, period))(
        index.editorsOf(WantedWorks(works, all), accounts, period)
      )

    private def gone(of: IndexedTag): GonePage =
      val title = for
        ns <- of.ns
        text <- of.title
      yield Title(ns, text)
      GonePage(of.page, title)

    /** Whether `edit` was made on another wiki: its author has that wiki's prefix or, in an old
      * import, a name without an account, which the files mark as they do an address.
      */
    private def isImported(edit: IndexedEdit): Boolean = edit.user match
      case Some(UserTarget.Interwiki(_)) => true
      case Some(UserTarget.Ip(name))     => !AccountName.isAddress(name)
      case _                             => false

    /** The ids of those of `names` that the wiki has, those not looked up before in one call. */
    private def idsOf(names: Set[String]): Map[String, UserId] =
      val fresh = names.toVector.sorted.filterNot(name => idsByName.containsKey((wiki, name)))
      if fresh.nonEmpty then
        val found = live.accounts(fresh)
        idsByName.putAll(fresh.map(name => (wiki, name) -> found.get(name).map(_.id)).toMap.asJava)
      val known = for
        name <- names.iterator
        id <- idsByName.get((wiki, name))
      yield name -> id
      known.toMap

    /** The pages of `ids` that exist, those not looked up before in one call. */
    private def factsOf(ids: Vector[PageId]): Map[PageId, PageFacts] =
      val asked = ids.distinct
      val fresh = asked.filterNot(id => lookedUp.containsKey((wiki, id)))
      if fresh.nonEmpty then
        val found = live.pagesById(fresh).found.map(page => page.id -> page).toMap
        lookedUp.putAll(fresh.map(id => (wiki, id) -> found.get(id)).toMap.asJava)
      asked.flatMap(id => lookedUp.get((wiki, id)).map(id -> _)).toMap

    /** What the wiki answers about `pages`; an empty list asks nothing. */
    private def rest[A](pages: Vector[PageFacts])(
        ask: Vector[PageFacts] => Map[PageId, A]
    ): Map[PageId, A] =
      if pages.isEmpty then Map.empty else ask(pages)

    /** Today's names of the accounts that made `edits`, by their ids; without those that the wiki
      * lacks.
      */
    private def namesOf(edits: Vector[IndexedEdit]): Map[UserId, String] =
      val ids = for
        edit <- edits
        _ <- edit.user.collect { case name: UserTarget.Name => name }
        id <- edit.userId
      yield id
      if ids.isEmpty then Map.empty
      else live.accountsById(ids.distinct).map((id, account) => id -> account.name)

    /** Who made `edit`: an account by its name of today, else by the one the file has. */
    private def actor(edit: IndexedEdit, names: Map[UserId, String]): Actor =
      LiveReads.actor(edit.user, hidden = false) match
        case Actor.Account(name) =>
          Actor.Account(edit.userId.flatMap(names.get).getOrElse(name))
        case nameless => nameless
