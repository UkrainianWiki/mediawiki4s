package ua.org.wikimedia.mediawiki4s.dumps

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.tables.{PageTable, RedirectTable}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleCodec, TitleText}

/** A wiki's pages and its redirects' targets as one run of its database dumps has them: a page
  * found by its namespace and title or by its id, and a title followed through its redirects to the
  * page they lead to, offline. A title is its text without the namespace's prefix
  * (`TitleText("Головна сторінка")` in `Namespace.Main`), the tables' underscores read as spaces.
  * It tells the wiki as it was when the run read it; what changed since is not in it.
  */
final class PageIndex private (
    byTitle: collection.Map[PageIndex.Key, PageRow],
    byId: collection.Map[PageId, PageRow],
    targets: collection.Map[PageId, RedirectRow]
):

  /** How many pages it holds. */
  def size: Int = byId.size

  /** The page of `title` in `namespace`. */
  def page(namespace: Namespace, title: TitleText): Option[PageRow] =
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
  def path(namespace: Namespace, title: TitleText): Vector[PageRow] =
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
  def resolve(namespace: Namespace, title: TitleText): Option[PageRow] =
    path(namespace, title).lastOption.filterNot(_.redirect)

object PageIndex:

  private final case class Key(namespace: Namespace, title: TitleText)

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

  /** The title of `row` as the wiki writes it, with the local name of its namespace that `codec`
    * gives ([[TitleCodec.title]]); `None` for a namespace `codec` does not list.
    */
  def title(row: PageRow, codec: TitleCodec): Option[PageTitle] =
    codec.title(row.namespace, row.title)

  /** The newest run of `wiki` that has finished both its `page` and its `redirect` table
    * ([[DatabaseDumps.latest]]): `None` for a wiki without one, and [[DumpError.NoTable]] when a
    * newer run does not list one of them at all.
    */
  def latest(dumps: DatabaseDumps, wiki: String): Option[DumpRun] =
    dumps.latest(wiki, Set(PageTable, RedirectTable))

  /** The index of the `page` and `redirect` tables of `run`, which tell the wiki at one time. */
  def read(run: DumpRun): PageIndex =
    val index = builder()
    pages(run)(index.addPage): Unit
    redirects(run)(index.addRedirect): Unit
    index.result()

  /** Gives `use` every row of the `page` table of `run`, and gives their count. */
  private[mediawiki4s] def pages(run: DumpRun)(use: PageRow => Unit): Long =
    import PageTable.*
    run.foreach(PageTable)(id ++ namespace ++ PageTable.title ++ isRedirect) { row =>
      use(PageRow(row.id, row.namespace, row.title, row.isRedirect))
    }

  /** Gives `use` every row of the `redirect` table of `run`, and gives their count. */
  private[mediawiki4s] def redirects(run: DumpRun)(use: RedirectRow => Unit): Long =
    import RedirectTable.*
    run.foreach(RedirectTable)(
      from ++ namespace ++ RedirectTable.title ++ interwiki ++ fragment
    ) { row =>
      use(RedirectRow(row.from, row.namespace, row.title, row.interwiki, row.fragment))
    }
