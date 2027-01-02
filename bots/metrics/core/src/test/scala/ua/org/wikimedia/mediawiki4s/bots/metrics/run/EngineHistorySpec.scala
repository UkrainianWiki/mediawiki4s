package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, YearMonth}
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.model.StatusCode
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{
  CategoryRead,
  HistoryChoice,
  HistorySource,
  ListedSizes,
  PageRef,
  WorksRead
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Completeness, Labels, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  Call,
  Example,
  FakeReads,
  HistoryLines,
  InputFiles,
  YearEvents
}
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** Whole runs over the edit history files. The files and the wikis have different edits of one
  * article, so that the people counted tell which of the two was read.
  */
class EngineHistorySpec extends AnyFlatSpec with Matchers with InputFiles:

  import Example.{Before, Commons}
  import HistorySite.November

  private val Wikipedia = "uk.wikipedia"
  private val Quotes = "uk.wikiquote"
  private val Now = Instant.parse("2026-12-05T12:00:00Z")

  private val Inside = Instant.parse("2026-03-15T12:00:00Z")
  private val InDecember = Instant.parse("2026-12-02T12:00:00Z")

  private val InFiles = "ExampleFiled"
  private val OnWiki = "ExampleLive"
  private val Early = "ExampleEarly"

  /** A bot on Wikisource alone. */
  private val Robot = "ExampleRobot"

  private val Header =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin"

  private def dated(id: String, start: String, end: String)(
      wiki: String,
      source: String,
      value: String
  ): String =
    s"$id\t$id name\tcontests\t$start\t$end\t$wiki\t$source\t$value\t\t\t"

  private def march(id: String) = dated(id, "2026-03-10", "2026-03-20")
  private def december(id: String) = dated(id, "2026-12-01", "2026-12-03")

  private val Contest = march("contest")(Wikipedia, "category", "Example articles")
  private val Tagged = march("week")(Wikipedia, "hashtag", "#ExampleWeek")
  private val Late = december("late")(Wikipedia, "category", "Example articles")
  private val Quoting = march("quoting")(Quotes, "category", "Example articles")

  /** A row that names the editors of an activity in the file [[Results]]. */
  private val Results = "results.txt"
  private def editorsOf(row: String): String = row.replace(s"$Results\t", s"$Results\teditors")
  private val Naming = editorsOf(march("results")(Wikipedia, "accounts", Results))

  private val Year = PartName(November, "ukwiki", PartSpan.OfYear(2026))
  private val Quoted = PartName(November, "ukwikiquote", PartSpan.AllTime)

  private val Scans = "uk.wikisource"
  private val WorksPage = "Project:Works"
  private val MoreWorks = "Project:More"
  private val Scanned = PartName(November, "ukwikisource", PartSpan.AllTime)

  private def line(changes: (String, String)*) =
    val user = Seq("user" -> InFiles, "userId" -> InFiles.hashCode.abs.toString)
    val edit = Seq("delta" -> "2000", "pageBegun" -> HistoryLines.time(Before))
    HistoryLines.edit(1, Inside, (user ++ edit ++ changes)*)

  private val WikipediasFile =
    HistoryLines.packed(line("summary" -> "an example #ExampleWeek"))
  private val QuotesFile = HistoryLines.packed(line("wiki" -> "ukwikiquote"))

  private def wikis(
      broken: Option[String],
      activity: Map[(String, String), Vector[Instant]]
  ): FakeReads =
    val wikis = Vector(Wikipedia, Quotes, Scans)
    val article = Example.facts(1, "Old", "ExampleFounder", Before)
    val listed =
      CategoryRead(Vector(PageRef(Namespace.Main, PageTitle("Old"))), 0)
    FakeReads(
      categories = wikis.map(wiki => (wiki, "Example articles") -> listed).toMap,
      pages = wikis.map(wiki => (wiki, article.page.title) -> article).toMap,
      history = wikis
        .map(wiki =>
          (wiki, article.page.title) ->
            Vector(Example.edit(OnWiki, 2000, Inside), Example.edit(OnWiki, 2000, InDecember))
        )
        .toMap,
      users = (for
        wiki <- wikis
        name <- Vector(InFiles, OnWiki, Early)
      yield (wiki, name) -> Example.account(name, Some(Before))).toMap ++ Map(
        (Wikipedia, Robot) -> Example.account(Robot, Some(Before)),
        (Scans, Robot) -> Example.account(Robot, Some(Before), bot = true)
      ),
      works = Map(
        (Scans, Some(WorksPage)) -> WorksRead(Namespace(250), Set("Example.djvu", "New name.djvu")),
        (Scans, Some(MoreWorks)) -> WorksRead(Namespace(250), Set("Other.djvu")),
        (Scans, Some("Project:Empty")) -> WorksRead(Namespace(250), Set.empty),
        (Scans, None) -> WorksRead(Namespace(250), Set.empty)
      ),
      broken = broken,
      activity = activity
    )

  private final class Fixture(
      site: HistorySite,
      register: Seq[String],
      broken: Option[String] = None,
      activity: Map[(String, String), Vector[Instant]] = Map.empty
  ):
    val dir: Path = folder()
    val out: Path = dir.resolve("report")
    val kept: Path = Files.createDirectory(dir.resolve("history"))
    val reads: FakeReads = wikis(broken, activity)
    private val lines = ConcurrentLinkedQueue[String]()

    def told: Vector[String] = lines.asScala.toVector
    def requests: Vector[String] = site.requests

    private val programmes =
      write(dir.resolve("p.tsv"), Seq("programme\tname\tdirection\toverlap", "contests\tC\tc\t"))
    private val directions = write(
      dir.resolve("d.tsv"),
      Seq("direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to", "c\tC\t\t\t\t")
    )

    val options: Options = Options(
      2026,
      write(dir.resolve("activities.tsv"), Header +: register),
      None,
      None,
      None,
      None,
      out,
      dir.resolve("cache"),
      keep = false,
      Some(AffiliateFiles(programmes, directions, None)),
      Labels.English,
      HistoryChoice.Newest,
      replicas = true
    )

    private val heard = ConcurrentLinkedQueue[RunEvent]()

    def events: Vector[RunEvent] = heard.asScala.toVector

    /** The stages told first. */
    def stages: Vector[RunStage] = events.collectFirst { case RunEvent.Stages(all) => all }.get

    /** The stages that began, the writing left out. */
    def begun: Vector[RunStage] = events.collect { case RunEvent.StageBegun(one, _) => one }

    /** How much was done at last of `stage`, which has to be all of it. */
    def measured(stage: RunStage): Long =
      val all = events.collect { case RunEvent.Measured(`stage`, done, of) => done -> of }
      all.last should matchPattern { case (done, of) if done == of => }
      all.last match
        case (done, _) => done

    /** What was told of the lists of each activity. */
    def listed: Map[String, ListedSizes] =
      heard.asScala.collect { case RunEvent.ListsRead(id, sizes) => id -> sizes }.toMap

    def run(of: Options = options, at: Instant = Now): Outcome =
      val files = site.files(kept)
      val told: RunEvent => Unit = event =>
        event.line.foreach(lines.add(_): Unit)
        heard.add(event): Unit
      val source = HistorySource(files, told)
      Engine(reads, source, told, () => at).run(of)

    /** The names of the files in the cache folder. */
    def cached: Vector[String] =
      options.cache.toFile.list().toVector

    /** Writes the list of names that [[Naming]] reads. */
    def naming(names: String*): Fixture =
      write(dir.resolve(Results), names): Unit
      this

    /** The report has no word of the edit history files, and neither has its data. */
    def saysNoFiles(): Unit =
      text("report.wiki") should not include "edit history"
      text("report.wiki") should not include "not read from the files"
      ReportData.read(text("report.json")).get.historyVersion shouldBe None

    /** The rows of the differences, without their header. */
    def differences: Vector[Vector[String]] =
      text("local/differences.tsv").linesIterator.drop(1).map(_.split("\t", -1).toVector).toVector

    def text(name: String): String = Files.readString(out.resolve(name), UTF_8)

    /** The editors of each activity. */
    def editors: Set[(String, String)] =
      text("local/people.tsv").linesIterator
        .filterNot(line => line.startsWith("#") || line.startsWith("activity"))
        .map(_.split("\t").toVector)
        .collect { case Vector(activity, account, _) => activity -> account }
        .toSet

    /** Who was asked of the wikis whether they edited, by the wiki. */
    def asked: Vector[(String, Vector[String])] =
      reads.calls.collect { case Call.EditedIn(wiki, names, _) => wiki -> names }

    /** The rows of retention.tsv: the activity, the group, its people and its windows. */
    def retention: Vector[Vector[String]] =
      text("retention.tsv").linesIterator
        .drop(1)
        .map(_.split("\t", -1).toVector)
        .map(row => row.head +: row.drop(5))
        .toVector

    /** The options with every group shown. */
    def showing: Options =
      val rules = write(dir.resolve("small.tsv"), Seq("rule\tvalue", "small-group\t1"))
      options.copy(rules = Some(rules))

    /** The wikis whose edits were asked of them. */
    def askedForEdits: Vector[String] =
      reads.calls.collect { case Call.Edits(wiki, _, _) => wiki }.distinct

  private def both(): HistorySite =
    HistoryLines.site(Map(Year -> WikipediasFile, Quoted -> QuotesFile))

  private val Instead = "run with --no-history to ask the wikis instead"

  private def refusedWith(fixture: Fixture, line: String): Unit =
    fixture.run() shouldBe Outcome.NoHistory(line)
    fixture.told.last shouldBe line
    Files.exists(fixture.out) shouldBe false

  "A run" should "count from the files, and say in its report where the edits come from" in {
    val fixture = Fixture(both(), Seq(Contest))
    fixture.run() shouldBe Outcome.Done
    fixture.editors shouldBe Set("contest" -> InFiles)
    fixture.askedForEdits shouldBe empty
    fixture.text("notes.txt") should include(
      "contest: contest name\n- Edits: from the edit history files of version 2026-11.\n"
    )
    fixture.text("notes.txt") should not include "Not final"
    fixture.text("report.wiki") should include(
      "* The edits come from Wikimedia’s monthly files of edit history, version 2026-11. "
    )
    fixture.text("report.wiki") should not include "not read from the files"

    fixture.run(fixture.options.copy(labels = Labels.of("uk").toOption.get)) shouldBe Outcome.Done
    fixture.text("report.wiki") should include(
      "* Редагування взято зі щомісячних файлів історії редагувань Вікімедіа, версія 2026-11. "
    )
  }

  it should "tell its stages before anything is downloaded, and leave out those it lacks" in {
    val fixture = Fixture(both(), Seq(Contest, Tagged))
    fixture.run() shouldBe Outcome.Done
    val whole = Vector(
      RunStage.Download,
      RunStage.Counting,
      RunStage.Writing
    )
    fixture.stages shouldBe whole
    fixture.begun shouldBe whole.init
    fixture.measured(RunStage.Download) shouldBe WikipediasFile.length
    // The files are read up to March 20, the 79th of the 334 days that the version has of 2026.
    val ofMarch = math.round(WikipediasFile.length * 79 / 334.0)
    fixture.events.collect { case RunEvent.PassMeasured(Vector(Wikipedia), done, of) =>
      done -> of
    }.last shouldBe (ofMarch, ofMarch)

    val before = fixture.events.size
    fixture.run() shouldBe Outcome.Done
    fixture.events.drop(before).collect { case RunEvent.Stages(all) => all } shouldBe
      Vector(whole.tail)

    val off = Fixture(both(), Seq(Contest))
    off.run(off.options.copy(history = HistoryChoice.Off)) shouldBe Outcome.Done
    off.stages shouldBe Vector(RunStage.Counting, RunStage.Writing)
    val late = Fixture(both(), Seq(Late))
    late.run() shouldBe Outcome.Done
    late.stages shouldBe Vector(RunStage.Counting, RunStage.Writing)
  }

  it should "read the list of a contest on Commons alone as it is counted" in {
    val photos = march("photos")("commons.wikimedia", "category", "Example photos")
    val fixture = Fixture(both(), Seq(Contest, photos))
    fixture.run() shouldBe Outcome.Done
    val ids = fixture.events.collect { case RunEvent.StageBegun(RunStage.Counting, inTurn) =>
      inTurn.map(_.map(_.activity))
    }
    ids shouldBe Vector(Vector(Vector("contest"), Vector("photos")))
    val passes = fixture.events.collect { case RunEvent.Passes(all) => all.flatMap(_.units) }
    passes shouldBe Vector(Vector(RunUnit.ofYear("contest")))
    // One whose edits come from the files has two turns, and tells of its lists after the first.
    def turns(of: String) = fixture.events.count(_ == YearEvents.ActivityBegun(of))
    Vector("contest", "photos").map(turns) shouldBe Vector(2, 1)
    fixture.listed.keySet shouldBe Set("contest")
    fixture.events.collect {
      case RunEvent.ActivitySteps(RunUnit("photos", _), steps)
          if steps.exists(at => at.step == ActivityStep.Lists && at.state == StepState.Doing) =>
        steps
    } should not be empty
  }

  it should "have a stage for who kept editing, with a cohort" in {
    val spring =
      dated("spring", "2026-03-10", "2026-03-20")(Wikipedia, "category", "Example articles")
        .stripSuffix("\t\t\t") + "\t\tyes\t"
    val fixture = Fixture(both(), Seq(spring))
    fixture.run(fixture.showing) shouldBe Outcome.Done
    fixture.stages.takeRight(2) shouldBe Vector(RunStage.Later, RunStage.Writing)
    fixture.begun.last shouldBe RunStage.Later
  }

  it should "ask only the wikis with --no-history, and say nothing of files" in {
    val fixture = Fixture(both(), Seq(Contest, Tagged))
    fixture.run(fixture.options.copy(history = HistoryChoice.Off)) shouldBe Outcome.Done
    fixture.requests shouldBe empty
    fixture.editors shouldBe Set("contest" -> OnWiki)
    for name <- Vector("notes.txt", "report.wiki") do
      fixture.text(name) should not include "edit history"
      fixture.text(name) should not include "files of edit"
    fixture.told.mkString should not include "history"
    fixture.text("report.wiki") should include("as the tool that finds such edits does not")
  }

  it should "ask for no file when no row needs edits" in {
    val photos = march("photos")(Commons, "category", "Example photos")
    val people = march("photos")(Wikipedia, "people-page", "Example sign-up")
    val running = dated("running", "2026-12-01", "2026-12-20")(Wikipedia, "hashtag", "#Example")
    val fixture = Fixture(both(), Seq(photos, people, running))
    fixture.run() shouldBe Outcome.Done
    fixture.requests shouldBe empty
    fixture.text("notes.txt") should not include "edit history"
  }

  it should "need the files only of the days that count in the year" in {
    def downloads(year: Int, rule: String, row: String) =
      val years = Vector(2025, 2026).map(of => PartName(November, "ukwiki", PartSpan.OfYear(of)))
      val site = HistoryLines.site(years.map(_ -> HistoryLines.packed()).toMap)
      val fixture = Fixture(site, Seq(row))
      val rules = write(fixture.dir.resolve("rules.tsv"), Seq("rule\tvalue", s"year\t$rule"))
      fixture.run(fixture.options.copy(year = year, rules = Some(rules))) shouldBe Outcome.Done
      fixture.requests.filter(_.endsWith(".bz2")).map(_.takeRight("2025.tsv.bz2".length).take(4)) ->
        fixture.text("notes.txt").contains("Not final")
    val winter =
      dated("winter", "2025-12-20", "2026-01-10")(Wikipedia, "category", "Example articles")
    downloads(2026, "end", winter) shouldBe (Vector("2025", "2026"), false)
    downloads(2025, "start", winter) shouldBe (Vector("2025", "2026"), false)
    downloads(2025, "days", winter) shouldBe (Vector("2025"), false)
    downloads(2026, "days", winter) shouldBe (Vector("2026"), false)

    val going =
      dated("going", "2025-12-20", "2026-12-20")(Wikipedia, "category", "Example articles")
    withClue("its days of 2025 are over, and the activity is not: ") {
      downloads(2025, "days", going) shouldBe (Vector("2025"), false)
      downloads(2026, "end", going) shouldBe (Vector.empty, true)
      downloads(2026, "days", going) shouldBe (Vector.empty, true)
    }
  }

  it should "count from the wiki an activity that was not over by the version's end" in {
    val fixture = Fixture(both(), Seq(Late, Contest))
    fixture.run() shouldBe Outcome.Done
    fixture.editors shouldBe Set("contest" -> InFiles, "late" -> OnWiki)
    fixture.text("notes.txt") should include(
      "late: late name\n- Edits on uk.wikipedia: not read from the edit history " +
        "files.\n"
    )
    fixture.text("report.wiki") should include(
      "* The edits of these activities were not read from the files: " +
        "“late name”."
    )
  }

  it should "read as without files when nothing was over by the version's end" in {
    val fixture = Fixture(both(), Seq(Late))
    fixture.run() shouldBe Outcome.Done
    val off = Fixture(both(), Seq(Late))
    off.run(off.options.copy(history = HistoryChoice.Off)) shouldBe Outcome.Done
    fixture.reads.calls shouldBe off.reads.calls
    for name <- Vector("notes.txt", "report.wiki", "activity-figures.tsv") do
      fixture.text(name) shouldBe off.text(name)
  }

  it should "name the wikis of an activity that has files for some" in {
    val months = PartName(November, "ukwikiquote", PartSpan.OfMonth(YearMonth.of(2026, 3)))
    val site = HistoryLines.site(Map(Year -> WikipediasFile, months -> QuotesFile))
    val onQuotes = Quoting.replace("quoting", "contest")
    val fixture = Fixture(site, Seq(Contest, onQuotes))
    fixture.run() shouldBe Outcome.Done
    fixture.editors shouldBe Set("contest" -> InFiles, "contest" -> OnWiki)
    fixture.askedForEdits shouldBe Vector(Quotes)
    fixture.text("notes.txt") should include(
      "version 2026-11.\n- Edits on uk.wikiquote: not read from the edit"
    )
    fixture.text("report.wiki") should include(
      "* Some of the edits of these activities were not read from the " +
        "files: “contest name”."
    )
  }

  it should "find the hashtag in the files, without the tool, and say so" in {
    val fixture = Fixture(both(), Seq(Tagged))
    fixture.run() shouldBe Outcome.Done
    fixture.editors shouldBe Set("week" -> InFiles)
    fixture.listed.view.mapValues(_.hashtags).toMap shouldBe Map("week" -> Vector("#ExampleWeek"))
    fixture.reads.calls.collect { case call: Call.HashtagTool => call } shouldBe empty
    val report = fixture.text("report.wiki")
    report should include("so people who did not sign up are found too")
    report should not include "as the tool that finds such edits"
    fixture.text("notes.txt") should not include "tool"
  }

  it should "tell of tagged pages that are gone, and of articles that the files lack a size of" in {
    val gone = line("page" -> "2", "summary" -> "an example #ExampleWeek")
    val unsized = line("delta" -> "", "summary" -> "an example #ExampleWeek")
    val site = HistoryLines.site(Map(Year -> HistoryLines.packed(unsized, gone)))
    val fixture = Fixture(site, Seq(Contest, Tagged.replace("week", "contest")))
    fixture.run() shouldBe Outcome.Done
    fixture.askedForEdits shouldBe Vector(Wikipedia)
    val notes = fixture.text("notes.txt")
    notes should include(
      "- Articles whose edits were not read from the edit history files, as those lack the size " +
        "of a change: 1\n"
    )
    notes should include(
      "- Articles listed, or pages with tagged edits, that do not exist, not counted: 1\n"
    )
  }

  it should "read a file once for all its activities" in {
    val other = march("other")(Wikipedia, "category", "Example articles")
    val fixture = Fixture(both(), Seq(Contest, other, Tagged, Quoting))
    fixture.run() shouldBe Outcome.Done
    fixture.editors shouldBe
      Set("contest", "other", "week", "quoting").map(activity => activity -> InFiles)
    fixture.told.filter(_.startsWith("reading ")).map(_.takeWhile(_ != ':')).sorted shouldBe
      Vector(s"reading ${Year.fileName}", s"reading ${Quoted.fileName}")
  }

  it should "count last year's cohort from the files, in the same reading of them" in {
    val early = Instant.parse("2025-10-12T12:00:00Z")
    val lines = Seq("user" -> Early, "userId" -> Early.hashCode.abs.toString)
    val edits =
      Seq("wiki" -> "ukwikiquote", "delta" -> "2000", "pageBegun" -> HistoryLines.time(Before))
    val file = HistoryLines.packed(
      HistoryLines.edit(1, early, (lines ++ edits)*),
      line("wiki" -> "ukwikiquote")
    )
    val last = dated("last", "2025-10-10", "2025-10-20")(Quotes, "category", "Example articles")
    val cohort = last.stripSuffix("\t\t") + "\tyes\t"
    val fixture = Fixture(HistoryLines.site(Map(Quoted -> file)), Seq(Quoting, cohort))
    val rules = write(fixture.dir.resolve("rules.tsv"), Seq("rule\tvalue", "small-group\t1"))
    fixture.run(fixture.options.copy(rules = Some(rules))) shouldBe Outcome.Done
    fixture.editors shouldBe Set("quoting" -> InFiles)
    fixture.askedForEdits shouldBe empty
    fixture.told.filter(_.startsWith("reading ")) should have size 1
    fixture.asked shouldBe empty
    fixture.text("notes.txt") should not include "last: last name"
  }

  it should "leave out an activity whose list fails, and count the others from the files" in {
    val fixture = Fixture(both(), Seq(Quoting, Contest), broken = Some(Quotes))
    fixture.run() shouldBe Outcome.Incomplete
    fixture.told.filter(_.startsWith("quoting: ")) shouldBe
      Vector("quoting: not counted: IOException")
    fixture.editors shouldBe Set("contest" -> InFiles)
    withClue("nothing wants its wiki's file: ")(
      fixture.told.filter(_.startsWith("reading ")) should have size 1
    )
  }

  it should "say nothing of files in the report when no activity's edits came from them" in {
    val fixture = Fixture(both(), Seq(Quoting, Late), broken = Some(Quotes))
    fixture.run() shouldBe Outcome.Incomplete
    fixture.editors shouldBe Set("late" -> OnWiki)
    fixture.saysNoFiles()
    fixture.text("notes.txt") should not include "from the edit history files of version"
  }

  it should "be refused before any wiki is asked when the files are not to be had" in {
    val fixture = Fixture(HistoryLines.site(Map(Year -> WikipediasFile)), Seq(Contest, Quoting))
    refusedWith(fixture, s"no history files of uk.wikiquote at version 2026-11: $Instead")
    fixture.reads.calls shouldBe empty
    fixture.requests.filter(_.endsWith(".bz2")) shouldBe empty
  }

  it should "be refused before any wiki is asked when a download fails" in {
    val site = HistoryLines.site(
      Map(Year -> WikipediasFile),
      Map(HistoryLines.address(Year) -> (() => HistorySite.failing(StatusCode.NotFound)))
    )
    val fixture = Fixture(site, Seq(Contest))
    refusedWith(
      fixture,
      s"2026-11.ukwiki.2026.tsv.bz2: there is no such file: run again, or $Instead"
    )
    fixture.reads.calls shouldBe empty
  }

  it should "be refused, writing nothing, when a file is damaged" in {
    val cut = WikipediasFile.dropRight(8)
    // "late" is read from the wiki alone, which may have begun meanwhile.
    for others <- Vector(Seq.empty, Seq(Late)) do
      val fixture = Fixture(HistoryLines.site(Map(Year -> cut)), Contest +: others)
      refusedWith(
        fixture,
        s"damaged dump: ${HistorySite.place(fixture.kept, Year)}: cut short or corrupt: delete " +
          s"the file from the folder of the history files and run again, or $Instead"
      )
      if others.isEmpty then fixture.askedForEdits shouldBe empty
  }

  it should "take a given version from the folder without a request" in {
    val fixture = Fixture(HistoryLines.site(Map.empty), Seq(Contest))
    HistorySite.put(fixture.kept, Year, WikipediasFile)
    fixture.run(fixture.options.copy(history = HistoryChoice.Of(November))) shouldBe Outcome.Done
    fixture.requests shouldBe empty
    fixture.editors shouldBe Set("contest" -> InFiles)
  }

  it should "write the same report from the edits an earlier run picked, not reading the files" in {
    val fixture = Fixture(both(), Seq(Contest, Tagged, Quoting))
    fixture.run() shouldBe Outcome.Done
    val names = Vector("notes.txt", "report.wiki", "activity-figures.tsv", "local/people.tsv")
    val first = names.map(fixture.text)
    val told = fixture.told.size
    fixture.run() shouldBe Outcome.Done
    names.map(fixture.text) shouldBe first
    val again = fixture.told.drop(told)
    again.filter(_.startsWith("reading ")) shouldBe empty
    // Two groups, whose passes come in the order in which their lists are read.
    again.filter(_.contains("an earlier run picked")) should contain theSameElementsAs Vector(
      Wikipedia,
      Quotes
    )
      .map(wiki => s"$wiki: the edits that an earlier run picked from the history files are used")
  }

  it should "keep nothing of the files with --no-history" in {
    val fixture = Fixture(both(), Seq(Contest))
    fixture.run(fixture.options.copy(history = HistoryChoice.Off)) shouldBe Outcome.Done
    fixture.cached.filterNot(_.endsWith(".json.gz")) shouldBe empty
    fixture.run() shouldBe Outcome.Done
    fixture.cached.filterNot(_.endsWith(".json.gz")) should have size 1
  }

  it should "not call final what was counted by a list read while the activity ran" in {
    val fixture = Fixture(both(), Seq(Contest))
    val kept = fixture.options.copy(keep = true)
    fixture.run(kept.copy(history = HistoryChoice.Off), Inside) shouldBe Outcome.Done
    fixture.run(kept) shouldBe Outcome.Done
    fixture.editors shouldBe Set("contest" -> InFiles)
    fixture.text("notes.txt") should include(
      "- Not final: it ends on 2026-03-20, and the oldest answer used for it was read on " +
        "2026-03-15T12:00:00Z."
    )
  }

  it should "name no account in what it tells and in the files to share" in {
    val fixture = Fixture(both(), Seq(Contest, Tagged, Late))
    fixture.run() shouldBe Outcome.Done
    val shared = Vector("notes.txt", "report.wiki", "activity-figures.tsv").map(fixture.text)
    for text <- shared ++ fixture.told; name <- Vector(InFiles, OnWiki) do
      text should not include name
  }

  private val Without =
    "- Named as editors and without an edit on the wiki in the activity's days, as far as the " +
      "history files show (they leave out hidden names): "
  private val Unchecked = "- Whether those named as editors edited was not checked\n"

  private def by(name: String, id: Long, at: Instant, changes: (String, String)*) =
    HistoryLines.edit(7, at, Seq("user" -> name, "userId" -> id.toString) ++ changes*)

  private def idOf(name: String): Long = name.hashCode.abs.toLong

  private def filed(lines: Array[Byte]*): HistorySite =
    HistoryLines.site(Map(Year -> HistoryLines.packed(lines*)))

  "A run with editors named" should "tell who of them made no edit in its days, and count them" in {
    val dayBefore = Instant.parse("2026-03-09T23:59:59Z")
    val site = filed(by(Early, idOf(Early), dayBefore), line("namespace" -> "3"))
    val fixture = Fixture(site, Seq(Naming)).naming(InFiles, OnWiki, Early, "ExampleUnknown")
    fixture.run() shouldBe Outcome.Done
    fixture.editors.map((_, account) => account) shouldBe
      Set(InFiles, OnWiki, Early, "ExampleUnknown")
    val notes = fixture.text("notes.txt")
    notes should include(s"${Without}2\n")
    notes should include("- Accounts the activity's wikis do not know")
    notes should not include Unchecked
    fixture.differences.map(_.take(3)) shouldBe
      Vector(Early, OnWiki).map(Vector("results", "named", _))
    fixture.differences.map(_.takeRight(3)).distinct shouldBe Vector(
      Vector(
        "no edit on uk.wikipedia in the activity's days, as far as the history files show (they " +
          "leave out hidden names)",
        "",
        ""
      )
    )
    withClue("no figure is of their edits: ")(notes should not include "- Edits")
    val shared = Vector("notes.txt", "report.wiki", "activity-figures.tsv", "totals.tsv")
    for text <- shared.map(fixture.text) ++ fixture.told; name <- Vector(Early, OnWiki) do
      text should not include name
  }

  it should "speak of the days counted where another year has the others" in {
    val row = editorsOf(
      dated("results", "2025-12-20", "2026-03-20")(Wikipedia, "accounts", Results)
    )
    val fixture = Fixture(filed(line()), Seq(row)).naming(InFiles, Early)
    val rules = write(fixture.dir.resolve("rules.tsv"), Seq("rule\tvalue", "year\tdays"))
    fixture.run(fixture.options.copy(rules = Some(rules))) shouldBe Outcome.Done
    fixture.differences.map(row => row(2) -> row(7)) shouldBe Vector(
      Early -> ("no edit on uk.wikipedia on the days counted, as far as the history files show " +
        "(they leave out hidden names)")
    )
    fixture.text("notes.txt") should include(s"${Without.replace(InDays, OnDays)}1\n")
  }

  private val InDays = "in the activity's days"
  private val OnDays = "on the days counted"

  it should "speak of the days counted in each of the notes on those named" in {
    val site = HistoryLines.site(
      Map(
        Year -> HistoryLines.packed(line(), by(Early, idOf(Early), Inside, Gone*)),
        Scanned -> HistoryLines.packed(leveled(1, OnWiki, 3, Gone*))
      )
    )
    val across = dated("results", "2025-12-20", "2026-03-20")
    val rows = Seq(
      across(Scans, "proofread", WorksPage),
      editorsOf(across(Wikipedia, "accounts", Results))
    )
    val fixture = Fixture(site, rows).naming(InFiles, OnWiki, Early)
    val rules = write(fixture.dir.resolve("rules.tsv"), Seq("rule\tvalue", "year\tdays"))
    fixture.run(fixture.options.copy(rules = Some(rules))) shouldBe Outcome.Done
    val named = fixture.text("notes.txt").linesIterator.filter(_.startsWith("- Named as")).toVector
    named should have size 4
    for note <- named do
      note should include(OnDays)
      note should not include InDays
  }

  private val OnlyDeleted =
    "- Named as editors, whose only edits on the wiki in the activity's days were deleted since, " +
      "mostly with their page: "
  private val Gone = Seq("pageDeleted" -> "true", "deletedWithPage" -> "true", "summary" -> "")

  it should "tell apart those whose only edits were deleted since" in {
    val site = filed(
      by(OnWiki, idOf(OnWiki), Inside, Gone*),
      by(InFiles, idOf(InFiles), Inside, Gone*),
      line()
    )
    val fixture = Fixture(site, Seq(Naming)).naming(InFiles, OnWiki, Early)
    fixture.run() shouldBe Outcome.Done
    fixture.editors.map((_, account) => account) shouldBe Set(InFiles, OnWiki, Early)
    fixture.text("notes.txt") should include(s"${OnlyDeleted}1\n")
    fixture.text("notes.txt") should include(s"${Without}1\n")
    fixture.text("notes.txt") should not include OnWiki
    fixture.differences.map(row => row(1) -> row(2)) shouldBe
      Vector("named" -> Early, "named" -> OnWiki)
    fixture.differences.last(7) shouldBe
      "the only edits on uk.wikipedia in the activity's days were deleted since, mostly with " +
      "their page"
  }

  it should "change no figure for a page deleted since" in {
    def figures(lines: Array[Byte]*) =
      val fixture = Fixture(filed(lines*), Seq(Contest, Naming)).naming(OnWiki)
      fixture.run() shouldBe Outcome.Done
      Vector("activity-figures.tsv", "totals.tsv", "local/people.tsv").map(fixture.text)
    figures(line(), by(OnWiki, idOf(OnWiki), Inside, Gone*)) shouldBe figures(line())
  }

  it should "alone need the deleted edits to read" in {
    val odd = by(OnWiki, idOf(OnWiki), Inside, (Gone :+ "bytes" -> "12x34")*)
    val without = Fixture(filed(line(), odd), Seq(Contest))
    without.run() shouldBe Outcome.Done
    without.editors.map((_, account) => account) shouldBe Set(InFiles)
    val named = Fixture(filed(line(), odd), Seq(Contest, Naming)).naming(InFiles)
    named.run() should matchPattern { case Outcome.NoHistory(_) => }
  }

  it should "know an account renamed since the files' version by its id" in {
    val site = filed(by("Earlier name", idOf(OnWiki), Inside))
    val fixture = Fixture(site, Seq(Naming)).naming(OnWiki)
    fixture.run() shouldBe Outcome.Done
    fixture.text("notes.txt") should not include Without
    fixture.differences shouldBe empty
  }

  it should "not take an edit on another wiki for one on the wiki that names them" in {
    val site = HistoryLines.site(
      Map(Year -> HistoryLines.packed(by(Early, idOf(Early), Inside)), Quoted -> QuotesFile)
    )
    val quoting = Quoting.replace("quoting", "results")
    val fixture = Fixture(site, Seq(Naming, quoting)).naming(InFiles)
    fixture.run() shouldBe Outcome.Done
    fixture.text("notes.txt") should include(s"${Without}1\n")
  }

  it should "say that nobody looked where no files are read, asking the wikis nothing for it" in {
    def rows(dated: String => (String, String, String) => String, wiki: String) =
      val signUp = dated("results")(wiki, "accounts", "guests.txt")
      Seq(editorsOf(dated("results")(wiki, "accounts", Results)), signUp)
    val months = PartName(November, "ukwiki", PartSpan.OfMonth(YearMonth.of(2026, 3)))
    val monthly = HistoryLines.site(Map(months -> WikipediasFile))
    val runs = Vector(
      (both(), rows(march, Wikipedia), Wikipedia, HistoryChoice.Off),
      (both(), rows(december, Wikipedia), Wikipedia, HistoryChoice.Newest),
      (monthly, rows(march, Wikipedia), Wikipedia, HistoryChoice.Newest),
      (both(), rows(march, Commons), Commons, HistoryChoice.Newest)
    )
    for (site, register, wiki, choice) <- runs do
      val fixture = Fixture(site, register).naming(InFiles, OnWiki, "ExampleUnknown")
      write(fixture.dir.resolve("guests.txt"), Seq("ExampleGuest"))
      fixture.run(fixture.options.copy(history = choice)) shouldBe Outcome.Done
      fixture.reads.calls shouldBe
        Vector(
          Call.TemporaryNames(wiki),
          Call.Accounts(
            wiki,
            Vector("ExampleFiled", "ExampleGuest", "ExampleLive", "ExampleUnknown")
          )
        )
      val notes = fixture.text("notes.txt")
      // Commons has none of the accounts here, and one that the wiki lacks is not told of twice.
      if wiki == Commons then notes should not include "was not checked"
      else notes should include(Unchecked)
      notes should not include Without
      notes should not include "- Edits"
      fixture.told.mkString("\n") should not include "asked of the wiki"
      fixture.differences shouldBe empty
  }

  it should "still tell that edits are asked of the wikis where some are" in {
    val late = editorsOf(december("results")(Wikipedia, "accounts", Results))
    val fixture = Fixture(both(), Seq(late, Late)).naming(InFiles)
    fixture.run() shouldBe Outcome.Done
    fixture.told should contain(
      "no activity was over by the end of the history files of version 2026-11: the edits are " +
        "asked of the wikis"
    )
  }

  it should "say of the wikis whose edits are counted alone where these come from" in {
    val months = PartName(November, "ukwikiquote", PartSpan.OfMonth(YearMonth.of(2026, 3)))
    val site = HistoryLines.site(Map(Year -> WikipediasFile, months -> QuotesFile))
    val fixture =
      Fixture(site, Seq(Naming, Quoting.replace("quoting", "results"))).naming(OnWiki)
    fixture.run() shouldBe Outcome.Done
    val notes = fixture.text("notes.txt")
    notes should include(s"${Without}1\n")
    notes should include("- Edits on uk.wikiquote: not read from the edit history files")
    notes should not include "- Edits: from"
    fixture.text("report.wiki") should not include "Some of the edits"
  }

  it should "say of how many nobody looked where one of the wikis has no files" in {
    val months = PartName(November, "ukwikiquote", PartSpan.OfMonth(YearMonth.of(2026, 3)))
    val site = HistoryLines.site(Map(Year -> WikipediasFile, months -> QuotesFile))
    val onQuotes = editorsOf(march("results")(Quotes, "accounts", Results))
    val fixture = Fixture(site, Seq(Naming, onQuotes)).naming(InFiles, OnWiki)
    fixture.run() shouldBe Outcome.Done
    fixture.text("notes.txt") should include(
      "- Whether those named as editors edited was not checked for some of them: 1\n"
    )
    fixture.text("notes.txt") should not include Without
  }

  it should "refuse a decision on one of them, and keep a reason" in {
    val site = filed(line())
    val fixture = Fixture(site, Seq(Naming)).naming(InFiles, OnWiki)
    fixture.run() shouldBe Outcome.Done
    def deciding(decision: String, reason: String) =
      val lines = fixture.text("local/differences.tsv").linesIterator.toVector
      val written = lines.map(line =>
        if line.contains(OnWiki) then
          (line.split("\t", -1).toVector.dropRight(2) ++ Vector(decision, reason)).mkString("\t")
        else line
      )
      val file = write(fixture.dir.resolve("decisions.tsv"), written)
      fixture.run(fixture.options.copy(decisions = Some(file)))
    deciding("leave-out", "") should matchPattern {
      case Outcome.Refused(Vector(problem))
          if problem.message == "take the name off the list instead" =>
    }
    deciding("", "asked them") shouldBe Outcome.Done
    fixture.differences.map(_.last) shouldBe Vector("asked them")
    withClue("the detail changes, and the row and its reason stay: ") {
      val file = fixture.dir.resolve("decisions.tsv")
      val gone = Fixture(filed(line(), by(OnWiki, idOf(OnWiki), Inside, Gone*)), Seq(Naming))
        .naming(InFiles, OnWiki)
      gone.run(gone.options.copy(decisions = Some(file))) shouldBe Outcome.Done
      gone.differences.map(_.takeRight(3)) shouldBe Vector(
        Vector(
          "the only edits on uk.wikipedia in the activity's days were deleted since, mostly with " +
            "their page",
          "",
          "asked them"
        )
      )
    }
    fixture.editors.map((_, account) => account) shouldBe Set(InFiles, OnWiki)
  }

  private def proofreading(value: String = WorksPage, id: String = "results"): String =
    march(id)(Scans, "proofread", value)

  /** An edit by `name` that leaves the page `page` of a work at `level`. */
  private def leveled(page: Long, name: String, level: Int, changes: (String, String)*) =
    leveledAt(Inside)(page, name, level, changes*)

  private def leveledAt(
      at: Instant
  )(page: Long, name: String, level: Int, changes: (String, String)*) =
    val on = Seq(
      "wiki" -> "ukwikisource",
      "user" -> name,
      "userId" -> idOf(name).toString,
      "namespace" -> "250",
      "title" -> s"Example.djvu/${page.toString}",
      "tags" -> s"proofreadpage-quality${level.toString}",
      "parent" -> ""
    )
    HistoryLines.edit(page, at, (on ++ changes)*)

  private val Untagged = "tags" -> ""
  private val Later = "parent" -> "7001"

  private def scans(lines: Array[Byte]*): HistorySite =
    HistoryLines.site(Map(Year -> WikipediasFile, Scanned -> HistoryLines.packed(lines*)))

  /** The cells of `metric` by activity; none without its column. */
  private def figure(fixture: Fixture, metric: String): Map[String, String] =
    val rows = fixture
      .text("activity-figures.tsv")
      .linesIterator
      .filterNot(_.startsWith("#"))
      .map(_.split("\t", -1).toVector)
      .toVector
    rows.head.indexOf(metric) match
      case -1 => Map.empty
      case at => rows.tail.map(row => row.head -> row(at)).toMap

  private val Created = "pages_created:wikisource"
  private val Validated = "pages_validated:wikisource"

  private val Outside =
    "- Named as editors and without an edit on a page of the works in the activity's days, as far " +
      "as the history files show (they leave out hidden names and may lack a page's title): "

  "A run with pages proofread" should "count them once each, those validated apart" in {
    val site = scans(
      leveled(1, InFiles, 3),
      leveled(2, InFiles, 1),
      leveled(2, OnWiki, 3, Later),
      leveled(3, InFiles, 3, "title" -> "New name.djvu/3", "titleThen" -> "Old name.djvu/3"),
      leveled(4, "ExampleStranger", 3),
      leveled(4, InFiles, 4, Later),
      leveled(5, InFiles, 3, "title" -> "Other.djvu/5")
    )
    val other = Seq(
      proofreading(id = "second"),
      Naming
        .replace("results\t", "second\t")
        .replace("results name", "second name")
    )
    val fixture = Fixture(site, Seq(proofreading(), Naming) ++ other).naming(InFiles, OnWiki)
    fixture.run() shouldBe Outcome.Done
    figure(fixture, Created) shouldBe Map("results" -> "3", "second" -> "3")
    figure(fixture, Validated) shouldBe Map("results" -> "1", "second" -> "1")
    withClue("the people of both activities are looked up on the Wikisource once: ") {
      fixture.reads.calls.count {
        case Call.Accounts(Scans, _) => true
        case _                       => false
      } shouldBe 1
    }
    withClue("a page of both is one of the year's, and the validated are no total: ") {
      fixture.text("totals.tsv") should include(s"\t$Created\tcount\t3\t")
      fixture.text("totals.tsv") should not include Validated
    }
    fixture.text("notes.txt") should include(
      "- Pages proofread: from the edit history files of version 2026-11, without pages deleted " +
        "since and hidden names.\n"
    )
    fixture.text("notes.txt") should not include Outside
    val report = fixture.text("report.wiki")
    report should include("| Pages created, Wikisource || whole affiliate || 3 ||")
    report should include("* Measures of single activities, never added up: Pages validated, Wiki")
    report should include(
      "* Activities whose editors proofread pages on Wikisource (“results name”, “second name”): "
    )
    fixture.run(fixture.options.copy(labels = Labels.of("uk").toOption.get)) shouldBe Outcome.Done
    fixture.text("report.wiki") should include(
      "* Заходи, на яких вичитували сторінки у Вікіджерелах («results name», «second name»): "
    )
  }

  it should "count any work's with *, and nothing for a page that links to none" in {
    val site = scans(leveled(1, InFiles, 3, "title" -> "Other.djvu/1"))
    val any = Fixture(site, Seq(proofreading("*"), Naming)).naming(InFiles)
    any.run() shouldBe Outcome.Done
    figure(any, Created) shouldBe Map("results" -> "1")
    any.text("notes.txt") should not include "gave nothing"
    val none = Fixture(site, Seq(proofreading("Project:Empty"), Naming)).naming(InFiles)
    none.run() shouldBe Outcome.Done
    figure(none, Created) shouldBe Map("results" -> "0")
    figure(none, Validated) shouldBe Map("results" -> "0")
    none.text("notes.txt") should include("- Line 2 of the register gave nothing: ")
  }

  it should "tell which of those named edited no page of the works, once each" in {
    val site = HistoryLines.site(
      Map(
        Year -> HistoryLines.packed(line(), by(OnWiki, idOf(OnWiki), Inside)),
        Scanned -> HistoryLines.packed(leveled(1, InFiles, 2, Untagged))
      )
    )
    val fixture = Fixture(site, Seq(proofreading(), Naming)).naming(InFiles, OnWiki, Early)
    fixture.run() shouldBe Outcome.Done
    fixture.text("notes.txt") should include(s"${Outside}2\n")
    fixture.text("notes.txt") should include(s"${Without}1\n")
    fixture.differences.map(_.take(5).mkString("|")) shouldBe Vector(
      "results|named|ExampleEarly|editors|any-edit",
      "results|named|ExampleLive|editors|works-edit"
    )
    fixture.differences.last(7) shouldBe
      "no edit of a page of the works on uk.wikisource in the activity's days, as far as the " +
      "history files show (they leave out hidden names and may lack a page's title)"
    fixture.text("notes.txt") should not include OnWiki
  }

  it should "tell apart those whose only pages of the works were deleted since" in {
    val site = HistoryLines.site(
      Map(
        Year -> HistoryLines.packed(
          line(),
          by(OnWiki, idOf(OnWiki), Inside),
          by(Early, idOf(Early), Inside, Gone*)
        ),
        Scanned -> HistoryLines.packed(
          leveled(1, OnWiki, 3, Gone*),
          leveled(2, InFiles, 3),
          leveled(3, InFiles, 3, Gone*)
        )
      )
    )
    val fixture = Fixture(site, Seq(proofreading(), Naming)).naming(InFiles, OnWiki, Early)
    fixture.run() shouldBe Outcome.Done
    withClue("a page deleted since is not counted: ") {
      figure(fixture, Created) shouldBe Map("results" -> "1")
    }
    fixture.text("notes.txt") should include(s"${Outside}1\n")
    fixture.text("notes.txt") should include(s"${OnlyDeleted}1\n")
    fixture.text("notes.txt") should include(
      "- Named as editors, whose only edits on pages of the works in the activity's days were " +
        "deleted since, mostly with their page: 1\n"
    )
    fixture.differences.map(row => Vector(row(2), row(4), row(7))) shouldBe Vector(
      Vector(
        Early,
        "any-edit",
        "the only edits on uk.wikipedia in the activity's days were deleted since, mostly with " +
          "their page"
      ),
      Vector(
        OnWiki,
        "works-edit",
        "the only edits of a page of the works on uk.wikisource in the activity's days were " +
          "deleted since, mostly with their page"
      )
    )
  }

  private val NoLevel =
    "- Pages saved as validated with no level known before, by their first edit or after edits " +
      "that tell none, not counted as validated: "

  it should "tell what it could not be sure of, and the pages of those who only signed up" in {
    val site = scans(
      leveled(1, InFiles, 0, Untagged),
      leveled(1, InFiles, 3, Later),
      leveled(2, InFiles, 4, Later),
      leveled(3, Early, 3),
      leveled(4, Early, 3),
      leveled(4, Early, 4, Later),
      leveled(5, InFiles, 3),
      leveled(5, Early, 4, Later),
      leveled(6, InFiles, 4)
    )
    val signUp = march("results")(Wikipedia, "accounts", "guests.txt")
    val fixture = Fixture(site, Seq(proofreading(), Naming, signUp)).naming(InFiles)
    write(fixture.dir.resolve("guests.txt"), Seq(Early))
    fixture.run() shouldBe Outcome.Done
    figure(fixture, Created) shouldBe Map("results" -> "2")
    figure(fixture, Validated) shouldBe Map("results" -> "0")
    val notes = fixture.text("notes.txt")
    notes should include(
      "tell no level, so that they may have been proofread before the activity: 1\n"
    )
    notes should include(s"${NoLevel}2\n")
    notes should include(
      "- Pages raised only by people who signed up and are no editors by another row, not counted: " +
        "2 proofread, 2 validated\n"
    )
  }

  private val Left = "- Pages that editors left at \"problematic\", not counted as proofread: "

  it should "tell how many pages its editors left at problematic, each once" in {
    val site = scans(
      leveled(1, InFiles, 2),
      leveled(2, InFiles, 2),
      leveled(2, OnWiki, 1, Later),
      leveled(2, OnWiki, 2, Later),
      leveled(3, InFiles, 2),
      leveled(3, OnWiki, 3, Later),
      leveled(4, InFiles, 2),
      leveled(4, "ExampleStranger", 3, Later),
      leveled(5, InFiles, 3),
      leveled(5, OnWiki, 2, Later),
      leveled(6, "ExampleStranger", 3),
      leveled(6, InFiles, 4, Later),
      leveled(6, OnWiki, 2, Later),
      leveled(7, Robot, 2),
      leveled(8, Early, 2),
      leveled(9, InFiles, 2, "title" -> "Other.djvu/9")
    )
    val signUp = march("results")(Wikipedia, "accounts", "guests.txt")
    def notes(rows: String*) =
      val fixture = Fixture(site, rows :+ Naming :+ signUp).naming(InFiles, OnWiki, Robot)
      write(fixture.dir.resolve("guests.txt"), Seq(Early))
      fixture.run() shouldBe Outcome.Done
      figure(fixture, Created).getOrElse("results", "") -> fixture.text("notes.txt")
    val (created, told) = notes(proofreading())
    created shouldBe "2"
    told should include(s"${Left}2\n")
    withClue("no page of these works was left there: ") {
      notes(proofreading("Project:Empty")).toString should not include "problematic"
    }
  }

  it should "tell those left at problematic by the end of the days counted in the year" in {
    def on(day: String) = "time" -> HistoryLines.time(Instant.parse(s"${day}T12:00:00Z"))
    val rows = Seq(
      dated("results", "2025-12-20", "2026-01-10")(Scans, "proofread", WorksPage),
      editorsOf(dated("results", "2025-12-20", "2026-01-10")(Wikipedia, "accounts", Results))
    )
    def told(year: Int) =
      val site = HistoryLines.site(
        Map(
          Year -> WikipediasFile,
          PartName(November, "ukwiki", PartSpan.OfYear(2025)) -> HistoryLines.packed(),
          Scanned -> HistoryLines.packed(
            leveled(1, InFiles, 2, on("2025-12-25")),
            leveled(2, InFiles, 2, on("2025-12-26")),
            leveled(1, InFiles, 3, on("2026-01-03"), Later),
            leveled(3, InFiles, 2, on("2026-01-04")),
            leveled(2, InFiles, 2, on("2026-01-05"), Later)
          )
        )
      )
      val fixture = Fixture(site, rows).naming(InFiles)
      val rules = write(fixture.dir.resolve("rules.tsv"), Seq("rule\tvalue", "year\tdays"))
      fixture.run(fixture.options.copy(year = year, rules = Some(rules))) shouldBe Outcome.Done
      val left = fixture.text("notes.txt").linesIterator.filter(_.startsWith(Left)).toVector
      figure(fixture, Created) -> left.map(_.stripPrefix(Left))
    told(2025) shouldBe (Map("results" -> "0") -> Vector("2"))
    told(2026) shouldBe (Map("results" -> "1") -> Vector("1"))
  }

  it should "not tell a page as left out that another editor validated" in {
    val site = scans(
      leveled(1, InFiles, 0, Untagged),
      leveled(1, InFiles, 4, Later),
      leveled(1, InFiles, 1, Later),
      leveled(1, OnWiki, 4, Later)
    )
    val fixture = Fixture(site, Seq(proofreading(), Naming)).naming(InFiles, OnWiki)
    fixture.run() shouldBe Outcome.Done
    figure(fixture, Validated) shouldBe Map("results" -> "1")
    fixture.text("notes.txt") should not include NoLevel
  }

  it should "take nothing of a bot of the Wikisource, nor of an edit by nobody known" in {
    val hidden = Seq("userId" -> "", "user" -> "", "hidden" -> "user")
    val site = scans(leveled(1, Robot, 3), leveled(2, InFiles, 3, hidden*), leveled(3, InFiles, 3))
    val fixture = Fixture(site, Seq(proofreading(), Naming)).naming(InFiles, Robot)
    fixture.run() shouldBe Outcome.Done
    figure(fixture, Created) shouldBe Map("results" -> "1")
    fixture.text("notes.txt") should include(s"${Robots}1. ${ByRobots}1\n")
    fixture.text("notes.txt") should not include Outside
    fixture.text("notes.txt") should not include Robot
    fixture.differences.map(row => row(2) -> row(4)) shouldBe Vector(Robot -> "any-edit")
    fixture.differences.mkString should include("; a bot on uk.wikisource, so its pages there")
  }

  private val Robots = "- Editors who are bots on the Wikisource: "
  private val ByRobots = "Pages that only they proofread or validated, not counted: "

  it should "tell an editor who is a bot on the Wikisource alone as that, with or without pages" in {
    val pages = Vector(
      leveled(1, InFiles, 3),
      leveled(1, Robot, 4, Later),
      leveled(2, Robot, 3),
      leveled(2, Robot, 4, Later),
      leveled(3, Robot, 3),
      leveled(3, InFiles, 1, Later),
      leveled(3, InFiles, 3, Later)
    )
    for (lines, left) <- Vector(pages -> 2, pages.take(1) -> 0) do
      val site = HistoryLines.site(
        Map(
          Year -> HistoryLines.packed(line(), by(Robot, idOf(Robot), Inside)),
          Scanned -> HistoryLines.packed(lines*)
        )
      )
      val fixture = Fixture(site, Seq(proofreading(), Naming)).naming(InFiles, Robot)
      fixture.run() shouldBe Outcome.Done
      fixture.editors.map((_, account) => account) shouldBe Set(InFiles, Robot)
      figure(fixture, Validated) shouldBe Map("results" -> "0")
      fixture.text("notes.txt") should include(s"${Robots}1. $ByRobots${left.toString}\n")
      fixture.text("notes.txt") should not include Outside
      fixture.differences.map(_.take(5).mkString("|")) shouldBe Vector(
        s"results|named|$Robot|editors|works-bot"
      )
  }

  it should "join the works of two rows, any work beside those of a page too" in {
    val site = scans(
      leveled(1, InFiles, 3),
      leveled(2, InFiles, 3, "title" -> "Other.djvu/2"),
      leveled(3, InFiles, 3, "title" -> "Third.djvu/3")
    )
    for (second, pages) <- Vector(MoreWorks -> "2", "*" -> "3") do
      val rows = Seq(proofreading(), proofreading(second), Naming)
      val fixture = Fixture(site, rows).naming(InFiles)
      fixture.run() shouldBe Outcome.Done
      figure(fixture, Created) shouldBe Map("results" -> pages)
  }

  it should "leave the pages empty where one of two Wikisources has no files" in {
    val monthly = PartName(November, "enwikisource", PartSpan.OfMonth(YearMonth.of(2026, 3)))
    val site = HistoryLines.site(
      Map(
        Year -> WikipediasFile,
        Scanned -> HistoryLines.packed(leveled(1, InFiles, 3)),
        monthly -> WikipediasFile
      )
    )
    val other = march("results")("en.wikisource", "proofread", "*")
    val fixture = Fixture(site, Seq(proofreading(), other, Naming)).naming(InFiles, OnWiki)
    fixture.run() shouldBe Outcome.Done
    figure(fixture, Created) shouldBe Map("results" -> "")
    figure(fixture, Validated) shouldBe Map("results" -> "")
    fixture.text("notes.txt") should include(
      NotCountedNote
    )
    fixture.text("notes.txt") should not include Outside
    withClue("the year has the pages of the other, and says that they are not all: ") {
      val total = fixture
        .text("totals.tsv")
        .linesIterator
        .filterNot(_.startsWith("#"))
        .map(_.split("\t", -1).toVector)
        .toVector
      val ofYear = total.find(_.take(3) == Vector("", Created, "count")).get
      ofYear(3) shouldBe "1"
      ofYear(total.head.indexOf("incomplete")) shouldBe "yes"
    }
    fixture.told.mkString("\n") should include(
      s"en.wikisource: its history files are split by month, so $NotCounted"
    )
  }

  it should "say that a wiki has no proofreading, and mark the pages as not known" in {
    val site = scans(leveled(1, InFiles, 3))
    // The made-up wiki answers so for a page that it was not given.
    val without = proofreading("Project:Without the extension")
    // Alone, and beside a row whose pages are counted: the year has those, and says that some lack.
    val runs = Vector((Seq(without), 2, "not known"), (Seq(proofreading(), without), 3, "1"))
    for (rows, line, ofYear) <- runs do
      val fixture = Fixture(site, rows :+ Naming).naming(InFiles, OnWiki)
      fixture.run() shouldBe Outcome.Done
      figure(fixture, Created) shouldBe Map("results" -> "")
      figure(fixture, Validated) shouldBe Map("results" -> "")
      val notes = fixture.text("notes.txt")
      notes should include(
        s"- Line ${line.toString} of the register: $Scans has no proofreading (the extension " +
          "ProofreadPage is not installed there), so the pages proofread are not known\n"
      )
      notes should not include "gave nothing"
      notes should not include NotCountedNote
      notes should not include Outside
      notes should not include "- Pages proofread: from the edit history files"
      ReportData.read(fixture.text("report.json")).get.completeness shouldBe Completeness.Gaps
      fixture.text("report.wiki") should include(
        s"| Pages created, Wikisource || whole affiliate || $ofYear || count || – || incomplete"
      )
  }

  /** A run for 2021 of a contest on the Wikisource from `start` to `end`. */
  private def in2021(start: String, end: String)(lines: Array[Byte]*): Fixture =
    val contest = dated("results", start, end)(Scans, _, _)
    val rows = Seq(contest("proofread", WorksPage), editorsOf(contest("accounts", Results)))
    val site = HistoryLines.site(Map(Scanned -> HistoryLines.packed(lines*)))
    val fixture = Fixture(site, rows).naming(InFiles, OnWiki)
    fixture.run(fixture.options.copy(year = 2021)) shouldBe Outcome.Done
    fixture

  private val BeforeLevels =
    "- Pages proofread are not known: the activity began before 3 December 2021, and the edits " +
      "of Wikisource tell the levels of pages only since 2 December 2021\n"

  it should "not know the pages of a contest from before the edits told levels" in {
    val fixture = in2021("2021-11-10", "2021-11-20")(
      leveledAt(in("2021-11-15"))(1, InFiles, 3, Untagged)
    )
    figure(fixture, Created) shouldBe Map("results" -> "")
    figure(fixture, Validated) shouldBe Map("results" -> "")
    val notes = fixture.text("notes.txt")
    notes should include(BeforeLevels)
    notes should not include NotCountedNote
    notes should not include "- Pages proofread: from the edit history files"
    withClue("who edited pages of the works is known without levels: ") {
      notes should include(s"${Outside}1\n")
    }
    ReportData.read(fixture.text("report.json")).get.completeness shouldBe Completeness.Gaps
    fixture.text("report.wiki") should include(
      "| Pages created, Wikisource || whole affiliate || not known || count || – || incomplete"
    )
  }

  it should "not know the pages of a contest that the first levels fell into" in {
    for start <- Vector("2021-11-25", "2021-12-02") do
      val fixture = in2021(start, "2021-12-10")(
        leveledAt(in("2021-12-05"))(1, InFiles, 3)
      )
      withClue(s"$start: ") {
        figure(fixture, Created) shouldBe Map("results" -> "")
        fixture.text("notes.txt") should include(BeforeLevels)
        fixture.text("report.wiki") should include(
          "| Pages created, Wikisource || whole affiliate || 1 || count || – || incomplete"
        )
        withClue("the year's page came from the files: ") {
          ReportData.read(fixture.text("report.json")).get.historyVersion shouldBe Some("2026-11")
        }
      }
  }

  it should "count the pages of a contest from the first whole day with levels" in {
    val fixture = in2021("2021-12-03", "2021-12-10")(
      leveledAt(in("2021-12-05"))(1, InFiles, 3)
    )
    figure(fixture, Created) shouldBe Map("results" -> "1")
    fixture.text("notes.txt") should not include BeforeLevels
  }

  it should "count those of editors named without a wiki, asking the Wikisource of no newness" in {
    val site = scans(leveled(1, InFiles, 3))
    val anywhere = editorsOf(march("results")("", "accounts", Results))
    val fixture = Fixture(site, Seq(proofreading(), anywhere)).naming(InFiles, OnWiki)
    fixture.run() shouldBe Outcome.Done
    figure(fixture, Created) shouldBe Map("results" -> "1")
    fixture.text("notes.txt") should include(s"${Outside}1\n")
    fixture.text("notes.txt") should not include "Accounts the activity's wikis do not know"
  }

  it should "name nobody in the data: no editor, named, decided on or without an edit" in {
    val site = HistoryLines.site(Map(Year -> WikipediasFile, Quoted -> QuotesFile))
    val fixture =
      Fixture(site, Seq(Contest, Naming, Quoting), broken = Some(Quotes)).naming(InFiles, Early)
    val decisions = write(
      fixture.dir.resolve("decided.tsv"),
      Seq(
        "activity\trule\taccount\tdecision\treason",
        s"contest\tnew\t$InFiles\tcount\tExampleReason"
      )
    )
    fixture.run(fixture.options.copy(decisions = Some(decisions))) shouldBe Outcome.Incomplete
    fixture.differences.map(_.lift(2)) should contain(Some(Early))
    val text = fixture.text("report.json")
    val data = ReportData.read(text).get
    data.historyVersion shouldBe Some("2026-11")
    data.notCounted.map(_.id) shouldBe Vector("quoting")
    data.activities.flatMap(_.notes) should contain("Decisions applied: 1")
    data.activities.last.notes.mkString should include("Named as editors and without an edit")
    text should not include regex("Example(Filed|Live|Early|Founder|Reason)")
  }

  private val NotCounted = "pages proofread are not counted"
  private val NotCountedNote =
    "- Pages proofread were not counted: only the edit history files tell of them, and they were " +
      "not read for this activity\n"

  it should "leave the pages empty without files, and ask nothing for them" in {
    val monthly = PartName(November, "ukwikisource", PartSpan.OfMonth(YearMonth.of(2026, 3)))
    val split = HistoryLines.site(Map(Year -> WikipediasFile, monthly -> WikipediasFile))
    val whole = scans(leveled(1, InFiles, 3))
    def rows(dated: String => (String, String, String) => String) =
      Seq(
        dated("results")(Scans, "proofread", WorksPage),
        editorsOf(dated("results")(Wikipedia, "accounts", Results))
      )
    val runs = Vector(
      (whole, rows(march), HistoryChoice.Off, ""),
      (whole, rows(december), HistoryChoice.Newest, s"version 2026-11: $NotCounted"),
      (
        split,
        rows(march),
        HistoryChoice.Newest,
        s"$Scans: its history files are split by month, so $NotCounted"
      )
    )
    for (site, register, choice, said) <- runs do
      def run(rows: Seq[String]) =
        val fixture = Fixture(site, rows).naming(InFiles)
        fixture.run(fixture.options.copy(history = choice)) shouldBe Outcome.Done
        fixture
      val fixture = run(register)
      fixture.reads.calls shouldBe run(register.tail).reads.calls
      figure(fixture, Created) shouldBe Map("results" -> "")
      figure(fixture, Validated) shouldBe Map("results" -> "")
      fixture.text("notes.txt") should include(
        NotCountedNote
      )
      val data = ReportData.read(fixture.text("report.json")).get
      data.completeness shouldBe Completeness.Gaps
      // The choice, also where no activity could use the files.
      data.historyAllowed shouldBe choice != HistoryChoice.Off
      fixture.text("notes.txt") should not include Outside
      fixture.text("report.wiki") should include(
        "* “incomplete” also stands beside numbers of pages created on Wikisource that leave out " +
          "pages proofread. "
      )
      fixture.text("report.wiki") should include(
        "| Pages created, Wikisource || whole affiliate || not known || count || – || incomplete"
      )
      fixture.told.mkString("\n") should include(said)
  }

  /** An activity of 2025 whose windows begin on 1 May, 1 July and 1 October and on 1 April 2026. */
  private def cohort(id: String, wiki: String = Wikipedia): String =
    dated(id, "2025-03-10", "2025-04-01")(wiki, "category", "Example articles")
      .stripSuffix("\t\t") + "\tyes\t"

  private val Old = PartName(November, "ukwiki", PartSpan.OfYear(2025))
  private def in(day: String) = Instant.parse(s"${day}T12:00:00Z")
  private def edited(by: String, day: String, changes: (String, String)*) =
    val edit = Seq("delta" -> "2000", "pageBegun" -> HistoryLines.time(Before))
    HistoryLines.edit(
      1,
      in(day),
      (Seq("user" -> by, "userId" -> idOf(by).toString) ++ edit ++ changes)*
    )

  /** Two editors, of whom one edits after 1 month and, by another name then, after 12. */
  private def years() = HistoryLines.site(
    Map(
      Old -> HistoryLines.packed(
        edited(InFiles, "2025-03-15"),
        edited(Early, "2025-03-16"),
        edited(InFiles, "2025-05-10"),
        edited(Early, "2025-05-10", "pageDeleted" -> "true", "deletedWithPage" -> "true")
      ),
      Year -> HistoryLines.packed(edited(InFiles, "2026-04-10", "user" -> "Another name"))
    )
  )

  private val In2025 = (options: Options) => options.copy(year = 2025)

  "A run with cohorts" should "tell who edited later from the files, those of the next year too" in {
    val fixture = Fixture(years(), Seq(cohort("spring"), Quoting))
    fixture.run(In2025(fixture.showing)) shouldBe Outcome.Done
    fixture.retention(1) shouldBe
      Vector("spring", "returning_editors", "2", "1", "0", "0", "1")
    fixture.told.filter(_.startsWith("reading ")) should have size 2
    // Of the other wiki there are no files in this run, as nothing of 2025 is read from them.
    fixture.asked.map((wiki, _) => wiki).distinct shouldBe Vector(Quotes)
    fixture.asked.map((_, names) => names) shouldBe
      Vector(Vector(Early), Vector(Early, InFiles), Vector(Early, InFiles), Vector(Early))
    fixture.text("notes.txt") should include(
      "- spring: who edited on uk.wikipedia after 1, 3, 6, 12 months: from the edit history files " +
        "of version 2026-11\n"
    )
  }

  it should "find by another wiki who did not edit on the activity's own" in {
    val fixture = Fixture(
      years(),
      Seq(cohort("spring"), Quoting),
      activity = Map((Quotes, Early) -> Vector(in("2025-05-12")))
    )
    fixture.run(In2025(fixture.showing)) shouldBe Outcome.Done
    fixture.retention(1) shouldBe
      Vector("spring", "returning_editors", "2", "2", "0", "0", "1")
  }

  it should "need the next year's file for a cohort only" in {
    def requested(row: String) =
      val fixture = Fixture(years(), Seq(row))
      fixture.run(In2025(fixture.showing)) shouldBe Outcome.Done
      (fixture.requests.filter(_.endsWith(".bz2")).map(_.split('/').last), fixture.asked)
    requested(cohort("spring").replace("\tyes\t", "\t\t")) shouldBe
      (Vector(Old.fileName), Vector.empty)
    requested(cohort("spring")) shouldBe (Vector(Old.fileName, Year.fileName), Vector.empty)
  }

  it should "ask the wiki about a window that the files do not cover to its end" in {
    val late = dated("late", "2026-10-01", "2026-10-10")(Wikipedia, "category", "Example articles")
      .stripSuffix("\t\t") + "\tyes\t"
    val site = HistoryLines.site(
      Map(Year -> HistoryLines.packed(edited(InFiles, "2026-10-05"), edited(InFiles, "2026-11-15")))
    )
    val fixture = Fixture(site, Seq(late))
    fixture.run(fixture.showing, Instant.parse("2026-12-20T12:00:00Z")) shouldBe Outcome.Done
    fixture.asked shouldBe Vector(Wikipedia -> Vector(InFiles))
    fixture.retention(1).slice(2, 4) shouldBe Vector("1", "0")
    fixture.text("notes.txt") should not include "who edited on"
  }

  it should "ask the wikis alone with --no-history" in {
    val fixture = Fixture(both(), Seq(Contest.stripSuffix("\t\t") + "\tyes\t"))
    fixture.run(fixture.showing.copy(history = HistoryChoice.Off)) shouldBe Outcome.Done
    fixture.requests shouldBe empty
    fixture.asked shouldBe Vector.fill(3)(Wikipedia -> Vector(OnWiki))
    fixture.text("notes.txt") should not include "who edited on"
  }

  it should "give the same from what an earlier run picked, two cohorts at once too" in {
    val other = cohort("other").replace("2025-04-01", "2025-04-10")
    val fixture = Fixture(years(), Seq(cohort("spring"), other))
    fixture.run(In2025(fixture.showing)) shouldBe Outcome.Done
    fixture.retention(1) shouldBe Vector("spring", "returning_editors", "2", "1", "0", "0", "1")
    // Its window after 1 month begins on 10 May.
    fixture.retention(3) shouldBe Vector("other", "returning_editors", "2", "1", "0", "0", "1")
    val (first, told) = (fixture.retention, fixture.told.size)
    fixture.run(In2025(fixture.showing)) shouldBe Outcome.Done
    fixture.retention shouldBe first
    fixture.told.drop(told).filter(_.startsWith("reading ")) shouldBe empty
  }

  private val Asking = "asking about later edits"
  private def onQuotes(by: String, day: String) = edited(by, day, "wiki" -> "ukwikiquote")

  it should "take the register's other wikis from the files that it reads, and ask nobody" in {
    val site = HistoryLines.site(
      Map(
        Old -> HistoryLines.packed(
          edited(InFiles, "2025-03-15"),
          edited(Early, "2025-03-16"),
          edited(InFiles, "2025-05-10"),
          edited(InFiles, "2025-07-10"),
          edited(Early, "2025-07-10")
        ),
        Year -> HistoryLines.packed(edited(InFiles, "2026-04-10")),
        Quoted -> HistoryLines.packed(
          onQuotes(InFiles, "2025-03-15"),
          onQuotes(Early, "2025-05-12")
        )
      )
    )
    val quoting = cohort("quoting", Quotes).replace("\tyes\t", "\t\t")
    val fixture = Fixture(site, Seq(cohort("spring"), quoting))
    fixture.run(In2025(fixture.showing)) shouldBe Outcome.Done
    fixture.retention(1) shouldBe
      Vector("spring", "returning_editors", "2", "2", "2", "0", "1")
    fixture.asked shouldBe empty
    fixture.told.mkString("\n") should not include Asking
    // After 3 months both edited on the activity's own wiki, so the other was not looked at.
    fixture.text("notes.txt") should include(
      "- spring: who edited on uk.wikipedia after 1, 3, 6, 12 months: from the edit history files " +
        "of version 2026-11\n" +
        "- spring: who edited on uk.wikiquote after 1, 6, 12 months: from the edit history files " +
        "of version 2026-11\n"
    )
  }

  it should "say nothing of files for a group too small to be followed" in {
    val fixture = Fixture(years(), Seq(cohort("spring")))
    fixture.run(In2025(fixture.options)) shouldBe Outcome.Done
    fixture.retention(1).drop(3).toSet shouldBe Set("")
    fixture.text("notes.txt") should not include "who edited on"
    fixture.told.mkString("\n") should not include Asking
  }

  it should "need no files of a wiki whose edits it reads from the wiki" in {
    val late = december("late")(Quotes, "category", "Example articles")
    val signUp = dated("spring", "2025-03-10", "2025-04-01")(Quotes, "people-page", "Sign-up")
    val site = HistoryLines.site(
      Map(
        Old -> HistoryLines.packed(edited(InFiles, "2025-03-15")),
        Year -> HistoryLines.packed(),
        Quoted -> QuotesFile
      )
    )
    val fixture = Fixture(site, Seq(cohort("spring"), signUp, late))
    fixture.run(fixture.showing) shouldBe Outcome.Done
    fixture.requests.filter(_.contains("ukwikiquote")) shouldBe empty
    fixture.asked.map((wiki, _) => wiki).distinct shouldBe Vector(Quotes)
    fixture.told.filter(_.contains(Asking)) should have size 1
  }

  it should "ask the wiki about a window whose file a version no longer has" in {
    val fixture = Fixture(
      HistoryLines.site(Map.empty),
      Seq(cohort("spring")),
      activity = Map((Wikipedia, Early) -> Vector(in("2026-04-10")))
    )
    val old = HistoryLines.packed(
      edited(InFiles, "2025-03-15"),
      edited(Early, "2025-03-16"),
      edited(InFiles, "2025-05-10")
    )
    HistorySite.put(fixture.kept, Old, old)
    val chosen = In2025(fixture.showing).copy(history = HistoryChoice.Of(November))
    fixture.run(chosen) shouldBe Outcome.Done
    fixture.retention(1) shouldBe
      Vector("spring", "returning_editors", "2", "1", "0", "0", "1")
    fixture.asked shouldBe Vector(Wikipedia -> Vector(Early, InFiles))
    fixture.told should contain(
      "uk.wikipedia: version 2026-11 has no file for some of the days after an activity, so the " +
        "wiki is asked who edited then"
    )
    fixture.text("notes.txt") should include("who edited on uk.wikipedia after 1, 3, 6 months: ")
  }

  it should "still be refused when a window's file is listed and cannot be downloaded" in {
    val site = HistoryLines.site(
      Map(Old -> HistoryLines.packed(edited(InFiles, "2025-03-15")), Year -> WikipediasFile),
      Map(HistoryLines.address(Year) -> (() => HistorySite.failing(StatusCode.NotFound)))
    )
    val fixture = Fixture(site, Seq(cohort("spring")))
    fixture.run(In2025(fixture.showing)) shouldBe Outcome.NoHistory(
      s"2026-11.ukwiki.2026.tsv.bz2: there is no such file: run again, or $Instead"
    )
  }

  it should "not take last year's files for the source of this year's edits" in {
    val late = december("late")(Quotes, "category", "Example articles")
    val fixture = Fixture(years(), Seq(cohort("spring"), late))
    fixture.run(fixture.showing) shouldBe Outcome.Done
    fixture.saysNoFiles()
    fixture.text("notes.txt") should include("- spring: who edited on uk.wikipedia after ")
  }

  it should "name the files that only pages proofread come from" in {
    val site = HistoryLines.site(Map(Scanned -> HistoryLines.packed()))
    val rows = Seq(
      march("results")(Scans, "proofread", WorksPage),
      editorsOf(march("results")(Scans, "accounts", Results))
    )
    val fixture = Fixture(site, rows).naming(InFiles)
    fixture.run() shouldBe Outcome.Done
    ReportData.read(fixture.text("report.json")).get.historyVersion shouldBe Some("2026-11")
    fixture.text("report.wiki") should include("files of edit history, version 2026-11.")
  }
