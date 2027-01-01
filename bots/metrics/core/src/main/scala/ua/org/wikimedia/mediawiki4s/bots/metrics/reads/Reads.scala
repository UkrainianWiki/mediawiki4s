package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.ReadProgress
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.TemporaryNames
import upickle.default.{ReadWriter, readwriter}

/** How the values of the port, and what is kept of them, write an instant: as ISO-8601 text. */
private[metrics] object InstantCodec:
  given ReadWriter[Instant] = readwriter[String].bimap[Instant](_.toString, Instant.parse(_))

import InstantCodec.given

/** Who made an edit or an upload. */
enum Actor derives ReadWriter:
  case Account(name: String)
  case Ip
  case Temporary

  /** The wiki hides the name from the reader. */
  case Hidden

/** A page's namespace and its title as the wiki writes it, the namespace's prefix included. */
final case class PageRef(ns: Namespace, title: PageTitle) derives ReadWriter

/** A category's members now: its pages, and how many subcategories it has. The subcategories are
  * not among `pages`, and their own members are not read.
  */
final case class CategoryRead(pages: Vector[PageRef], subcategories: Int) derives ReadWriter

/** How many members a category has now, by the wiki's own count: all of them, its subcategories
  * among them, and those that are files. The count may be a little off.
  */
final case class CategorySize(members: Int, files: Int) derives ReadWriter

/** An existing page, its namespace and title as the wiki has them now, the title with the
  * namespace's prefix, and whether it is a redirect.
  */
final case class PageFacts(id: PageId, ns: Namespace, title: PageTitle, redirect: Boolean)
    derives ReadWriter

/** The wikitext of a page in its latest revision, `revision`, which was saved `at`. */
final case class PageText(id: PageId, revision: RevisionId, at: Instant, text: String)
    derives ReadWriter

/** The pages found among those asked for, each once, and how many of the others there are: distinct
  * titles, as the wiki writes them, or ids that name no page there.
  */
final case class PagesRead(found: Vector[PageFacts], missing: Int) derives ReadWriter

/** When a page was begun, and by whom: `None` when the source of the time does not tell. */
final case class Begun(at: Instant, by: Option[Actor]) derives ReadWriter

/** An article, when it was begun and by whom: `None` when that was not read, since nothing depends
  * on it.
  */
final case class ArticleFacts(page: PageFacts, created: Instant, creator: Option[Actor])

/** One revision of a page: `delta` is its size in bytes less its parent's, the revision it was made
  * from: the whole size for one without a parent, and 0 when the parent cannot be read; `reverted`
  * says that the wiki tagged it as undone later, and `restores` that the wiki tagged it as an undo,
  * a rollback or a manual revert: it brings back an earlier text, so its bytes are not its
  * author's.
  */
final case class Edit(
    actor: Actor,
    at: Instant,
    delta: Long,
    reverted: Boolean,
    restores: Boolean
) derives ReadWriter:

  /** Whether it may count: not one that was reverted or that restores an earlier text. */
  private[metrics] def isKept: Boolean = !reverted && !restores

/** A file: its title, who uploaded its first version and when, and the account its description
  * names as the author, when that was asked for and it names one. The uploader and the time are of
  * the oldest version that has a time; `uploaded` is `None` when none has, and the uploader is then
  * the oldest version's.
  */
final case class FileFacts(
    title: PageTitle,
    uploader: Actor,
    uploaded: Option[Instant],
    author: Option[String]
) derives ReadWriter

/** An account of one wiki, by its id and name there: when it was registered there, `None` when the
  * wiki has no date, and whether it is in the group of bots.
  */
final case class AccountFacts(id: UserId, name: String, registered: Option[Instant], bot: Boolean)
    derives ReadWriter

/** An edit whose summary has a hashtag: its page's id, `None` when the source does not give it, the
  * page, the edit's own id and the time, and `reverted` and `restores` as in [[Edit]]. The
  * namespace of `page` has to be today's, since it tells first whether the page is an article. Its
  * title may be an earlier one when `pageId` is set, and is relied on only without an id.
  */
final case class TaggedEdit(
    pageId: Option[PageId],
    page: PageRef,
    revision: RevisionId,
    at: Instant,
    reverted: Boolean,
    restores: Boolean
) derives ReadWriter

/** A page with a tagged edit that is gone from the wiki by now: its id, and the title that the
  * source of the edit has for it, `None` when that gives none.
  */
final case class GonePage(id: PageId, title: Option[Title])

object GonePage:

  /** Kept as the namespace and the text of its title. */
  given ReadWriter[GonePage] = readwriter[(PageId, Option[(Namespace, TitleText)])].bimap(
    page => page.id -> page.title.map(title => title.ns -> title.text),
    (id, title) => GonePage(id, title.map((ns, text) => Title(ns, text)))
  )

/** Every edit of a period with a hashtag, oldest first, and who made it. Its pages are looked up on
  * the wiki, so each edit's page has its id and today's namespace and title. The edits of a page
  * that is gone are left out, and `gone` has the page, once. An edit imported from another wiki is
  * left out as well: nobody made it here.
  */
final case class AllTagged(edits: Vector[(Actor, TaggedEdit)], gone: Vector[GonePage])
    derives ReadWriter

/** What the hashtag tool has for a tag: how many edits of each account, its name as
  * [[AccountName.normal]] writes it.
  */
final case class ToolRead(edits: Map[String, Int]) derives ReadWriter

/** Works of a Wikisource by their titles, without a namespace, and the namespace `pages` of their
  * scanned pages.
  */
final case class WorksRead(pages: Namespace, titles: Set[String]) derives ReadWriter

/** Scanned pages by the level that an edit brought them to.
  *
  * @param proofread
  *   those raised to "proofread" from a lower level or from none
  * @param validated
  *   those raised to "validated" from another level
  * @param levelUnknown
  *   how many of `proofread` had earlier edits of which none tells a level: they are older than the
  *   files read, or than the marks of levels, so the page may have been proofread before
  * @param validatedUnknown
  *   those saved as validated with no level known before, by their first edit or for the same
  *   reason, and not among `validated`
  * @param problematic
  *   those brought to "problematic" from another level or from none, whose last level by the end of
  *   the time asked about is still that, whoever saved them last
  */
final case class ProofreadRead(
    proofread: Set[PageId],
    validated: Set[PageId],
    levelUnknown: Int,
    validatedUnknown: Set[PageId],
    problematic: Set[PageId]
)

/** On how many pages somebody made an edit: those that are `standing`, and those `deleted` since on
  * which no edit of theirs stands. Of the deleted ones those without an id are counted as one.
  */
final case class EditedPages(standing: Int, deleted: Int)

object EditedPages:
  val Nothing: EditedPages = EditedPages(0, 0)

/** Who edited a page of some works: those with a `standing` one, and those whose only such pages
  * were deleted since.
  */
final case class WorksEditors(standing: Set[UserId], onlyDeleted: Set[UserId])

/** What the bot reads from one wiki. A page given by its title may be written with or without the
  * prefix of the namespace the method expects. A category, a template, a page or an account the
  * wiki does not have gives an empty answer, and an empty list asks nothing of the wiki. A
  * [[Period]]'s end is not in it. A read that fails throws.
  */
trait WikiReads:

  /** What the wiki calls the namespace of user pages: its own name, the canonical one and every
    * other that it takes, those for a user's gender among them.
    */
  def userPages: Vector[String]

  /** How the wiki names its temporary accounts. */
  def temporaryNames: TemporaryNames

  /** The members of the category `title` now; none for a category the wiki does not have. */
  def category(title: String): CategoryRead

  /** How large the categories `titles` are, each under the title it was asked by, many in one
    * question; one of which the wiki does not tell it is left out.
    */
  def categorySizes(titles: Vector[String]): Map[String, CategorySize]

  /** The pages that transclude the template `title` now: those of the main namespace and of its
    * talk pages, redirects among them, and of no other namespace.
    */
  def template(title: String): Vector[PageRef]

  /** The names of the accounts whose user or talk pages, subpages included, the page `page` links
    * to, each once. A redirect is followed, so a page that was moved still gives them.
    */
  def linkedUsers(page: String): Vector[String]

  /** The text of the page `title` now, a redirect followed; `None` for a page that the wiki does
    * not have or whose text it hides.
    */
  def pageText(title: String): Option[PageText]

  /** The pages of `titles` that exist, in no particular order; the others are counted in `missing`.
    * A redirect is not followed: it is a page of its own.
    */
  def pages(titles: Vector[PageTitle]): PagesRead

  /** The pages of `ids`, as [[pages]] gives them: a page keeps its id when it is moved. */
  def pagesById(ids: Vector[PageId]): PagesRead

  /** When each of `pages` was begun, whenever that was; a page that is gone by now is left out.
    *
    * `period` is the activity's. The creator and the time of an article made inside a short one are
    * those of the wiki's creation log, else those of the page's first revision. The two differ only
    * for a page that was given older revisions after it was made, by a merge of histories or a
    * partial restore.
    */
  def begun(pages: Vector[PageFacts], period: Period): Map[PageId, Begun]

  /** Who made the first revision of each of `pages`, for those that [[begun]] gives without a
    * creator; a page that is gone by now is left out.
    */
  def creators(pages: Vector[PageFacts]): Map[PageId, Actor]

  /** The revisions of each of `pages` made in `period`, oldest first: every page has an entry, an
    * empty one when there are none or the page is gone. Each one's `delta` is against its own
    * parent, which may be older than the period or, where histories were merged, not the revision
    * listed before it. An edit that restores an earlier text is among them, its `delta` the size it
    * brought back.
    */
  def edits(pages: Vector[PageFacts], period: Period): Map[PageId, Vector[Edit]]

  /** The files in the category `category` now, whenever they were uploaded; a redirect to a file is
    * none. Each has the uploader and the time of its first version. Its `author` is read only
    * `withAuthor`, else it is `None`.
    */
  def files(category: String, withAuthor: Boolean): Vector[FileFacts]

  /** The accounts of `names` that the wiki has, each under the name it was asked by; a name the
    * wiki lacks is left out.
    */
  def accounts(names: Vector[String]): Map[String, AccountFacts]

  /** The accounts of `ids` that the wiki has, each under its name of today. */
  def accountsById(ids: Vector[UserId]): Map[UserId, AccountFacts]

  /** Those of the accounts `names` that made at least one edit on this wiki in `period`, each under
    * the name it was asked by. A name that the wiki lacks, or that none can have there, made none.
    */
  def editedIn(names: Set[String], period: Period): Set[String]

  /** How many names one question about accounts takes, so that who asks in groups makes none too
    * large.
    */
  def namesAtOnce: Int

  /** The edits of `account` in `period` whose summary has `tag`, oldest first, by its own
    * contributions on this wiki. A summary that the wiki hides has no tag.
    */
  def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit]

  /** Every edit in `period` whose summary has `tag`, in any namespace, when the source knows them
    * all by itself; `None` when it can only tell those of an account, by [[tagged]].
    */
  def allTagged(tag: Hashtag, period: Period): Option[AllTagged]

  /** What each of the edits `revisions` did to the sources of its page, by the texts of the page
    * before and after it. One of which a text cannot be read, as it is hidden or was deleted, is
    * left out.
    */
  def sourceChanges(revisions: Vector[RevisionId]): Map[RevisionId, SourceChange]

  /** How many pages of the wiki, in any namespace, each of `accounts` edited in `period`: every
    * account has an entry. The pages deleted since are told apart. Edits whose author's name is
    * hidden are not known. `None` when the source cannot tell.
    */
  def editedPages(accounts: Set[UserId], period: Period): Option[Map[UserId, EditedPages]]

  /** The works whose index pages `page` links to, by their titles without the namespace, redirects
    * followed, and the wiki's namespace of scanned pages; `None` on a wiki without ProofreadPage.
    * Without a page only the namespace is told. A title that is a redirect today is given beside
    * the one it leads to, since the edit history files may have the pages under either.
    */
  def works(page: Option[String]): Option[WorksRead]

  /** The pages of `works`, or of `all` works, that `accounts` raised to a level in `period`; `None`
    * when the source cannot tell. Pages deleted since are not among them, nor is what somebody
    * raised whose name is hidden.
    */
  def proofread(
      works: WorksRead,
      all: Boolean,
      accounts: Set[UserId],
      period: Period
  ): Option[ProofreadRead]

  /** Those of `accounts` who edited a page of `works`, or of `all` works, in `period`, a page
    * deleted since by its title too; `None` when the source cannot tell.
    */
  def editedWorks(
      works: WorksRead,
      all: Boolean,
      accounts: Set[UserId],
      period: Period
  ): Option[WorksEditors]

/** A wiki that is not opened, since its id or address is not one the bot may ask: a slip in the
  * register, say. Nothing was sent to it. Whoever opens the wikis says which refusal it is.
  */
abstract class WikiRefused extends IllegalArgumentException

/** Where the bot reads the wikis. */
enum ReadSource:

  /** From their API alone. */
  case Api

  /** Partly from their replicas, as [[ReplicaReads]] says. */
  case Replicas

/** How old an answer is: it tells the wikis as they were `at` that time. One that `wasSaved` was
  * kept from before, at least in part, so it took hardly any time; else it was asked for now, as
  * one for which a replica was asked is.
  */
final case class AnswerAge(at: Instant, wasSaved: Boolean)

/** What the bot reads from the wikis, and from the hashtag tool. */
trait Wikis:

  /** Where from. Kept answers of the two are not mixed. */
  def source: ReadSource

  /** Whether `wikis` can be read, as far as that is known before something is asked of them; when
    * not, it throws what stops the run.
    */
  def ready(wikis: Vector[String]): Unit

  /** The same wikis, telling `progress` how far their long reads are; by default they tell nothing.
    */
  def tellingTo(progress: ReadProgress): Wikis = this

  /** The reads of one wiki, by its id as the register writes it. It may be asked for the same wiki
    * again and again, and by several threads at once.
    */
  def apply(wiki: String): WikiReads

  /** When the unified account `name` was registered, `None` when there is none or its date is not
    * known.
    */
  def registeredGlobally(name: String): Option[Instant]

  /** Whether the account `name` made an edit on any wiki strictly before `at`; `None` when that
    * cannot be known, since there is no unified account that this reader may see.
    */
  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean]

  /** What `read` gives of these wikis, and the age of the oldest answer that it was given and that
    * may be older than the read: a wiki's own from an `AnswerCache`, or one of a replica that is
    * behind its wiki. `None` when it was given none.
    */
  def timed[A](read: => A): (A, Option[AnswerAge])

  /** What the hashtag tool has for `tag` on `wiki` in `period`, the day before and the day after,
    * since it goes by days of UTC. It misses edits, whole days of them too, so it tells only whose
    * edits to read. A tool that is down throws.
    */
  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead
