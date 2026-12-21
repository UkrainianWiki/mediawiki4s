package ua.org.wikimedia.mediawiki4s.bots.popular

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.pageviews.Views

/** Turns the views of page ids into a list of today's articles.
  *
  * The ids are looked up on the wiki in the order of their views. A redirect's views go to its
  * target: an id is a redirect's only when the page was an article of its own for some of the
  * period (a merged article), since a reader who followed a redirect is counted under the target's
  * id. The lookup goes on to half of the views of the list's last article, and the wiki is asked
  * for the redirects of every article it finds, whose ids' views are added however few they are. An
  * article whose views are split between itself and a redirect that leads to it is therefore never
  * missed: one of the two has at least half. One split between three ids or more, each under half
  * of the last place, can be, and so can one reached through a chain of redirects (a double
  * redirect, which `prop=redirects` does not follow). Each id's views are counted once: an id the
  * wiki was asked about itself goes where that answer leads, before a redirect listed under an
  * article.
  */
final class Ranker(tally: Tally, directory: PageDirectory, exclusions: Map[String, String]):
  import Ranker.*

  private val order =
    tally.pages.valuesIterator.toVector.sortBy(p => (-p.views.total, p.pageId)).map(_.pageId)

  def rank(selection: Selection): Ranking =
    @tailrec
    def go(
        taken: Int,
        known: Map[Long, PageNow],
        current: Map[Long, Article],
        redirects: Map[Long, Vector[Long]]
    ): Ranking =
      val articles = merged(known, current, redirects)
      val floor = lastViews(selection, articles.filterNot(isExcluded))
      val next = order
        .slice(taken, taken + Step)
        .takeWhile(id => floor.forall(viewsOf(id).total * Parts >= _))
      if next.isEmpty then result(selection, articles, known)
      else
        val more = known ++ directory.lookup(next)
        go(taken + next.size, more, settled(more, current), withRedirects(more, redirects))
    go(0, Map.empty, Map.empty, Map.empty)

  private def viewsOf(id: Long): Views = tally.pages.get(id).fold(Views.Zero)(_.views)

  /** The views the list's last article has or must have; `None` while the list is not full. */
  private def lastViews(selection: Selection, articles: Vector[Ranked]): Option[Long] =
    selection match
      case Selection.Top(count)     => articles.lift(count - 1).map(_.views.total)
      case Selection.AtLeast(views) => Some(views)

  /** Each article behind the known ids with the ids whose views it takes. */
  private def parts(known: Map[Long, PageNow]): Vector[(Article, Long)] =
    known.toVector.flatMap {
      case (id, PageNow.Current(article))        => Vector(article -> id)
      case (id, PageNow.Redirect(Some(article))) => Vector(article -> id, article -> article.pageId)
      case _                                     => Vector.empty
    }

  /** `current` with the articles that come with two titles (renamed between two lookups) looked up
    * again, each once: the title the wiki gives now.
    */
  private def settled(known: Map[Long, PageNow], current: Map[Long, Article]): Map[Long, Article] =
    val renamed = parts(known)
      .groupBy((article, _) => article.pageId)
      .collect {
        case (pageId, same)
            if !current
              .contains(pageId) && same.map((article, _) => article.title).distinct.size > 1 =>
          pageId
      }
      .toVector
      .sorted
    if renamed.isEmpty then current
    else
      current ++ directory.lookup(renamed).collect { case (id, PageNow.Current(article)) =>
        id -> article
      }

  /** `redirects` with the redirects' ids of each article behind the known ids that it lacks, asked
    * of the wiki at once.
    */
  private def withRedirects(
      known: Map[Long, PageNow],
      redirects: Map[Long, Vector[Long]]
  ): Map[Long, Vector[Long]] =
    val asked =
      parts(known).map((article, _) => article.pageId).distinct.filterNot(redirects.contains)
    val found = directory.redirectsOf(asked)
    redirects ++ asked.map(id => id -> found.getOrElse(id, Vector.empty).map(_.pageId))

  /** The articles behind the known ids, with the views of their redirects' ids, most viewed first.
    */
  private def merged(
      known: Map[Long, PageNow],
      current: Map[Long, Article],
      redirects: Map[Long, Vector[Long]]
  ): Vector[Ranked] =
    val own = parts(known)
    val articles = own.map((article, _) => article).distinctBy(_.pageId)
    val throughRedirects =
      articles.flatMap(article =>
        redirects.getOrElse(article.pageId, Vector.empty).map(article -> _)
      )
    (own ++ throughRedirects)
      // One owner per id: a redirect that changed target between two rounds counts once.
      .distinctBy((_, id) => id)
      // By id: a page renamed between two lookups comes with two titles.
      .groupBy((article, _) => article.pageId)
      .map { (pageId, same) =>
        val views = same.map((_, id) => id).distinct.map(viewsOf).foldLeft(Views.Zero)(_ + _)
        val article = current.getOrElse(pageId, same.map((article, _) => article).minBy(_.title))
        Ranked(article, views, None)
      }
      .toVector
      .sortBy(r => (-r.views.total, r.article.pageId))

  private def isExcluded(row: Ranked): Boolean = exclusions.contains(row.article.title)

  private def result(
      selection: Selection,
      articles: Vector[Ranked],
      known: Map[Long, PageNow]
  ): Ranking =
    val kept = articles.filterNot(isExcluded)
    val rows = selection match
      case Selection.Top(count)     => kept.take(count)
      case Selection.AtLeast(views) => kept.takeWhile(_.views.total >= views)
    val floor = lastViews(selection, kept).getOrElse(0L)
    val excluded = articles.filter(_.views.total >= floor).flatMap { row =>
      val title = row.article.title
      exclusions.get(title).map(why => LeftOut(title, row.views.total, Reason.Excluded(why)))
    }
    val deleted = known
      .collect { case (id, PageNow.Gone) => tally.pages(id) }
      .filter(_.views.total >= floor)
      .map(p => LeftOut(p.title.replace('_', ' '), p.views.total, Reason.Deleted))
    val leftOut = (excluded ++ deleted).sortBy(out => (-out.views, out.title))
    val unused = exclusions.keySet -- excluded.map(_.title)
    Ranking(rows, leftOut, unused.toVector.sorted)

private object Ranker:
  /** Ids looked up before the list is judged again. */
  private val Step = 500

  /** Ids are looked up down to one in so many of the last article's views. */
  private val Parts = 2
