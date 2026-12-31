package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, YearMonth}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{
  CategoryRead,
  HistoryChoice,
  PageRef,
  ToolRead,
  WorksRead
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{AffiliateFiles, Options}
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** A made-up register over several wikis, with their edit history files. The files and the wikis
  * tell of different people, so that a report shows which of the two an activity was counted from.
  */
trait SeveralWikis extends InputFiles:

  import Example.{Before, Commons}
  import HistorySite.November

  protected val Wikipedia = "uk.wikipedia"
  protected val Quotes = "uk.wikiquote"
  protected val Scans = "uk.wikisource"

  /** One whose files are split by month. */
  protected val Large = "en.wikipedia"
  protected val Now: Instant = Instant.parse("2026-12-05T12:00:00Z")

  private val Articles = Vector(Wikipedia, Quotes, Large)
  private val InMarch = Instant.parse("2026-03-15T12:00:00Z")

  protected val WikipediaYears: Vector[PartName] =
    Vector(2025, 2026).map(year => PartName(November, "ukwiki", PartSpan.OfYear(year)))
  protected val QuotesFile: PartName = PartName(November, "ukwikiquote", PartSpan.AllTime)
  protected val ScansFile: PartName = PartName(November, "ukwikisource", PartSpan.AllTime)
  private val LargeFile =
    PartName(November, "enwiki", PartSpan.OfMonth(YearMonth.of(2026, 3)))

  private val WorksPage = "Project:Works"
  private val AccountsFile = "results.txt"

  /** A row of an activity from `start` to `end`. */
  protected def row(id: String, start: String, end: String, cohort: String, within: String)(
      wiki: String,
      source: String,
      value: String,
      counts: String
  ): String =
    s"$id\t$id name\tcontests\t$start\t$end\t$wiki\t$source\t$value\t$counts\t$cohort\t$within"

  private def march(id: String, cohort: String = "", within: String = "") =
    row(id, "2026-03-10", "2026-03-20", cohort, within)

  /** One of the articles listed under `id` on `wiki`. */
  protected def articles(id: String, wiki: String, cohort: String = ""): String =
    march(id, cohort)(wiki, "category", id, "")

  /** One entered by hand. */
  protected def typed(id: String): String = march(id)("", "typed", "7", "organisers")

  /** One of photos, which only Commons tells of. */
  protected def photos(id: String): String = march(id)(Commons, "category", id, "")

  /** One not over by the end of the files' version, so that the wiki alone tells of it. */
  protected def ongoing(id: String, wiki: String): String =
    row(id, "2026-12-01", "2026-12-03", "", "")(wiki, "category", id, "")

  protected val Tagged: String = march("tagged")(Wikipedia, "hashtag", "#ExampleWeek", "")
  protected val Turn: String =
    row("turn", "2025-12-20", "2026-01-10", "yes", "")(Wikipedia, "category", "turn", "")
  protected val Old: String =
    row("old", "2025-03-10", "2025-03-20", "yes", "")(Wikipedia, "category", "old", "")
  protected val Part: String = march("part", within = "one")(Quotes, "category", "part", "")

  /** The pages of works that the editors named proofread. */
  protected val Proofread: Vector[String] = Vector(
    march("scans")(Scans, "proofread", WorksPage, ""),
    march("scans")(Scans, "accounts", AccountsFile, "editors")
  )

  /** Who edited the article "Old" of each wiki, and when, by the files and by the wiki alike but
    * for the ending of the name.
    */
  private val Edited = Vector(
    "ExampleSpring" -> Instant.parse("2025-03-15T12:00:00Z"),
    "ExampleAutumn" -> Instant.parse("2025-12-25T12:00:00Z"),
    "ExampleWinter" -> Instant.parse("2026-01-05T12:00:00Z"),
    "ExampleMarch" -> InMarch,
    // Of those who come back.
    "ExampleMarch" -> Instant.parse("2026-04-25T12:00:00Z"),
    "ExampleSpring" -> Instant.parse("2026-03-25T12:00:00Z"),
    "ExampleWinter" -> Instant.parse("2026-07-15T12:00:00Z"),
    "ExampleOngoing" -> Instant.parse("2026-12-02T12:00:00Z")
  )

  private val People = Edited.map((name, _) => name).distinct
  private def inFiles(name: String) = s"${name}Filed"
  private def onWiki(name: String) = s"${name}Live"
  private val Starter = "ExampleStarter"

  protected def wikis: FakeReads = wikis(None)

  /** The wikis, of which `broken` does not answer. */
  protected def wikis(broken: Option[String]): FakeReads =
    val old = Example.facts(1, "Old", "ExampleFounder", Before)
    val begun = Example.facts(2, "New", Starter, InMarch)
    val listed =
      CategoryRead(Vector("Old", "New").map(of => PageRef(Namespace.Main, PageTitle(of))), 0)
    val ids =
      Vector("one", "two", "three", "four", "quoted", "part", "late", "turn", "old", "large")
    val photos = Vector(
      Example.file("A", "ExampleUploader", at = InMarch),
      Example.file("B", "ExampleHelper", author = Some("ExampleAuthor"), at = InMarch)
    )
    val names = People.flatMap(name => Vector(inFiles(name), onWiki(name))) ++
      Vector(Starter, "ExampleUploader", "ExampleHelper", "ExampleAuthor")
    FakeReads(
      categories = (for
        wiki <- Articles
        id <- ids
      yield (wiki, id) -> listed).toMap ++ Vector("photos", "pictures").map(id =>
        (Commons, id) -> CategoryRead(photos.map(of => PageRef(Namespace.File, of.title)), 1)
      ),
      uploads = Vector("photos", "pictures").map(id => (Commons, id) -> photos).toMap,
      pages = (for
        wiki <- Articles
        of <- Vector(old, begun)
      yield (wiki, of.page.title) -> of).toMap,
      history = Articles
        .map(wiki =>
          (wiki, old.page.title) ->
            Edited.map((name, at) => Example.edit(onWiki(name), 2000, at))
        )
        .toMap,
      users = (for
        wiki <- Commons +: Scans +: Articles
        name <- names
      yield (wiki, name) -> Example.account(name, Some(Before))).toMap,
      activity = (for
        wiki <- Commons +: Scans +: Articles
        (name, _) <- Edited
      yield (wiki, onWiki(name)) -> Edited.collect { case (`name`, at) => at }).toMap,
      hashtagged = Map.empty,
      tool = Map(Wikipedia -> ToolRead(Map.empty)),
      works = Map((Scans, Some(WorksPage)) -> WorksRead(Namespace(250), Set("Example.djvu"))),
      broken = broken
    )

  private def idOf(name: String): String = Example.account(name, None).id.value.toString

  private def edits(database: String)(isOf: Instant => Boolean): Vector[Array[Byte]] =
    val old = Edited.map((name, at) =>
      at -> Vector(
        "page" -> "1",
        "user" -> inFiles(name),
        "userId" -> idOf(inFiles(name)),
        "delta" -> "2000",
        "pageBegun" -> HistoryLines.time(Before),
        "summary" -> "an example #ExampleWeek"
      )
    )
    val begun = InMarch.plusSeconds(1) -> Vector(
      "page" -> "2",
      "user" -> Starter,
      "userId" -> idOf(Starter),
      "delta" -> "3000",
      "pageBegun" -> HistoryLines.time(InMarch)
    )
    (old :+ begun).sortBy((at, _) => at).filter((at, _) => isOf(at)).map { (at, changes) =>
      HistoryLines.edit(1, at, (("wiki" -> database) +: changes)*)
    }

  private val Scanned = Vector(1, 2).map(page =>
    HistoryLines.edit(
      page,
      InMarch,
      "wiki" -> "ukwikisource",
      "user" -> inFiles("ExampleMarch"),
      "userId" -> idOf(inFiles("ExampleMarch")),
      "namespace" -> "250",
      "title" -> s"Example.djvu/${page.toString}",
      "tags" -> "proofreadpage-quality3",
      "parent" -> ""
    )
  )

  /** The content of each file that the site has. */
  protected val Contents: Map[PartName, Array[Byte]] =
    val years = WikipediaYears.zip(Vector(2025, 2026)).map { (name, year) =>
      name -> HistoryLines.packed(edits("ukwiki")(_.toString.startsWith(year.toString))*)
    }
    years.toMap ++ Map(
      QuotesFile -> HistoryLines.packed(edits("ukwikiquote")(_ => true)*),
      ScansFile -> HistoryLines.packed(Scanned*),
      LargeFile -> HistoryLines.packed(edits("enwiki")(_ => true)*)
    )

  /** The folder of a register, with the affiliate's files and what a count of it writes. */
  protected final class Project(register: String*):
    val dir: Path = folder()
    val out: Path = dir.resolve("report")
    private def file(name: String, rows: String*): Path = write(dir.resolve(name), rows)
    file(AccountsFile, inFiles("ExampleMarch"), onWiki("ExampleMarch")): Unit

    val options: Options = Options(
      2026,
      file(
        "activities.tsv",
        "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin" +:
          register*
      ),
      Some(file("rules.tsv", "rule\tvalue", "small-group\t1")),
      None,
      None,
      None,
      out,
      dir.resolve("cache"),
      keep = false,
      Some(
        AffiliateFiles(
          file("p.tsv", "programme\tname\tdirection\toverlap", "contests\tC\tc\t"),
          file(
            "d.tsv",
            "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to",
            "c\tC\t\t\t\t"
          ),
          None
        )
      ),
      Labels.English,
      HistoryChoice.Newest,
      replicas = true
    )

    /** With the days of an activity in each year that has them. */
    def byDays: Options =
      options.copy(rules = Some(file("rules.tsv", "rule\tvalue", "year\tdays", "small-group\t1")))

    def withoutHistory: Options = options.copy(history = HistoryChoice.Off)

    /** What the report's folder holds, by the files' names. */
    def files: Map[String, String] =
      if !Files.exists(out) then Map.empty
      else
        Using.resource(Files.walk(out))(
          _.iterator.asScala
            .filter(Files.isRegularFile(_))
            .map(file => out.relativize(file).toString -> Files.readString(file, UTF_8))
            .toMap
        )
