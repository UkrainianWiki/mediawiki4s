package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.Path
import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Decision, Review}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.{DumpFile, PageTable, PageViews, SliceCounts, Views}

class RunSpec extends AnyFlatSpec with Matchers:

  private val options = Options(
    "xx.wiki",
    LocalDate.of(2026, 1, 1),
    LocalDate.of(2026, 2, 1),
    Selection.Top(1),
    spare = 1,
    allTraffic = true,
    review = None,
    reviewOut = None,
    MobileFlag.Default,
    Format.Text,
    out = None,
    Path.of("cache"),
    connections = 3,
    cards = None
  )

  private def counts(file: DumpFile): SliceCounts =
    val pages = file.name match
      case "pageviews-202601-user.bz2" =>
        Vector(
          PageViews(PageId(1), "One", Views(30, 70)),
          PageViews(PageId(2), "Two", Views(40, 0))
        )
      case "pageviews-20260201-user.bz2" => Vector(PageViews(PageId(2), "Two", Views(5, 0)))
    SliceCounts("xx.wiki", file, "v", PageTable(pages), 10)

  private def inOrder(files: Vector[DumpFile], use: SliceCounts => Unit): Unit =
    files.foreach(file => use(counts(file)))

  private object Wiki extends NoRedirectList:
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      ids
        .map(id => id -> PageNow.Current(Article(id, if id == PageId(1) then "One" else "Two")))
        .toMap
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
      // "One" also redirects: the stored title of an article renamed since, counted once.
      ids
        .filter(_ == PageId(1))
        .map(id => id -> Vector(RedirectPage(PageId(9), "Uno"), RedirectPage(PageId(10), "One")))
        .toMap

  private final class Source(total: Long) extends ViewSource:
    def allTraffic(title: String): Long = Map("One" -> 150L, "Uno" -> 7L, "Two" -> 46L)(title)
    def wikiTotal: Long = total

  private def report(total: Long) =
    Run(options, inOrder, Source(total), Wiki).report()

  "report" should "count the spare rows, sum months and days, and count redirects in all traffic" in {
    report(165).ranking.rows shouldBe Vector(
      Ranked(Article(PageId(1), "One"), Views(30, 70), Some(157)),
      Ranked(Article(PageId(2), "Two"), Views(45, 0), Some(46))
    )
  }

  "Render" should "write the list in every format" in {
    val ranking = report(165).ranking
    Render.list(ranking.rows, Format.Text, Labels.English, MobileFlag.Default) shouldBe
      """#  readers  all  mobile  article
        |-  -------  ---  ------  -------
        |1      100  157  70%     One
        |2       45   46  0% ?    Two
        |""".stripMargin
    Render.list(ranking.rows, Format.Wiki, Labels.English, MobileFlag.Default) shouldBe
      """{| class="wikitable sortable"
        |! # !! Article !! Readers' views !! All views, bots included
        ||-
        || 1 || [[One]] || {{formatnum:100}} || {{formatnum:157}}
        ||-
        || 2 || [[Two]] || {{formatnum:45}} || {{formatnum:46}}
        ||}
        |""".stripMargin
    Render
      .list(ranking.rows, Format.Tsv, Labels.English, MobileFlag.Default)
      .linesIterator
      .drop(1)
      .next() shouldBe
      "1\tOne\t1\t100\t30\t70\t157"
  }

  it should "link a title with a colon as the wiki's editors write it" in {
    val row = Ranked(Article(PageId(3), "Star Wars: Episode IV"), Views(5, 5), None)
    Render.list(Vector(row), Format.Wiki, Labels.English, MobileFlag.Default) should
      include("| 1 || [[Star Wars: Episode IV]] || {{formatnum:10}}")
  }

  it should "flag by the cut-offs it is given" in {
    val ranking = report(165).ranking
    val wide = Render.list(ranking.rows, Format.Text, Labels.English, MobileFlag(0, 100))
    wide should not include "?"
    notes(165, MobileFlag(0, 100)).filter(_.startsWith("look at")) shouldBe empty
  }

  "Labels" should "be the wiki's language's, English for what it lacks" in {
    Labels.forWiki("uk.wikisource").article shouldBe "Стаття"
    Labels.forWiki("xx.wiki") shouldBe Labels.English
    Labels.read(Seq("# a comment", "", "rank\tNo.", "no tab")) shouldBe Map("rank" -> "No.")
  }

  private def notes(total: Long, flag: MobileFlag) =
    val counted = report(total)
    Render.notes(
      counted,
      Review(counted.ranking.rows, Vector.empty, Selection.Top(2)),
      Selection.Top(2),
      flag
    )

  "notes" should "tell whether the totals agree, and which articles to look at" in {
    notes(165, MobileFlag.Default) shouldBe Vector(
      "xx.wiki, 2026-01-01 to 2026-02-01: 2 articles, ranked by readers' views",
      "check: the dumps' 165 views are the REST API's total",
      "redirects read 1970-01-01T00:00:00Z from the wiki's API",
      "look at: Two (0% mobile), perhaps not readers",
      "list: 2 of 2 articles (0 left out, 0 spare unused)"
    )
    notes(166, MobileFlag.Default)(1) should include("less than 1% apart")
    notes(170, MobileFlag.Default)(1) should startWith("WARNING")
  }

  they should "name what the review left out, and the deleted pages" in {
    val counted = report(165)
    val decisions = Vector(Decision(Some(PageId(1)), "One", None, Some("technical")))
    val reviewed = Review(counted.ranking.rows, decisions, Selection.Top(1))
    Render.notes(counted, reviewed, Selection.Top(1), MobileFlag.Default) should contain allOf (
      "xx.wiki, 2026-01-01 to 2026-02-01: 1 articles, ranked by readers' views",
      "left out: One, 100 views, excluded: technical",
      "list: 1 of 1 articles (1 left out, 0 spare unused)"
    )
  }

  they should "say which ids an article's views came from, and when the redirects were read" in {
    def part(id: Long, views: Long) = Part(PageId(id), s"Read as ${id.toString}", views)
    def row(id: Long, views: Long) =
      Ranked(Article(PageId(id), s"Article ${id.toString}"), Views(views, 0), None)
    val rows = Vector(row(30, 1050), row(10, 120), row(20, 100))
    val ranking = Ranking(
      rows,
      Vector.empty,
      Map(
        PageId(10) -> Combined(Vector(part(10, 40), part(11, 40), part(12, 40)), 0),
        PageId(30) -> Combined(part(30, 50) +: (2001L to 2009L).map(part(_, 1)).toVector, 991)
      ),
      Instant.parse("2026-01-02T03:04:05Z"),
      RedirectSource.Dump(LocalDate.of(2026, 1, 1))
    )
    val counted = Report("xx.wiki", options.from, options.to, ranking, 1270, 1270)
    val lines = Render.notes(
      counted,
      Review(rows, Vector.empty, Selection.Top(3)),
      Selection.Top(3),
      MobileFlag(0, 100)
    )
    lines.slice(2, 5) shouldBe Vector(
      "redirects read 2026-01-02T03:04:05Z: the dump of 2026-01-01 and the recent changes since",
      "combined: Article 30 = Read as 30 50 + " +
        (2001 to 2009).map(id => s"Read as ${id.toString} 1").mkString(" + ") + " + 991 more",
      "combined: Article 10 = Read as 10 40 + Read as 11 40 + Read as 12 40"
    )
    lines.filter(_.startsWith("combined:")).size shouldBe 2
  }
