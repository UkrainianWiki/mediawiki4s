package ua.org.wikimedia.mediawiki4s.bots.popular

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.Views
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Turns the views of page ids into a list of today's articles.
  *
  * A redirect's views go to the article it leads to now: an id is a redirect's only when the page
  * was an article of its own for some of the period (a merged article), since a reader who followed
  * a redirect is counted under the target's id. The ranker first takes the wiki's redirects into
  * the article namespace ([[PageDirectory.redirectTargets]]) and resolves the targets of those with
  * views, each distinct title once and a chain of redirects to its end ([[PageDirectory.resolve]]),
  * so an article's views from all its redirects are known however many there are and however few
  * views each has.
  *
  * The ids are then looked up on the wiki in the order of their totals (own views and those of the
  * redirects that lead to them), down to the list's last place, and the wiki is asked for the
  * redirects of every article it finds ([[PageDirectory.redirectsOf]]), which adds a redirect made
  * since the list was read; the wiki is also asked about every listed redirect counted toward an
  * article that reaches the last place, so a redirect the list still has and the wiki no longer
  * does adds nothing. Each id's views are counted once: an id the wiki was asked about itself goes
  * where that answer leads, before the redirect list, and before a redirect listed under an
  * article. A page deleted since is reported ([[Ranking.deleted]]), not joined to anything.
  */
final class Ranker(tally: Tally, directory: PageDirectory):
  import Ranker.*

  private val order = tally.pages.mostViewed

  def rank(selection: Selection): Ranking =
    val listed = directory.redirectTargets()
    val joined = joinedThrough(listed)
    val boost = joined.toVector
      .collect { case (id, PageNow.Redirect(Some(article))) => article.pageId -> viewsOf(id).total }
      .groupMapReduce((target, _) => target)((_, views) => views)(_ + _)
    def totalOf(id: PageId): Long = viewsOf(id).total + boost.getOrElse(id, 0L)
    @tailrec
    def go(
        rest: LazyList[PageId],
        known: Map[PageId, PageNow],
        current: Map[PageId, Article],
        redirects: Map[PageId, Vector[PageId]]
    ): Ranking =
      val articles = merged(joined ++ known, current, redirects)
      val floor = lastViews(selection, articles.map(_.ranked))
      // The listed redirects counted toward an article that reaches the last place, or that the
      // wiki's own list of an article's redirects puts under one (where the list leads them
      // elsewhere, their views went there), which the wiki has not been asked about: a change the
      // list missed (a suppressed deletion is in no log a reader sees) could only add views to an
      // article, so asking about these is enough.
      val reaching = articles.filter(article => floor.forall(article.ranked.views.total >= _))
      val unasked = reaching
        .flatMap(article =>
          article.ids ++ redirects.getOrElse(article.ranked.article.pageId, Vector.empty)
        )
        .filter(id => joined.contains(id) && !known.contains(id))
        .distinct
      val next =
        if unasked.nonEmpty then unasked
        else rest.take(Step).takeWhile(id => floor.forall(totalOf(id) >= _)).toVector
      if next.isEmpty then result(selection, articles, known, listed)
      else
        val more = known ++ directory.lookup(next)
        go(
          if unasked.nonEmpty then rest else rest.drop(next.size),
          more,
          settled(joined ++ more, current),
          withRedirects(more, redirects)
        )
    go(candidates(boost), Map.empty, Map.empty, Map.empty)

  private def viewsOf(id: PageId): Views = tally.pages.viewsOf(id).getOrElse(Views.Zero)

  /** The redirects of `listed` with views in the tally, each leading where its target resolves. */
  private def joinedThrough(listed: RedirectTargets): Map[PageId, PageNow] =
    val viewed = Vector.newBuilder[(PageId, PageTitle)]
    listed.foreach((id, target) =>
      if tally.pages.viewsOf(id).nonEmpty then viewed.addOne(id -> target): Unit
    )
    val pairs = viewed.result()
    val resolved = directory.resolve(pairs.map((_, target) => target).distinct)
    pairs
      .map((id, target) => id -> PageNow.Redirect(resolved.get(target).flatMap(_.article)))
      .toMap

  /** The ids in the order of their totals, most first: the table's order, which is that of their
    * own views, with the ids that redirects add views to taken out and merged back in by their
    * totals. The table is not sorted again, and the ids are given as they are needed.
    */
  private def candidates(boost: Map[PageId, Long]): LazyList[PageId] =
    val boosted = boost.keys.toVector
      .map(id => id -> (viewsOf(id).total + boost(id)))
      .sortBy((id, total) => (-total, id))
    @tailrec
    def nextOwn(at: Int): Int =
      if at < order.length && boost.contains(order(at)) then nextOwn(at + 1) else at
    def from(at: Int, rest: Vector[(PageId, Long)]): LazyList[PageId] =
      val own = nextOwn(at)
      rest.headOption match
        case Some((id, total)) if own >= order.length || total >= viewsOf(order(own)).total =>
          id #:: from(own, rest.drop(1))
        case _ if own < order.length => order(own) #:: from(own + 1, rest)
        case _                       => LazyList.empty
    from(0, boosted)

  /** The views the list's last article has or must have; `None` while the list is not full. */
  private def lastViews(selection: Selection, articles: Vector[Ranked]): Option[Long] =
    selection match
      case Selection.Top(count)     => articles.lift(count - 1).map(_.views.total)
      case Selection.AtLeast(views) => Some(views)

  /** Each article behind the known ids with the ids whose views it takes. */
  private def parts(known: Map[PageId, PageNow]): Vector[(Article, PageId)] =
    known.toVector.flatMap {
      case (id, PageNow.Current(article))        => Vector(article -> id)
      case (id, PageNow.Redirect(Some(article))) => Vector(article -> id, article -> article.pageId)
      case _                                     => Vector.empty
    }

  /** `current` with the articles that come with two titles (renamed between two lookups) looked up
    * again, each once: the title the wiki gives now.
    */
  private def settled(
      known: Map[PageId, PageNow],
      current: Map[PageId, Article]
  ): Map[PageId, Article] =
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

  /** `redirects` with the redirects' ids of each article behind the looked-up ids that it lacks,
    * asked of the wiki at once. Only the looked-up ids': the articles the redirect list alone leads
    * to are many, and their redirects are already counted.
    */
  private def withRedirects(
      known: Map[PageId, PageNow],
      redirects: Map[PageId, Vector[PageId]]
  ): Map[PageId, Vector[PageId]] =
    val asked =
      parts(known).map((article, _) => article.pageId).distinct.filterNot(redirects.contains)
    val found = directory.redirectsOf(asked)
    redirects ++ asked.map(id => id -> found.getOrElse(id, Vector.empty).map(_.pageId))

  /** The articles behind the known ids, each with the ids whose views it took, most viewed first.
    */
  private def merged(
      known: Map[PageId, PageNow],
      current: Map[PageId, Article],
      redirects: Map[PageId, Vector[PageId]]
  ): Vector[Merged] =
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
        val ids = same.map((_, id) => id).distinct
        val views = ids.map(viewsOf).foldLeft(Views.Zero)(_ + _)
        val article = current.getOrElse(pageId, same.map((article, _) => article).minBy(_.title))
        Merged(Ranked(article, views, None), ids)
      }
      .toVector
      .sortBy(m => (-m.ranked.views.total, m.ranked.article.pageId))

  /** The ids of `article` with views in the tally, when they are more than one. */
  private def combinedOf(article: Merged): Option[Combined] =
    val pageId = article.ranked.article.pageId
    val parts = article.ids.flatMap(id =>
      tally.pages.find(id).map(page => Part(id, page.title, page.views.total))
    )
    Option.when(parts.size > 1) {
      val (own, others) = parts.partition(_.pageId == pageId)
      val ordered = own ++ others.sortBy(part => (-part.views, part.pageId))
      Combined(ordered.take(PartsShown), math.max(ordered.size - PartsShown, 0))
    }

  private def result(
      selection: Selection,
      articles: Vector[Merged],
      known: Map[PageId, PageNow],
      listed: RedirectTargets
  ): Ranking =
    val kept = selection match
      case Selection.Top(count)     => articles.take(count)
      case Selection.AtLeast(views) => articles.takeWhile(_.ranked.views.total >= views)
    val floor = lastViews(selection, articles.map(_.ranked)).getOrElse(0L)
    val deleted = known
      .collect { case (id, PageNow.Gone) => id }
      .flatMap(tally.pages.find)
      .filter(_.views.total >= floor)
      .map(p => LeftOut(p.title, p.views.total, Reason.Deleted))
      .toVector
      .sortBy(out => (-out.views, out.title.value))
    val combined =
      kept.flatMap(article => combinedOf(article).map(article.ranked.article.pageId -> _)).toMap
    Ranking(kept.map(_.ranked), deleted, combined, listed.readAt, listed.source)

private object Ranker:
  /** Ids looked up before the list is judged again. */
  private val Step = 500

  /** The ids of a combined article given in the notes; the rest are counted. */
  private val PartsShown = 10

  /** An article of the list being built, with the ids whose views it took. */
  private final case class Merged(ranked: Ranked, ids: Vector[PageId])
