package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The [[PageDirectory]] the bot runs on: `directory`'s redirect list and the titles resolved from
  * it kept in `store` for `wiki`, for [[RedirectStore.MaxAge]]; the lookups of pages go to
  * `directory`.
  *
  * A kept list is brought up to date with the changes since it was read
  * ([[PageDirectory.redirectChangesSince]]), and a kept resolution is used only when no change
  * since touched its title, a title it passed or its article ([[Resolution.touchedBy]]); both are
  * kept again as of this run. The changes are read from [[RedirectChanges.Overlap]] before the kept
  * list's instant. A list read whole a day ago ([[RedirectStore.MaxAge]]) is read whole again. A
  * change hidden from the reader (in practice removed vandalism) is not read: the list and the
  * resolutions are brought up to date with the others.
  */
final class CachedDirectory(
    directory: PageDirectory,
    store: RedirectStore,
    wiki: String,
    now: () => Instant
) extends PageDirectory:

  /** The store's list with the changes since, else the wiki's, saved; once per instance. */
  private lazy val redirects: RedirectTargets =
    val at = now()
    store.loadRedirects(wiki, at) match
      case Some(kept) =>
        val changes = directory.redirectChangesSince(kept.readAt.minus(RedirectChanges.Overlap))
        val updated = kept.updated(changes, at)
        val resolved = store
          .loadArticles(wiki, kept.readAt)
          .filterNot((title, resolution) => resolution.touchedBy(changes.touched, title))
        store.saveRedirects(wiki, updated)
        store.saveArticles(wiki, updated.readAt, resolved)
        updated
      case None => fresh()

  /** The wiki's list, saved with where its targets lead as far as `directory` knows without asking:
    * a later count reads the list from the store and no longer has the dump it came from.
    */
  private def fresh(): RedirectTargets =
    val read = directory.redirectTargets()
    store.saveRedirects(wiki, read)
    val known = directory.known(read.distinctTargets)
    if known.nonEmpty then store.saveArticles(wiki, read.readAt, known)
    read

  def redirectTargets(): RedirectTargets = redirects

  /** The titles the store resolved for this redirect list from the store, the rest from the wiki,
    * then all of them saved.
    */
  def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
    val kept = store.loadArticles(wiki, redirects.readAt)
    val asked = titles.distinct.filterNot(kept.contains)
    val fresh = if asked.isEmpty then Map.empty else directory.resolve(asked)
    val all = kept ++ fresh
    if fresh.nonEmpty then store.saveArticles(wiki, redirects.readAt, all)
    titles.map(title => title -> all.getOrElse(title, Resolution(None, Vector.empty))).toMap

  def lookup(ids: Vector[PageId]): Map[PageId, PageNow] = directory.lookup(ids)

  def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
    directory.redirectsOf(ids)

  def redirectChangesSince(since: Instant): RedirectChanges =
    directory.redirectChangesSince(since)
