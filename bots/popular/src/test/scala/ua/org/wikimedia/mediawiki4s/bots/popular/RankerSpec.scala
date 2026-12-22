package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.YearMonth
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.{
  Agent,
  DumpFile,
  DumpSpan,
  PageTable,
  PageViews,
  SliceCounts,
  Views
}

class RankerSpec extends AnyFlatSpec with Matchers:

  /** Pages by id: `Article {id}` unless `special` says otherwise; the ids it was asked about are
    * kept as numbers.
    */
  private final class Wiki(special: (Long, PageNow)*) extends NoRedirectList:
    val asked = AtomicReference(Vector.empty[Long])
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      asked.updateAndGet(_ ++ ids.map(_.value))
      ids
        .map(id => id -> special.toMap.getOrElse(id.value, PageNow.Current(article(id.value))))
        .toMap
    val redirectsAsked = AtomicReference(Vector.empty[Long])
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
      redirectsAsked.updateAndGet(_ ++ ids.map(_.value))
      ids.flatMap(id => Redirected.get(id.value).map(id -> _)).toMap

  private def article(id: Long) = Article(PageId(id), s"Article $id")

  /** The redirects the fake wiki has: 7003, a merged article, now leads to 7002. */
  private val Redirected: Map[Long, Vector[RedirectPage]] =
    Map(
      7002L -> Vector(RedirectPage(PageId(7003), "Merged into 7002")),
      7101L -> Vector(RedirectPage(PageId(7103), "Retargeted from 7101 to 7102"))
    )

  private def tally(views: (Long, Long)*): Tally =
    val pages = views.map((id, n) => PageViews(PageId(id), s"Read_as_$id", Views(n - n / 2, n / 2)))
    Tally.of(Vector(SliceCounts("xx.wiki", RankerSpec.File, "v", PageTable(pages), 3)).foreach)

  private def titles(ranking: Ranking) =
    ranking.rows.map(row => row.article.title -> row.views.total)

  "rank" should "take the most viewed articles and pass over other pages" in {
    val wiki = Wiki(1L -> PageNow.NotArticle)
    val ranking = Ranker(tally(1L -> 900, 2L -> 50, 3L -> 70, 4L -> 60), wiki)
      .rank(Selection.Top(2))
    titles(ranking) shouldBe Vector("Article 3" -> 70, "Article 4" -> 60)
    ranking.deleted shouldBe empty
  }

  it should "add a redirect's views to its target, which may rank below the redirect" in {
    val wiki = Wiki(1L -> PageNow.Redirect(Some(article(9))), 2L -> PageNow.Redirect(None))
    val ranking = Ranker(tally(1L -> 100, 2L -> 95, 3L -> 90, 4L -> 80, 9L -> 5), wiki)
      .rank(Selection.Top(2))
    titles(ranking) shouldBe Vector("Article 9" -> 105, "Article 3" -> 90)
  }

  it should "find an article whose views are split between two ids below the last place" in {
    // 600 pages of 100 fill the first lookup; the split article has 55 + 54.
    val many = (1L to 600L).map(id => id -> 100L)
    val wiki = Wiki(1001L -> PageNow.Redirect(Some(article(1002))))
    val ranking = Ranker(tally(many ++ Vector(1001L -> 55L, 1002L -> 54L)*), wiki)
      .rank(Selection.Top(3))
    titles(ranking).head shouldBe ("Article 1002" -> 109)
  }

  it should "count a page renamed between two lookups once" in {
    val wiki = Wiki(1L -> PageNow.Redirect(Some(Article(PageId(2), "New name"))))
    val ranking = Ranker(tally(1L -> 40, 2L -> 90), wiki).rank(Selection.Top(5))
    ranking.rows.map(row => row.article.pageId -> row.views.total) shouldBe Vector(
      PageId(2) -> 130L
    )
  }

  it should "keep the title a page has now when it was renamed between two lookups" in {
    // Page 2 is "Old name" when first asked and "New name" after; redirect 1 already sees the new.
    val asked = AtomicReference(Set.empty[Long])
    val wiki = new NoRedirectList:
      def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
        val before = asked.getAndUpdate(_ ++ ids.map(_.value))
        ids.map { id =>
          id -> (id.value match
            case 1L               => PageNow.Redirect(Some(Article(PageId(2), "New name")))
            case 2L if before(2L) => PageNow.Current(Article(PageId(2), "New name"))
            case 2L               => PageNow.Current(Article(PageId(2), "Old name"))
            case other            => PageNow.Current(article(other)))
        }.toMap
      def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] = Map.empty
    val ranking = Ranker(tally(1L -> 40, 2L -> 90), wiki).rank(Selection.Top(5))
    titles(ranking) shouldBe Vector("New name" -> 130L)
  }

  it should "add the views of an article's redirects, however few, without looking them up" in {
    val wiki = Wiki()
    val ranking = Ranker(tally(7001L -> 100, 7002L -> 50, 7003L -> 35), wiki)
      .rank(Selection.AtLeast(80))
    titles(ranking) shouldBe Vector("Article 7001" -> 100, "Article 7002" -> 85)
    wiki.asked.get should not contain 7003L
    wiki.redirectsAsked.get.sorted shouldBe Vector(7001L, 7002L)
  }

  it should "count a redirect's views once, where the wiki's answer about it leads" in {
    // 7103 is listed under 7101 but, asked about itself, leads to 7102.
    val wiki = Wiki(7103L -> PageNow.Redirect(Some(article(7102))))
    val ranking = Ranker(tally(7101L -> 200, 7102L -> 70, 7103L -> 60), wiki)
      .rank(Selection.AtLeast(100))
    titles(ranking) shouldBe Vector("Article 7101" -> 200, "Article 7102" -> 130)
  }

  it should "not look up pages far below the last place" in {
    val wiki = Wiki()
    val many = (1L to 500L).map(id => id -> 100L) ++ (501L to 2000L).map(id => id -> 40L)
    Ranker(tally(many*), wiki).rank(Selection.Top(500)).rows.size shouldBe 500
    wiki.asked.get.size shouldBe 500
  }

  it should "take every article over a threshold, the threshold included" in {
    val ranking = Ranker(tally(1L -> 100, 2L -> 60, 3L -> 59), Wiki())
      .rank(Selection.AtLeast(60))
    titles(ranking) shouldBe Vector("Article 1" -> 100, "Article 2" -> 60)
  }

  it should "leave out deleted pages, fill their places and say so" in {
    val ranking =
      Ranker(tally(1L -> 100, 2L -> 90, 3L -> 80, 4L -> 1), Wiki(2L -> PageNow.Gone))
        .rank(Selection.Top(2))
    titles(ranking) shouldBe Vector("Article 1" -> 100, "Article 3" -> 80)
    ranking.deleted shouldBe Vector(LeftOut("Read as 2", 90, Reason.Deleted))
  }

  it should "give what there is when the wiki has fewer articles" in {
    titles(Ranker(tally(1L -> 5), Wiki()).rank(Selection.Top(50))) shouldBe
      Vector("Article 1" -> 5)
  }

  "Tally" should "sum the slices, and count views without a page in the total only" in {
    val slice =
      SliceCounts(
        "xx.wiki",
        RankerSpec.File,
        "v",
        PageTable(Vector(PageViews(PageId(1), "Old", Views(1, 2)))),
        4
      )
    val next = slice.copy(pages = PageTable(Vector(PageViews(PageId(1), "New", Views(10, 20)))))
    val sum = Tally.of(Vector(slice, next).foreach)
    sum.pages.find(PageId(1)) shouldBe Some(PageViews(PageId(1), "New", Views(11, 22)))
    sum.total shouldBe 41
  }

object RankerSpec:
  val File: DumpFile = DumpFile(DumpSpan.Month(YearMonth.of(2026, 1)), Agent.User)
