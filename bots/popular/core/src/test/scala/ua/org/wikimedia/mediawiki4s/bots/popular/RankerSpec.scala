package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.time.{Instant, YearMonth}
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

  /** Pages by id: `Article {id}` unless `special` says otherwise, or a redirect when `list` names
    * it; the redirect list `list` (redirect id to target title) read at [[ListedAt]]; a title
    * resolves as `resolves` says, else `Article {id}` to that article and others to none. The ids
    * and titles it was asked about are kept.
    */
  private final class Wiki(
      list: Map[Long, String],
      resolves: Map[String, Option[Article]],
      special: (Long, PageNow)*
  ) extends PageDirectory:
    val asked = AtomicReference(Vector.empty[Long])
    val titlesAsked = AtomicReference(Vector.empty[String])
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      asked.updateAndGet(_ ++ ids.map(_.value))
      ids.map { id =>
        id -> special.toMap.getOrElse(
          id.value,
          list
            .get(id.value)
            .fold(PageNow.Current(article(id.value)))(title => PageNow.Redirect(resolve(title)))
        )
      }.toMap
    val redirectsAsked = AtomicReference(Vector.empty[Long])
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
      redirectsAsked.updateAndGet(_ ++ ids.map(_.value))
      ids.flatMap(id => Redirected.get(id.value).map(id -> _)).toMap
    def redirectTargets(): RedirectTargets =
      val builder = RedirectTargets.builder(ListedAt, RedirectSource.Api)
      list.foreach((id, target) => builder.add(PageId(id), PageTitle(target)))
      builder.result()
    def redirectChangesSince(since: Instant): RedirectChanges = RedirectChanges.None
    def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
      titlesAsked.updateAndGet(_ ++ titles.map(_.value))
      titles.map(title => title -> Resolution(resolve(title.value), Vector.empty)).toMap
    private def resolve(title: String): Option[Article] =
      resolves.getOrElse(
        title,
        title
          .stripPrefix("Article ")
          .toLongOption
          .filter(_ => title.startsWith("Article "))
          .map(article)
      )

  /** A wiki without a redirect list. */
  private def plain(special: (Long, PageNow)*) = Wiki(Map.empty, Map.empty, special*)

  private val ListedAt = Instant.parse("2026-01-02T03:04:05Z")

  /** 600 articles of 100 views each: the first lookup takes 500, so the list's last place, 100, is
    * known before the ids below them are reached.
    */
  private val many = (1L to 600L).map(id => id -> 100L)

  private def article(id: Long) = Article(PageId(id), PageTitle(s"Article $id"))

  /** The redirects the fake wiki has: 7003, a merged article, now leads to 7002. */
  private val Redirected: Map[Long, Vector[RedirectPage]] =
    Map(
      7002L -> Vector(RedirectPage(PageId(7003), PageTitle("Merged into 7002"))),
      7101L -> Vector(RedirectPage(PageId(7103), PageTitle("Retargeted from 7101 to 7102"))),
      7301L -> Vector(RedirectPage(PageId(7303), PageTitle("Retargeted from 7302 to 7301")))
    )

  private def tally(views: (Long, Long)*): Tally =
    val pages = views.map((id, n) =>
      PageViews(PageId(id), PageTitle(s"Read_as_$id"), Views(n - n / 2, n / 2))
    )
    Tally.of(Vector(SliceCounts("xx.wiki", RankerSpec.File, "v", PageTable(pages), 3)).foreach)

  private def titles(ranking: Ranking) =
    ranking.rows.map(row => row.article.title.value -> row.views.total)

  "rank" should "take the most viewed articles and pass over other pages" in {
    val wiki = plain(1L -> PageNow.NotArticle)
    val ranking = Ranker(tally(1L -> 900, 2L -> 50, 3L -> 70, 4L -> 60), wiki)
      .rank(Selection.Top(2))
    titles(ranking) shouldBe Vector("Article 3" -> 70, "Article 4" -> 60)
    ranking.deleted shouldBe empty
  }

  it should "add a redirect's views to its target, which may rank below the redirect" in {
    val wiki = plain(1L -> PageNow.Redirect(Some(article(9))), 2L -> PageNow.Redirect(None))
    val ranking = Ranker(tally(1L -> 100, 2L -> 95, 3L -> 90, 4L -> 80, 9L -> 5), wiki)
      .rank(Selection.Top(2))
    titles(ranking) shouldBe Vector("Article 9" -> 105, "Article 3" -> 90)
  }

  it should "find an article whose views are split between two ids below the last place" in {
    // The split article has 55 + 54, the redirect 1001 in the wiki's list.
    val wiki = Wiki(Map(1001L -> "Article 1002"), Map.empty)
    val ranking = Ranker(tally(many ++ Vector(1001L -> 55L, 1002L -> 54L)*), wiki)
      .rank(Selection.Top(3))
    titles(ranking).head shouldBe ("Article 1002" -> 109)
  }

  it should "find an article whose views are split between three ids, each under half of the last place" in {
    val wiki = Wiki(Map(1002L -> "Article 1001", 1003L -> "Article 1001"), Map.empty)
    val ranking = Ranker(tally(many ++ Vector(1001L -> 40L, 1002L -> 40L, 1003L -> 40L)*), wiki)
      .rank(Selection.Top(3))
    titles(ranking).head shouldBe ("Article 1001" -> 120)
    ranking.combined(PageId(1001)) shouldBe Combined(
      Vector(
        Part(PageId(1001), PageTitle("Read as 1001"), 40),
        Part(PageId(1002), PageTitle("Read as 1002"), 40),
        Part(PageId(1003), PageTitle("Read as 1003"), 40)
      ),
      0
    )
    ranking.redirectsAt shouldBe ListedAt
  }

  it should "follow a redirect whose target title is itself a redirect" in {
    // 1101 leads to "Old 1100", which leads on to 1100; prop=redirects of 1100 would not list 1101.
    val wiki = Wiki(Map(1101L -> "Old 1100"), Map("Old 1100" -> Some(article(1100))))
    val ranking = Ranker(tally(many ++ Vector(1100L -> 90L, 1101L -> 30L)*), wiki)
      .rank(Selection.Top(3))
    titles(ranking).head shouldBe ("Article 1100" -> 120)
  }

  it should "resolve each target once however many redirects lead to it" in {
    val redirects = (2001L to 3000L).map(id => id -> "Article 30")
    val wiki = Wiki(redirects.toMap, Map.empty)
    val ranking = Ranker(tally((30L -> 50L) +: redirects.map((id, _) => id -> 1L)*), wiki)
      .rank(Selection.Top(1))
    titles(ranking) shouldBe Vector("Article 30" -> 1050)
    wiki.titlesAsked.get shouldBe Vector("Article 30")
    ranking.combined(PageId(30)).parts.size shouldBe 10
    ranking.combined(PageId(30)).parts.head shouldBe Part(PageId(30), PageTitle("Read as 30"), 50)
    ranking.combined(PageId(30)).more shouldBe 991
  }

  it should "resolve the targets of viewed redirects only" in {
    val wiki = Wiki(Map(41L -> "Article 40", 42L -> "Article 43"), Map.empty)
    Ranker(tally(40L -> 50, 41L -> 5), wiki).rank(Selection.Top(1))
    wiki.titlesAsked.get shouldBe Vector("Article 40")
  }

  it should "stop looking up at the last place" in {
    val wiki = plain()
    val first = (1L to 500L).map(id => id -> 100L)
    Ranker(tally(first ++ Vector(501L -> 99L, 502L -> 60L)*), wiki).rank(Selection.Top(500))
    wiki.asked.get should contain noneOf (501L, 502L)
  }

  it should "count a redirect of the list that is an article again as its own" in {
    val wiki = Wiki(Map(41L -> "Article 40"), Map.empty, 41L -> PageNow.Current(article(41)))
    val ranking = Ranker(tally(40L -> 50, 41L -> 80), wiki).rank(Selection.Top(2))
    titles(ranking) shouldBe Vector("Article 41" -> 80, "Article 40" -> 50)
    ranking.combined shouldBe empty
  }

  it should "count a page renamed between two lookups once" in {
    val wiki = plain(1L -> PageNow.Redirect(Some(Article(PageId(2), PageTitle("New name")))))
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
            case 1L => PageNow.Redirect(Some(Article(PageId(2), PageTitle("New name"))))
            case 2L if before(2L) => PageNow.Current(Article(PageId(2), PageTitle("New name")))
            case 2L               => PageNow.Current(Article(PageId(2), PageTitle("Old name")))
            case other            => PageNow.Current(article(other)))
        }.toMap
      def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] = Map.empty
    val ranking = Ranker(tally(1L -> 40, 2L -> 90), wiki).rank(Selection.Top(5))
    titles(ranking) shouldBe Vector("New name" -> 130L)
  }

  it should "add the views of an article's redirects, however few, asking the wiki about each" in {
    val wiki = Wiki(Map(7003L -> "Article 7002"), Map.empty)
    val ranking = Ranker(tally(7001L -> 100, 7002L -> 50, 7003L -> 35), wiki)
      .rank(Selection.AtLeast(80))
    titles(ranking) shouldBe Vector("Article 7001" -> 100, "Article 7002" -> 85)
    wiki.asked.get should contain(7003L)
    wiki.redirectsAsked.get.sorted shouldBe Vector(7001L, 7002L)
  }

  it should "not count a listed redirect the wiki says no longer leads to the article" in {
    // 7203 was deleted since the list was read (a suppressed deletion is in no log a reader
    // sees), and 7204 now leads to 7201; the list still leads both to 7202.
    val wiki = Wiki(
      Map(7203L -> "Article 7202", 7204L -> "Article 7202"),
      Map.empty,
      7203L -> PageNow.Gone,
      7204L -> PageNow.Redirect(Some(article(7201)))
    )
    val ranking = Ranker(tally(7201L -> 100, 7202L -> 50, 7203L -> 35, 7204L -> 20), wiki)
      .rank(Selection.AtLeast(80))
    titles(ranking) shouldBe Vector("Article 7201" -> 120)
  }

  it should "ask about the listed redirects only of articles that reach the last place" in {
    val wiki = Wiki(Map(8003L -> "Article 8002"), Map.empty)
    Ranker(tally(8001L -> 100, 8002L -> 10, 8003L -> 1), wiki).rank(Selection.AtLeast(80))
    wiki.asked.get should not contain 8003L
  }

  it should "count a redirect's views once, where the wiki's answer about it leads" in {
    // prop=redirects lists 7103 under 7101, but the redirect list, and the wiki asked about it,
    // lead it to 7102.
    val wiki = Wiki(Map(7103L -> "Article 7102"), Map.empty)
    val ranking = Ranker(tally(7101L -> 200, 7102L -> 70, 7103L -> 60), wiki)
      .rank(Selection.AtLeast(100))
    titles(ranking) shouldBe Vector("Article 7101" -> 200, "Article 7102" -> 130)
  }

  it should "ask about a listed redirect the wiki gives to an article that reaches the last place" in {
    // The list leads 7303 to 7302, below the last place; prop=redirects lists it under 7301, and
    // the wiki asked about it agrees.
    val wiki = Wiki(
      Map(7303L -> "Article 7302"),
      Map.empty,
      7303L -> PageNow.Redirect(Some(article(7301)))
    )
    val ranking = Ranker(tally(7301L -> 200, 7302L -> 70, 7303L -> 60), wiki)
      .rank(Selection.AtLeast(150))
    titles(ranking) shouldBe Vector("Article 7301" -> 260)
    wiki.asked.get should contain(7303L)
  }

  it should "not look up pages far below the last place" in {
    val wiki = plain()
    val many = (1L to 500L).map(id => id -> 100L) ++ (501L to 2000L).map(id => id -> 40L)
    Ranker(tally(many*), wiki).rank(Selection.Top(500)).rows.size shouldBe 500
    wiki.asked.get.size shouldBe 500
  }

  it should "take every article over a threshold, the threshold included" in {
    val ranking = Ranker(tally(1L -> 100, 2L -> 60, 3L -> 59), plain())
      .rank(Selection.AtLeast(60))
    titles(ranking) shouldBe Vector("Article 1" -> 100, "Article 2" -> 60)
  }

  it should "leave out deleted pages, fill their places and say so" in {
    val ranking =
      Ranker(tally(1L -> 100, 2L -> 90, 3L -> 80, 4L -> 1), plain(2L -> PageNow.Gone))
        .rank(Selection.Top(2))
    titles(ranking) shouldBe Vector("Article 1" -> 100, "Article 3" -> 80)
    ranking.deleted shouldBe Vector(LeftOut(PageTitle("Read as 2"), 90, Reason.Deleted))
  }

  it should "give what there is when the wiki has fewer articles" in {
    titles(Ranker(tally(1L -> 5), plain()).rank(Selection.Top(50))) shouldBe
      Vector("Article 1" -> 5)
  }

  "Tally" should "sum the slices, and count views without a page in the total only" in {
    val slice =
      SliceCounts(
        "xx.wiki",
        RankerSpec.File,
        "v",
        PageTable(Vector(PageViews(PageId(1), PageTitle("Old"), Views(1, 2)))),
        4
      )
    val next =
      slice.copy(pages = PageTable(Vector(PageViews(PageId(1), PageTitle("New"), Views(10, 20)))))
    val sum = Tally.of(Vector(slice, next).foreach)
    sum.pages.find(PageId(1)) shouldBe Some(PageViews(PageId(1), PageTitle("New"), Views(11, 22)))
    sum.total shouldBe 41
  }

object RankerSpec:
  val File: DumpFile = DumpFile(DumpSpan.Month(YearMonth.of(2026, 1)), Agent.User)
