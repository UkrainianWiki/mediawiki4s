package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.{Instant, LocalDate}

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.Views

/** Which articles the list takes. */
enum Selection:
  /** The `count` most viewed. */
  case Top(count: Int)

  /** Every article with at least `views`. */
  case AtLeast(views: Long)

/** An article of the wiki as it is now. */
final case class Article(pageId: PageId, title: String)

/** A redirect page of the wiki as it is now. */
final case class RedirectPage(pageId: PageId, title: String)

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

  /** The article each of `titles` is now, following redirects to the end; `None` for a title that
    * leads to no article (no page, the main page, a page outside the article namespace). Every
    * title is a key.
    */
  def articlesAt(titles: Vector[String]): Map[String, Option[Article]]

/** Where the views come from. */
trait ViewSource:

  /** Every view of one title in the period, crawlers included; a redirect's are its own. */
  def allTraffic(title: String): Long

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

final case class LeftOut(title: String, views: Long, reason: Reason)

/** One of the page ids whose views an article of the list took: the title and views the dumps give
  * it.
  */
final case class Part(pageId: PageId, title: String, views: Long)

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
  */
final case class Ranking(
    rows: Vector[Ranked],
    deleted: Vector[LeftOut],
    combined: Map[PageId, Combined],
    redirectsAt: Instant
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
