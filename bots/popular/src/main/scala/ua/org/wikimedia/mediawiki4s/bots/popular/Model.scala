package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.pageviews.Views

/** Which articles the list takes. */
enum Selection:
  /** The `count` most viewed. */
  case Top(count: Int)

  /** Every article with at least `views`. */
  case AtLeast(views: Long)

/** An article of the wiki as it is now. */
final case class Article(pageId: Long, title: String)

/** A redirect page of the wiki as it is now. */
final case class RedirectPage(pageId: Long, title: String)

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
  def lookup(ids: Vector[Long]): Map[Long, PageNow]

  /** The redirects that lead to each of the pages `ids`, by page id; none for a page without any,
    * which may be left out.
    */
  def redirectsOf(ids: Vector[Long]): Map[Long, Vector[RedirectPage]]

/** Where the views come from. */
trait ViewSource:

  /** Every view of one title in the period, crawlers included; a redirect's are its own. */
  def allTraffic(title: String): Long

  /** People's views of the whole wiki in the period, as the REST API gives them. */
  def wikiTotal: Long

/** An article of the list; `allTraffic` when it was asked for. */
final case class Ranked(article: Article, views: Views, allTraffic: Option[Long]):

  /** Whether hardly any view, or nearly every one, came from the mobile site, which is rarely so
    * with readers: a person should look at it.
    */
  def isLopsided: Boolean =
    views.mobileShare < Ranked.FewMobile || views.mobileShare > Ranked.MostMobile

object Ranked:
  private val FewMobile = 0.05
  private val MostMobile = 0.95

/** Titles to leave out, each with its reason: the list kept for the wiki and the operator's file,
  * whose reason wins for a title in both.
  */
final case class Exclusions(wiki: Map[String, String], operator: Map[String, String]):
  def all: Map[String, String] = wiki ++ operator

/** Why a page with enough views is not in the list. */
enum Reason:
  case Excluded(why: String)
  case Deleted

final case class LeftOut(title: String, views: Long, reason: Reason)

/** @param unusedExclusions
  *   excluded titles that no page of the list had: a typing error, or an article too little read
  */
final case class Ranking(
    rows: Vector[Ranked],
    leftOut: Vector[LeftOut],
    unusedExclusions: Vector[String]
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
