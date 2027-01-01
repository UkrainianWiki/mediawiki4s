package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.{Duration, Instant, LocalDate}

import scala.annotation.unused

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.Views
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Which articles the list takes. */
enum Selection:
  /** The `count` most viewed. */
  case Top(count: Int)

  /** Every article with at least `views`. */
  case AtLeast(views: Long)

/** An article of the wiki as it is now. */
final case class Article(pageId: PageId, title: PageTitle)

/** A redirect page of the wiki as it is now. */
final case class RedirectPage(pageId: PageId, title: PageTitle)

/** Where a title leads now: its article, `None` when it leads to none (no page, the main page, a
  * page outside the article namespace), and the titles passed on the way (its normalized form and
  * each redirect's target, the title itself left out); a change to any of them, to the title or to
  * the article can change where it leads.
  */
final case class Resolution(article: Option[Article], via: Vector[PageTitle]):

  /** Whether a change to one of `titles` can change where `title`, which this resolves, leads. */
  def touchedBy(titles: Set[PageTitle], title: PageTitle): Boolean =
    titles.contains(title) || via.exists(titles.contains) ||
      article.exists(found => titles.contains(found.title))

/** The pages changed since an instant that can make or unmake a redirect, as the wiki has them now:
  * `removed`, the ids of pages that may no longer be redirects (edited into other pages, blanked or
  * deleted); `redirects`, the pages that are redirects now, each with its title, which leads on to
  * its target; `touched`, every title whose page changed so (made, moved, deleted, restored,
  * imported or merged), the titles of both lists among them; and `hidden`, the log entries of those
  * kinds whose page this reader may not see. A list read before applies `removed`, then
  * `redirects`.
  */
final case class RedirectChanges(
    removed: Set[PageId],
    redirects: Vector[RedirectPage],
    touched: Set[PageTitle],
    hidden: Int
)

object RedirectChanges:

  /** Nothing changed. */
  val None: RedirectChanges = RedirectChanges(Set.empty, Vector.empty, Set.empty, 0)

  /** How long before a read's instant the next read of the changes starts: a change can be written
    * with a time a little before it shows (a deferred update, a replica behind), and a change read
    * twice does no harm, since the changes are the pages as they are now.
    */
  val Overlap: Duration = Duration.ofHours(1)

/** What a page id of the dumps is on the wiki now. */
enum PageNow:
  case Current(article: Article)

  /** A redirect; `target` is `None` when it does not lead to an article of this wiki. */
  case Redirect(target: Option[Article])

  /** The main page, or a page outside the article namespace. */
  case NotArticle

  /** Deleted. */
  case Gone

/** The wiki's pages. */
trait PageDirectory:

  /** What each id is now. */
  def lookup(ids: Vector[PageId]): Map[PageId, PageNow]

  /** The redirects that lead to each of the pages `ids`, by page id; none for a page without any,
    * which may be left out.
    */
  def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]]

  /** Every redirect of the wiki that leads into the article namespace, from any namespace, each
    * with the title it names, and the instant they were read; redirects to other wikis are left
    * out.
    */
  def redirectTargets(): RedirectTargets

  /** Where each of `titles` leads now, following redirects to the end. Every title is a key. */
  def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution]

  /** Where those of `titles` lead that can be told without asking the wiki; none by default. */
  def known(@unused titles: Vector[PageTitle]): Map[PageTitle, Resolution] = Map.empty

  /** What changed since `since` that can make a page a redirect or stop it being one, as the wiki
    * has it now.
    */
  def redirectChangesSince(since: Instant): RedirectChanges

/** Where the views come from. */
trait ViewSource:

  /** Every view of one title in the period, crawlers included; a redirect's are its own. */
  def allTraffic(title: PageTitle): Long

  /** People's views of the whole wiki in the period, as the REST API gives them. */
  def wikiTotal: Long

/** An article of the list; `allTraffic` when it was asked for. */
final case class Ranked(article: Article, views: Views, allTraffic: Option[Long])

/** Why a page with enough views is not in the list: the review table left it out, or it was deleted
  * since.
  */
enum Reason:
  case Excluded(why: String)
  case Deleted

final case class LeftOut(title: PageTitle, views: Long, reason: Reason)

/** Where a list of redirects ([[RedirectTargets]]) came from. */
enum RedirectSource:

  /** The wiki's API (`list=allredirects`), read whole. */
  case Api

  /** The database dump of the run of `run` (its `redirect` table), with the pages made redirects or
    * edited since that day.
    */
  case Dump(run: LocalDate)

/** One of the page ids whose views an article of the list took: the title and views the dumps give
  * it.
  */
final case class Part(pageId: PageId, title: PageTitle, views: Long)

/** The ids an article's views came from when they are more than one: its own first, then the others
  * by views, at most a few, and how many more there were.
  */
final case class Combined(parts: Vector[Part], more: Int)

/** The counted articles, most read first, and the pages with as many views that were deleted since.
  *
  * @param combined
  *   by the article's id, the ids each article of the list took views from, for an article whose
  *   views came from more than one
  * @param redirectsAt
  *   when the wiki's redirects that grouped the views were read
  * @param redirectSource
  *   where they were read from
  */
final case class Ranking(
    rows: Vector[Ranked],
    deleted: Vector[LeftOut],
    combined: Map[PageId, Combined],
    redirectsAt: Instant,
    redirectSource: RedirectSource
)

/** The result of a run.
  *
  * @param dumpTotal
  *   people's views of the whole wiki by the dumps
  * @param apiTotal
  *   the same by the REST API; the two agree when the dumps were read whole
  */
final case class Report(
    wiki: String,
    from: LocalDate,
    to: LocalDate,
    ranking: Ranking,
    dumpTotal: Long,
    apiTotal: Long
)
