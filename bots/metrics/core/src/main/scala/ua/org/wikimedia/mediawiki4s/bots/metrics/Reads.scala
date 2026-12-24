package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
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

/** An existing page: its title as the wiki writes it, whether it is a redirect, and who made its
  * first revision and when.
  */
final case class ArticleFacts(
    id: PageId,
    title: PageTitle,
    redirect: Boolean,
    creator: Actor,
    created: Instant
) derives ReadWriter

/** The pages found among those asked for, each once, and how many of the others there are: distinct
  * titles, as the wiki writes them, that name no page there.
  */
final case class ArticlesRead(found: Vector[ArticleFacts], missing: Int) derives ReadWriter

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
) derives ReadWriter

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

/** An account of one wiki: when it was registered there, `None` when the wiki has no date, and
  * whether it is in the group of bots.
  */
final case class AccountFacts(name: String, registered: Option[Instant], bot: Boolean)
    derives ReadWriter

/** An edit whose summary has a hashtag: its page and time, and `reverted` and `restores` as in
  * [[Edit]].
  */
final case class TaggedEdit(page: PageRef, at: Instant, reverted: Boolean, restores: Boolean)
    derives ReadWriter

/** What the hashtag tool has for a tag: how many edits of each account, its name as
  * [[AccountName.normal]] writes it.
  */
final case class ToolRead(edits: Map[String, Int]) derives ReadWriter

/** What the bot reads from one wiki. A page given by its title may be written with or without the
  * prefix of the namespace the method expects. A category, a template, a page or an account the
  * wiki does not have gives an empty answer. A [[Period]]'s end is not in it. A read that fails
  * throws.
  */
trait WikiReads:

  /** The members of the category `title` now; none for a category the wiki does not have. */
  def category(title: String): CategoryRead

  /** The pages that transclude the template `title` now: those of the main namespace and of its
    * talk pages, redirects among them, and of no other namespace.
    */
  def template(title: String): Vector[PageRef]

  /** The names of the accounts whose user or talk pages, subpages included, the page `page` links
    * to, each once. A redirect is followed, so a page that was moved still gives them.
    */
  def linkedUsers(page: String): Vector[String]

  /** The articles of `titles` that exist, whenever they were created, in no particular order; the
    * others are counted in `missing`. A redirect is not followed: it is a page of its own.
    *
    * `period` is the activity's. The creator and the time of a page made inside a short one are
    * those of the wiki's creation log, else those of the page's first revision. The two differ only
    * for a page that was given older revisions after it was made, by a merge of histories or a
    * partial restore.
    */
  def articles(titles: Vector[PageTitle], period: Period): ArticlesRead

  /** The revisions of `article` made in `period`, oldest first. Each one's `delta` is against its
    * own parent, which may be older than the period or, where histories were merged, not the
    * revision listed before it. An edit that restores an earlier text is among them, its `delta`
    * the size it brought back.
    */
  def edits(article: PageTitle, period: Period): Vector[Edit]

  /** The files in the category `category` now, whenever they were uploaded; a redirect to a file is
    * none. Each has the uploader and the time of its first version. Its `author` is read only
    * `withAuthor`, else it is `None`.
    */
  def files(category: String, withAuthor: Boolean): Vector[FileFacts]

  /** The accounts of `names` that the wiki has, each under the name it was asked by; a name the
    * wiki lacks is left out.
    */
  def accounts(names: Vector[String]): Map[String, AccountFacts]

  /** Whether the account `name` made at least one edit on this wiki in `period`. */
  def editedIn(name: String, period: Period): Boolean

  /** The edits of `account` in `period` whose summary has `tag`, oldest first, by its own
    * contributions on this wiki. A summary that the wiki hides has no tag.
    */
  def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit]

/** What the bot reads from the wikis, and from the hashtag tool. */
trait Wikis:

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

  /** What the hashtag tool has for `tag` on `wiki` in `period`, the day before and the day after,
    * since it goes by days of UTC. It misses edits, whole days of them too, so it tells only whose
    * edits to read. A tool that is down throws.
    */
  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead
