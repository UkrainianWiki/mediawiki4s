package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.title.{Category, CategoryTitle, PageRef, PageTitle}
import java.util.concurrent.atomic.AtomicInteger
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.{Backend, DefaultSyncBackend, GenericRequest, Response}
import sttp.client4.wrappers.DelegateBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.modules.{
  CategoryMembers,
  CategoryMembersParams,
  Info,
  PageSelection,
  Purge,
  PurgeParams
}
import ua.org.wikimedia.mediawiki4s.query.PageResult

/** A category with more members than one answer holds, read against the disposable wiki: the list
  * and the generator follow `continue` to the last member, each member once. The category is seeded
  * once per run, under a name no earlier run has used.
  */
class CategoryPagingContainerSpec extends AnyFlatSpec with Matchers:

  private val Members = 120
  private val Limit = 50

  /** 120 members, 50 to an answer. */
  private val Answers = 3

  /** Counts the requests whose query string holds `marker`. */
  private final class Counting(marker: String, delegate: Backend[Identity] = DefaultSyncBackend())
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    val count = AtomicInteger(0)
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      if request.uri.toString.contains(marker) then count.incrementAndGet()
      delegate.send(request)

  /** A new category and its members' titles, in the order the wiki sorts them (zero-padded). */
  private lazy val seeded: (CategoryTitle, Vector[PageTitle]) = seed(ContainerWiki.loggedIn())

  private def seed(wiki: Wiki[Identity]): (CategoryTitle, Vector[PageTitle]) =
    val run = System.nanoTime
    val category = Category(s"Paging $run")
    val titles = (1 to Members).map(i => PageTitle(f"Paging $run member $i%03d")).toVector
    titles.foreach(title => wiki.pages.save(title, s"[[${category.value}]]", "s"))
    // The members' category links now, not after the deferred updates of their saves.
    wiki.call(Purge(PurgeParams().pages(PageSelection.Titles(titles)).forcelinkupdate()))
    (category, titles)

  private def members(category: CategoryTitle) =
    CategoryMembers(CategoryMembersParams(PageRef.category(category)).limit(Limit))

  "a category's member list" should "give every member once, in order, over several answers" taggedAs Container in {
    val counting = Counting("list=categorymembers")
    val (category, titles) = seeded
    val wiki = ContainerWiki.loggedIn(counting)
    wiki.pager(members(category)).all.map(_.title) shouldBe titles
    counting.count.get shouldBe Answers
  }

  "a category as a generator" should "give every member page once across its batches" taggedAs Container in {
    val counting = Counting("generator=categorymembers")
    val (category, titles) = seeded
    val wiki = ContainerWiki.loggedIn(counting)
    val pages = wiki.query.generator(members(category)).prop(Info()).pages.all
    pages
      .collect { case PageResult.Found(_, _, title, _, _) => title }
      .sortBy(_.value) shouldBe titles
    pages should have size Members.toLong
    counting.count.get shouldBe Answers
  }
