package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.TemporaryNames

/** One read asked of [[FakeReads]]. */
enum Call:
  case UserPages(wiki: String)
  case TemporaryNames(wiki: String)
  case Category(wiki: String, title: String)
  case CategorySizes(wiki: String, titles: Vector[String])
  case Template(wiki: String, title: String)
  case LinkedUsers(wiki: String, page: String)
  case PageText(wiki: String, title: String)
  case Pages(wiki: String, titles: Vector[PageTitle])
  case PagesById(wiki: String, ids: Vector[PageId])
  case Begun(wiki: String, pages: Vector[PageId], period: Period)
  case Creators(wiki: String, pages: Vector[PageId])
  case Edits(wiki: String, pages: Vector[PageId], period: Period)
  case Files(wiki: String, category: String, withAuthor: Boolean)
  case Accounts(wiki: String, names: Vector[String])
  case AccountsById(wiki: String, ids: Vector[UserId])
  case EditedIn(wiki: String, names: Vector[String], period: Period)
  case Tagged(wiki: String, account: String, tag: Hashtag, period: Period)
  case SourceChanges(wiki: String, revisions: Vector[RevisionId])
  case HashtagTool(wiki: String, tag: Hashtag, period: Period)
  case RegisteredGlobally(name: String)
  case Works(wiki: String, page: Option[String])
  case EditedAnywhereBefore(name: String, at: Instant)

/** The wikis in memory. Every map is keyed by the wiki and then the title or the name, taken as
  * written; what a map lacks, the wiki lacks.
  *
  * `pages` are the articles that exist, by each title that led to them, and `history` their
  * revisions, oldest first, by the title of their facts; a page is then found by its id alone.
  * `begun` leaves the creators out unless `tellsCreators`, and what `deleted` has is gone by the
  * time anything is asked of a page. A question about a page of `unreadable`, also among others,
  * throws. `uploads` has each category's files with their authors. `activity` is when an account
  * edited a wiki, `registrations` the unified accounts' dates and `firstEdits` each account's
  * earliest edit anywhere, `None` for one that never edited. `hashtagged` has each account's edits
  * whose summary has the one tag that a spec uses, and `tool` what the hashtag tool has of each
  * wiki, with all its edits inside the period. Every read of the wiki `broken` throws its
  * `failure`, and so does the tool when `toolDown`. `works` has the works that a page links to; a
  * wiki without an entry for the page has no ProofreadPage. `texts` has the pages whose text is
  * asked for. A question about names takes `atOnce`, and one that asks who of some names edited
  * throws when a name of `lost` is among them. `userPrefixes` has what a wiki calls its user pages
  * beside `User`. `everyTagged` has the edits with a hashtag for a source that knows them all.
  * `changes` has what an edit did to the sources of its page, none where a text cannot be read.
  */
final class FakeReads(
    categories: Map[(String, String), CategoryRead] = Map.empty,
    templates: Map[(String, String), Vector[PageRef]] = Map.empty,
    links: Map[(String, String), Vector[String]] = Map.empty,
    pages: Map[(String, PageTitle), ArticleFacts] = Map.empty,
    history: Map[(String, PageTitle), Vector[Edit]] = Map.empty,
    uploads: Map[(String, String), Vector[FileFacts]] = Map.empty,
    users: Map[(String, String), AccountFacts] = Map.empty,
    activity: Map[(String, String), Vector[Instant]] = Map.empty,
    registrations: Map[String, Instant] = Map.empty,
    firstEdits: Map[String, Option[Instant]] = Map.empty,
    hashtagged: Map[(String, String), Vector[TaggedEdit]] = Map.empty,
    tool: Map[String, ToolRead] = Map.empty,
    toolDown: Boolean = false,
    broken: Option[String] = None,
    tellsCreators: Boolean = true,
    deleted: Set[PageId] = Set.empty,
    unreadable: Set[PageId] = Set.empty,
    works: Map[(String, Option[String]), WorksRead] = Map.empty,
    texts: Map[(String, String), PageText] = Map.empty,
    atOnce: Int = 50,
    lost: Set[String] = Set.empty,
    userPrefixes: Map[String, Vector[String]] = Map.empty,
    temporary: Map[String, TemporaryNames] = Map.empty,
    everyTagged: Option[AllTagged] = None,
    changes: Map[(String, RevisionId), SourceChange] = Map.empty,
    failure: String => Exception = wiki => IOException(s"$wiki cannot be read")
) extends Wikis:

  def source: ReadSource = ReadSource.Api

  def ready(wikis: Vector[String]): Unit = ()

  def timed[A](read: => A): (A, Option[AnswerAge]) = (read, None)

  /** The articles, under a name that no method has. */
  private val existing = pages
  private val listedWorks = works

  private val asked = AtomicReference(Vector.empty[Call])

  /** Every read so far, in order. */
  def calls: Vector[Call] = asked.get

  private def record(call: Call): Unit = asked.updateAndGet(_ :+ call): Unit

  def apply(wiki: String): WikiReads = new WikiReads:

    private def read[A](call: Call)(answer: => A): A =
      record(call)
      if broken.contains(wiki) then throw failure(wiki)
      answer

    def userPages: Vector[String] =
      read(Call.UserPages(wiki))("User" +: userPrefixes.getOrElse(wiki, Vector.empty))

    def temporaryNames: TemporaryNames =
      read(Call.TemporaryNames(wiki))(temporary.getOrElse(wiki, TemporaryNames(Vector("~2$1"))))

    def category(title: String): CategoryRead =
      read(Call.Category(wiki, title))(
        categories.getOrElse((wiki, title), CategoryRead(Vector.empty, 0))
      )

    def categorySizes(titles: Vector[String]): Map[String, CategorySize] =
      read(Call.CategorySizes(wiki, titles)) {
        val found = for
          title <- titles
          CategoryRead(pages, subcategories) <- categories.get((wiki, title))
          files = pages.count(_.ns == Namespace.File)
        yield title -> CategorySize(pages.size + subcategories, files)
        found.toMap
      }

    def template(title: String): Vector[PageRef] =
      read(Call.Template(wiki, title))(templates.getOrElse((wiki, title), Vector.empty))

    def linkedUsers(page: String): Vector[String] =
      read(Call.LinkedUsers(wiki, page))(links.getOrElse((wiki, page), Vector.empty))

    def pageText(title: String): Option[PageText] =
      read(Call.PageText(wiki, title))(texts.get((wiki, title)))

    def pages(titles: Vector[PageTitle]): PagesRead =
      read(Call.Pages(wiki, titles)) {
        val asked = titles.distinct
        val found = asked.flatMap(title => existing.get((wiki, title)))
        PagesRead(found.map(_.page), asked.size - found.size)
      }

    def pagesById(ids: Vector[PageId]): PagesRead =
      read(Call.PagesById(wiki, ids)) {
        val asked = ids.distinct
        val found = asked.flatMap(of)
        PagesRead(found.map(_.page), asked.size - found.size)
      }

    def begun(pages: Vector[PageFacts], period: Period): Map[PageId, Begun] =
      val ids = pages.map(_.id)
      read(Call.Begun(wiki, ids, period)) {
        val found = ids.flatMap(id => of(id).map(id -> _))
        found.map((id, facts) =>
          id -> Begun(facts.created, facts.creator.filter(_ => tellsCreators))
        )
      }.toMap

    def creators(pages: Vector[PageFacts]): Map[PageId, Actor] =
      val ids = pages.map(_.id)
      read(Call.Creators(wiki, ids)) {
        val found =
          for
            id <- ids
            facts <- of(id)
            creator <- facts.creator
          yield id -> creator
        found.toMap
      }

    def edits(pages: Vector[PageFacts], period: Period): Map[PageId, Vector[Edit]] =
      val ids = pages.map(_.id)
      read(Call.Edits(wiki, ids, period)) {
        val made = ids.map { id =>
          val all = of(id).flatMap(facts => history.get((wiki, facts.page.title)))
          id -> all.getOrElse(Vector.empty).filter(edit => period.contains(edit.at))
        }
        made.toMap
      }

    /** The page with this id that is still there. */
    private def of(id: PageId): Option[ArticleFacts] =
      if unreadable(id) then throw IOException(s"page ${id.toString} cannot be read")
      existing
        .collectFirst { case ((`wiki`, _), facts) if facts.page.id == id => facts }
        .filterNot(_ => deleted(id))

    def files(category: String, withAuthor: Boolean): Vector[FileFacts] =
      read(Call.Files(wiki, category, withAuthor)) {
        val all = uploads.getOrElse((wiki, category), Vector.empty)
        if withAuthor then all else all.map(_.copy(author = None))
      }

    def accounts(names: Vector[String]): Map[String, AccountFacts] =
      read(Call.Accounts(wiki, names))(
        names.flatMap(name => users.get((wiki, name)).map(name -> _)).toMap
      )

    def accountsById(ids: Vector[UserId]): Map[UserId, AccountFacts] =
      read(Call.AccountsById(wiki, ids)) {
        val found = users.collect {
          case ((`wiki`, _), facts) if ids.contains(facts.id) => facts.id -> facts
        }
        found.toMap
      }

    def namesAtOnce: Int = atOnce

    def editedIn(names: Set[String], period: Period): Set[String] =
      read(Call.EditedIn(wiki, names.toVector.sorted, period)) {
        if names.exists(lost) then throw IOException("a name cannot be asked about")
        names.filter(name => activity.getOrElse((wiki, name), Vector.empty).exists(period.contains))
      }

    def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit] =
      read(Call.Tagged(wiki, account, tag, period))(
        hashtagged.getOrElse((wiki, account), Vector.empty).filter(edit => period.contains(edit.at))
      )

    def allTagged(tag: Hashtag, period: Period): Option[AllTagged] = everyTagged

    def sourceChanges(revisions: Vector[RevisionId]): Map[RevisionId, SourceChange] =
      read(Call.SourceChanges(wiki, revisions))(
        revisions.flatMap(id => changes.get((wiki, id)).map(id -> _)).toMap
      )

    def editedPages(accounts: Set[UserId], period: Period): Option[Map[UserId, EditedPages]] = None

    def works(page: Option[String]): Option[WorksRead] =
      read(Call.Works(wiki, page))(listedWorks.get((wiki, page)))

    def proofread(
        works: WorksRead,
        all: Boolean,
        accounts: Set[UserId],
        period: Period
    ): Option[ProofreadRead] = None

    def editedWorks(
        works: WorksRead,
        all: Boolean,
        accounts: Set[UserId],
        period: Period
    ): Option[WorksEditors] = None

  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
    record(Call.HashtagTool(wiki, tag, period))
    if toolDown then throw HashtagToolNotAnswering("502", None)
    tool.getOrElse(wiki, ToolRead(Map.empty))

  def registeredGlobally(name: String): Option[Instant] =
    record(Call.RegisteredGlobally(name))
    registrations.get(name)

  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
    record(Call.EditedAnywhereBefore(name, at))
    firstEdits.get(name).map(_.exists(_.isBefore(at)))
