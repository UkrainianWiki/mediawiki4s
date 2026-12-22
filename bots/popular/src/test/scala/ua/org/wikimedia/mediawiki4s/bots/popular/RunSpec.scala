package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.pageviews.{DumpFile, PageViews, SliceCounts, Views}

class RunSpec extends AnyFlatSpec with Matchers:

  private val options = Options(
    "xx.wiki",
    LocalDate.of(2026, 1, 1),
    LocalDate.of(2026, 2, 1),
    Selection.Top(2),
    allTraffic = true,
    exclusions = None,
    wikiExclusions = true,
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
        Vector(PageViews(1, "One", Views(30, 70)), PageViews(2, "Two", Views(40, 0)))
      case "pageviews-20260201-user.bz2" => Vector(PageViews(2, "Two", Views(5, 0)))
    SliceCounts("xx.wiki", file, "v", pages, 10)

  private def inOrder(files: Vector[DumpFile], use: SliceCounts => Unit): Unit =
    files.foreach(file => use(counts(file)))

  private object Wiki extends PageDirectory:
    def lookup(ids: Vector[Long]): Map[Long, PageNow] =
      ids.map(id => id -> PageNow.Current(Article(id, if id == 1 then "One" else "Two"))).toMap
    def redirectsOf(ids: Vector[Long]): Map[Long, Vector[RedirectPage]] =
      // "One" also redirects: the stored title of an article renamed since, counted once.
      ids
        .filter(_ == 1L)
        .map(id => id -> Vector(RedirectPage(9, "Uno"), RedirectPage(10, "One")))
        .toMap

  private final class Source(total: Long) extends ViewSource:
    def allTraffic(title: String): Long = Map("One" -> 150L, "Uno" -> 7L, "Two" -> 46L)(title)
    def wikiTotal: Long = total

  private def report(total: Long) =
    Run(options, inOrder, Source(total), Wiki, Exclusions(Map.empty, Map.empty)).report()

  "report" should "sum months and days, and count redirects in all traffic" in {
    report(165).ranking.rows shouldBe Vector(
      Ranked(Article(1, "One"), Views(30, 70), Some(157)),
      Ranked(Article(2, "Two"), Views(45, 0), Some(46))
    )
  }

  "Render" should "write the list in every format" in {
    val ranking = report(165).ranking
    Render.list(ranking, Format.Text, Labels.English, MobileFlag.Default) shouldBe
      """#  readers  all  mobile  article
        |1      100  157     70%  One
        |2       45   46    0% ?  Two
        |""".stripMargin
    Render.list(ranking, Format.Wiki, Labels.English, MobileFlag.Default) shouldBe
      """{| class="wikitable sortable"
        |! # !! Article !! Readers' views !! All views, bots included
        ||-
        || 1 || [[One]] || {{formatnum:100}} || {{formatnum:157}}
        ||-
        || 2 || [[Two]] || {{formatnum:45}} || {{formatnum:46}}
        ||}
        |""".stripMargin
    Render
      .list(ranking, Format.Tsv, Labels.English, MobileFlag.Default)
      .linesIterator
      .drop(1)
      .next() shouldBe
      "1\tOne\t1\t100\t30\t70\t157"
  }

  it should "flag by the cut-offs it is given" in {
    val ranking = report(165).ranking
    val wide = Render.list(ranking, Format.Text, Labels.English, MobileFlag(0, 100))
    wide should not include "?"
    Render.notes(report(165), MobileFlag(0, 100)) should have size 2
  }

  "Labels" should "be the wiki's language's, English for what it lacks" in {
    Labels.forWiki("uk.wikisource").article shouldBe "Стаття"
    Labels.forWiki("xx.wiki") shouldBe Labels.English
    Labels.read(Seq("# a comment", "", "rank\tNo.", "no tab")) shouldBe Map("rank" -> "No.")
  }

  "notes" should "tell whether the totals agree, and which articles to look at" in {
    Render.notes(report(165), MobileFlag.Default) shouldBe Vector(
      "xx.wiki, 2026-01-01 to 2026-02-01: 2 articles, ranked by readers' views",
      "check: the dumps' 165 views are the REST API's total",
      "look at: Two (0% mobile), perhaps not readers"
    )
    Render.notes(report(166), MobileFlag.Default)(1) should include("less than 1% apart")
    Render.notes(report(170), MobileFlag.Default)(1) should startWith("WARNING")
  }

  "exclusions" should "leave out titles of both lists, and check only the operator's" in {
    val exclusions = Exclusions(
      Map("Two" -> "kept for the wiki", "Gone" -> "not read this time"),
      Map("Two" -> "the operator's reason", "Typo" -> "misspelt")
    )
    val ranking = Run(options, inOrder, Source(165), Wiki, exclusions).report().ranking
    ranking.rows.map(_.article.title) shouldBe Vector("One")
    ranking.leftOut.map(_.reason) shouldBe Vector(Reason.Excluded("the operator's reason"))
    ranking.unusedExclusions shouldBe Vector("Typo")
  }

  they should "be kept for uk.wikipedia, and for no wiki without a list" in {
    Run.wikiExclusions("uk.wikipedia") should contain(
      "YouTube" -> "technical traffic: left out of the 2025 list"
    )
    Run.wikiExclusions("uk.wikipedia").keySet should not contain "Україна"
    Run.wikiExclusions("xx.wiki") shouldBe empty
  }

  they should "read titles with reasons" in {
    Run.exclusions(Seq("# comment", "", "Example_page\tlinked from an app", "Other")) shouldBe
      Map("Example page" -> "linked from an app", "Other" -> "no reason given")
  }
