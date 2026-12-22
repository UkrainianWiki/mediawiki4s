package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.PageId

/** The [[PageDirectory]] the bot runs on: `directory`'s redirect list and the titles resolved from
  * it kept in `store` for `wiki`, for [[RedirectStore.MaxAge]]; the lookups of pages go to
  * `directory`.
  */
final class CachedDirectory(
    directory: PageDirectory,
    store: RedirectStore,
    wiki: String,
    now: () => Instant
) extends PageDirectory:

  /** The store's list when it has a fresh one, else the wiki's, saved; once per instance. */
  private lazy val redirects: RedirectTargets =
    store.loadRedirects(wiki, now()).getOrElse {
      val read = directory.redirectTargets()
      store.saveRedirects(wiki, read)
      read
    }

  def redirectTargets(): RedirectTargets = redirects

  /** The titles the store resolved for this redirect list from the store, the rest from the wiki,
    * then all of them saved.
    */
  def articlesAt(titles: Vector[String]): Map[String, Option[Article]] =
    val kept = store.loadArticles(wiki, redirects.readAt)
    val asked = titles.distinct.filterNot(kept.contains)
    val fresh = if asked.isEmpty then Map.empty else directory.articlesAt(asked)
    if fresh.nonEmpty then store.saveArticles(wiki, redirects.readAt, kept ++ fresh)
    titles.map(title => title -> (kept ++ fresh).getOrElse(title, None)).toMap

  def lookup(ids: Vector[PageId]): Map[PageId, PageNow] = directory.lookup(ids)

  def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
    directory.redirectsOf(ids)
