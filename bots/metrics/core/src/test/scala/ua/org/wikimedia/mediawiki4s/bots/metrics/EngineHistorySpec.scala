package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, YearMonth}
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.model.StatusCode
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

  private val Year = PartName(November, "ukwiki", PartSpan.OfYear(2026))
  private val Quoted = PartName(November, "ukwikiquote", PartSpan.AllTime)

  private def line(changes: (String, String)*) =
    val user = Seq("user" -> InFiles, "userId" -> InFiles.hashCode.abs.toString)
    val edit = Seq("delta" -> "2000", "pageBegun" -> HistoryLines.time(Before))
    HistoryLines.edit(1, Inside, (user ++ edit ++ changes)*)

  private val WikipediasFile =
    HistoryLines.packed(line("summary" -> "an example #ExampleWeek"))
  private val QuotesFile = HistoryLines.packed(line("wiki" -> "ukwikiquote"))

  private def wikis(broken: Option[String]): FakeReads =
    val wikis = Vector(Wikipedia, Quotes)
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
        name <- Vector(InFiles, OnWiki)
      yield (wiki, name) -> Example.account(name, Some(Before))).toMap,
      broken = broken
    )

  private final class Fixture(
      site: HistorySite,
      register: Seq[String],
      broken: Option[String] = None
  ):
    val dir: Path = folder()
    val out: Path = dir.resolve("report")
    val kept: Path = Files.createDirectory(dir.resolve("history"))
    val reads: FakeReads = wikis(broken)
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
      HistoryChoice.Newest
    )

    def run(of: Options = options, at: Instant = Now): Outcome =
      val store = HistoryStore(kept)
      val source = HistorySource(HistoryFiles(site.http, store), store, lines.add(_): Unit)
      Engine(reads, source, lines.add(_): Unit, () => at).run(of)

    def text(name: String): String = Files.readString(out.resolve(name), UTF_8)

    /** The editors of each activity. */
    def editors: Set[(String, String)] =
      text("local/people.tsv").linesIterator
        .filterNot(line => line.startsWith("#") || line.startsWith("activity"))
        .map(_.split("\t").toVector)
        .collect { case Vector(activity, account, _) => activity -> account }
        .toSet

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
    fixture.text("report.wiki") should not include "not from the files"

    fixture.run(fixture.options.copy(labels = Labels.of("uk").toOption.get)) shouldBe Outcome.Done
    fixture.text("report.wiki") should include(
      "* Редагування взято зі щомісячних файлів історії редагувань Вікімедіа, версія 2026-11. "
    )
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

  it should "count from the wiki an activity that was not over by the version's end" in {
    val fixture = Fixture(both(), Seq(Late, Contest))
    fixture.run() shouldBe Outcome.Done
    fixture.editors shouldBe Set("contest" -> InFiles, "late" -> OnWiki)
    fixture.text("notes.txt") should include(
      "late: late name\n- Edits on uk.wikipedia: read from the wiki, not from the edit history " +
        "files.\n"
    )
    fixture.text("report.wiki") should include(
      "* The edits of these activities were read from the wikis themselves, not from the files: " +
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
      "version 2026-11.\n- Edits on uk.wikiquote: read from the wiki, not from"
    )
    fixture.text("report.wiki") should include(
      "* Some of the edits of these activities were read from the wikis themselves, not from the " +
        "files: “contest name”."
    )
  }

  it should "find the hashtag in the files, without the tool, and say so" in {
    val fixture = Fixture(both(), Seq(Tagged))
    fixture.run() shouldBe Outcome.Done
    fixture.editors shouldBe Set("week" -> InFiles)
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
      "- Articles whose edits were read from the wiki, as the edit history files lack the size " +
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
    fixture.told.filter(_.startsWith("reading ")).map(_.takeWhile(_ != ':')) shouldBe
      Vector(s"reading ${Year.fileName}", s"reading ${Quoted.fileName}")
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

  it should "say which files it had when no activity that needs them could be counted" in {
    val fixture = Fixture(both(), Seq(Quoting, Late), broken = Some(Quotes))
    fixture.run() shouldBe Outcome.Incomplete
    fixture.editors shouldBe Set("late" -> OnWiki)
    val lines = fixture.text("report.wiki").linesIterator.toVector
    val which = lines.indexWhere(_.contains("monthly files of edit history, version 2026-11."))
    which should be >= 0
    lines(which + 1) should endWith("not from the files: “late name”.")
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
    val fixture = Fixture(HistoryLines.site(Map(Year -> cut)), Seq(Contest, Late))
    refusedWith(
      fixture,
      "damaged dump: 2026-11.ukwiki.2026.tsv.bz2: cut short or corrupt: delete the file from the " +
        s"folder of the history files and run again, or $Instead"
    )
    fixture.askedForEdits shouldBe empty
  }

  it should "take a given version from the folder without a request" in {
    val fixture = Fixture(HistoryLines.site(Map.empty), Seq(Contest))
    Files.write(fixture.kept.resolve(Year.fileName), WikipediasFile)
    fixture.run(fixture.options.copy(history = HistoryChoice.Of(November))) shouldBe Outcome.Done
    fixture.requests shouldBe empty
    fixture.editors shouldBe Set("contest" -> InFiles)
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
