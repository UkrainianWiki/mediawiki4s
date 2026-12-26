package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.nio.file.Path

import scala.collection.mutable.ArrayBuffer

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{DisplayName, TestFonts}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.{DumpFile, PageTable, PageViews, SliceCounts, Views}

/** A run's data without the network: the counts, views and pages of [[FakeSources]]' fake wiki, the
  * names `lookup` gives, and the pinned fonts with no logos. It records which of its methods were
  * called, in order.
  */
final class FakeSources(lookup: Vector[Ranked] => Map[PageId, DisplayName]) extends Sources:
  private val made = ArrayBuffer.empty[String]

  /** The methods called, in order: `count`, `names` and `cardAssets {cache}`. */
  def calls: Vector[String] = made.synchronized(made.toVector)

  private def called(name: String): Unit = made.synchronized(made += name): Unit

  def count(options: Options, tell: Event => Unit): Report =
    called("count")
    def told(files: Vector[DumpFile], use: SliceCounts => Unit): Unit =
      files.zipWithIndex.foreach { (file, index) =>
        tell(Event.Counted(file.span, index + 1, files.size))
        use(FakeSources.counts(file))
      }
    Run(options, told, FakeSources.views(FakeSources.Total), FakeSources.Directory).report()

  def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
    called("names")
    lookup(rows)

  def cardAssets(cache: Path, tell: Event => Unit): CardAssets =
    called(s"cardAssets ${cache.toString}")
    CardAssets(TestFonts.require(), Map.empty)

object FakeSources:

  /** The fake wiki's total of people's views, the dumps' and the REST API's alike. */
  val Total: Long = 165

  /** Sources whose names are `found`'s for the rows asked about. */
  def apply(found: Map[PageId, DisplayName]): FakeSources =
    new FakeSources(rows =>
      rows.flatMap(row => found.get(row.article.pageId).map(row.article.pageId -> _)).toMap
    )

  /** Sources whose name lookup fails with `error`. */
  def failing(error: Throwable): FakeSources = new FakeSources(_ => throw error)

  /** The wiki's part of each dump file: three articles over a month and a day. */
  def counts(file: DumpFile): SliceCounts = file.name match
    case "pageviews-202601-user.bz2" =>
      SliceCounts(
        "xx.wiki",
        file,
        "v",
        PageTable(
          Vector(
            PageViews(PageId(1), PageTitle("One"), Views(30, 70)),
            PageViews(PageId(2), PageTitle("Two"), Views(40, 0))
          )
        ),
        10
      )
    case "pageviews-20260201-user.bz2" =>
      SliceCounts(
        "xx.wiki",
        file,
        "v",
        PageTable(
          Vector(
            PageViews(PageId(2), PageTitle("Two"), Views(5, 0)),
            PageViews(PageId(3), PageTitle("Three"), Views(4, 0))
          )
        ),
        6
      )

  /** Gives each file's counts in their order. */
  def inOrder(files: Vector[DumpFile], use: SliceCounts => Unit): Unit =
    files.foreach(file => use(counts(file)))

  private val titles = Map(PageId(1) -> "One", PageId(2) -> "Two", PageId(3) -> "Three")

  /** The wiki's pages: each counted id is an article under its title; "One" has redirects. */
  object Directory extends NoRedirectList:
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      ids
        .flatMap(id =>
          titles.get(id).map(title => id -> PageNow.Current(Article(id, PageTitle(title))))
        )
        .toMap
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
      // "One" also redirects: the stored title of an article renamed since, counted once.
      ids
        .filter(_ == PageId(1))
        .map(id =>
          id -> Vector(
            RedirectPage(PageId(9), PageTitle("Uno")),
            RedirectPage(PageId(10), PageTitle("One"))
          )
        )
        .toMap

  /** All traffic by title, and `total` as the REST API's total of people's views. */
  def views(total: Long): ViewSource = new ViewSource:
    def allTraffic(title: PageTitle): Long =
      Map("One" -> 150L, "Uno" -> 7L, "Two" -> 46L, "Three" -> 4L)(title.value)
    def wikiTotal: Long = total
