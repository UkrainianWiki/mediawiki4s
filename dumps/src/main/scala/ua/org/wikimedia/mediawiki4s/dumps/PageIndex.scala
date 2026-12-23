package ua.org.wikimedia.mediawiki4s.dumps

import java.time.LocalDate

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** A wiki's pages and its redirects' targets as one run of its database dumps has them: a page
  * found by its namespace and title or by its id, and a title followed through its redirects to the
  * page they lead to, offline. A title is written as the tables keep it, with underscores and
  * without the namespace's prefix (`Головна_сторінка` in `Namespace.Main`). It tells the wiki as it
  * was when the run read it; what changed since is not in it.
  */
final class PageIndex private (
    byTitle: collection.Map[PageIndex.Key, PageRow],
    byId: collection.Map[PageId, PageRow],
    targets: collection.Map[PageId, RedirectRow]
):

  /** How many pages it holds. */
  def size: Int = byId.size

  /** The page of `title` in `namespace`. */
  def page(namespace: Namespace, title: String): Option[PageRow] =
    byTitle.get(PageIndex.Key(namespace, title))

  /** The page of `id`. */
  def page(id: PageId): Option[PageRow] = byId.get(id)

  /** Where the redirect page `id` leads, as the redirect table has it. */
  def target(id: PageId): Option[RedirectRow] = targets.get(id)

  /** The pages from `title` on, each redirect followed to the page it names: the page of `title`
    * first, the last a page that is not a redirect, or a redirect whose way ends there (its target
    * is on another wiki, has no page, is a page already passed, or the redirect table has no row
    * for it). Empty when `title` has no page.
    */
  def path(namespace: Namespace, title: String): Vector[PageRow] =
    @tailrec
    def follow(from: PageRow, done: Vector[PageRow]): Vector[PageRow] =
      val passed = done :+ from
      val next =
        if !from.redirect then None
        else
          targets
            .get(from.id)
            .filter(_.interwiki.isEmpty)
            .flatMap(to => page(to.namespace, to.title))
            .filterNot(to => passed.exists(_.id == to.id))
      next match
        case Some(to) => follow(to, passed)
        case None     => passed
    page(namespace, title).fold(Vector.empty)(follow(_, Vector.empty))

  /** The page `title` leads to: its own page, or the page at the end of its redirects; `None` when
    * it has no page or its redirects end at a redirect ([[path]]).
    */
  def resolve(namespace: Namespace, title: String): Option[PageRow] =
    path(namespace, title).lastOption.filterNot(_.redirect)

object PageIndex:

  private final case class Key(namespace: Namespace, title: String)

  /** Collects the rows of a `page` and a `redirect` table, in any order. */
  final class Builder private[PageIndex] ():
    private val byTitle = mutable.HashMap.empty[Key, PageRow]
    private val byId = mutable.HashMap.empty[PageId, PageRow]
    private val targets = mutable.HashMap.empty[PageId, RedirectRow]

    /** Adds a row of the `page` table. */
    def addPage(row: PageRow): Unit =
      byTitle.update(Key(row.namespace, row.title), row)
      byId.update(row.id, row)

    /** Adds a row of the `redirect` table. */
    def addRedirect(row: RedirectRow): Unit = targets.update(row.from, row)

    /** The index of the rows added. The builder is not used after it. */
    def result(): PageIndex = PageIndex(byTitle, byId, targets)

  /** An empty builder. */
  def builder(): Builder = Builder()

  /** The newest run of `wiki` whose `page` and `redirect` tables are both done: the older of the
    * two tables' newest runs (a table's feed names the newest run that has it done, and a run older
    * than that has it too); `None` when either has none.
    */
  def latestRun(dumps: DatabaseDumps, wiki: String): Option[LocalDate] =
    for
      pages <- dumps.latestRun(wiki, PageDump.Table)
      redirects <- dumps.latestRun(wiki, RedirectDump.Table)
    yield if pages.isBefore(redirects) then pages else redirects

  /** The index of the `page` and `redirect` tables of `wiki`'s run of `run`, both read from that
    * run's dated files, so they tell the wiki at one time.
    */
  def read(dumps: DatabaseDumps, wiki: String, run: LocalDate): PageIndex =
    val index = builder()
    PageDump(dumps).rows(wiki, run)(index.addPage): Unit
    RedirectDump(dumps).rows(wiki, run)(index.addRedirect): Unit
    index.result()
