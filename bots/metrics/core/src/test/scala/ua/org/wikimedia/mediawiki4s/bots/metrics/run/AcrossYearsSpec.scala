package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{
  CategoryRead,
  Edit,
  FileFacts,
  HistoryChoice,
  HistorySource,
  PageRef,
  TaggedEdit,
  ToolRead
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Call, Example, FakeReads, InputFiles}
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** Whole runs over a register with an activity from 10 December 2024 to 20 January 2025, by each
  * value of the rule `year`.
  */
class AcrossYearsSpec extends AnyFlatSpec with Matchers with InputFiles:

  import Example.{Commons, Wikipedia}

  private val Now = Instant.parse("2025-06-01T12:00:00Z")
  private val InDecember = Instant.parse("2024-12-15T12:00:00Z")
  private val InJanuary = Instant.parse("2025-01-10T12:00:00Z")

  /** The last second of 31 December in the zone of the run, two hours ahead of UTC. */
  private val LastSecond = Instant.parse("2024-12-31T21:59:59Z")
  private val FirstSecond = Instant.parse("2024-12-31T22:00:00Z")

  private val Header =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin"

  private def row(id: String, start: String, end: String, within: String = "")(
      wiki: String,
      source: String,
      value: String,
      counts: String = ""
  ): String =
    s"$id\t$id name\tcontests\t$start\t$end\t$wiki\t$source\t$value\t$counts\t\t$within"

  private val winter = row("winter", "2024-12-10", "2025-01-20")
  private val Photos = winter(Commons, "category", "Winter photos", "")
  private val spring = row("spring", "2025-03-10", "2025-03-20")
  private val Spring = spring(Commons, "category", "Spring photos", "")

  private def listOf(titles: String*) =
    CategoryRead(titles.toVector.map(title => PageRef(Namespace.Main, PageTitle(title))), 0)

  private def wikis(): FakeReads =
    val files = Vector(
      Example.file("Early", "ExampleEarly", at = Instant.parse("2024-11-01T12:00:00Z")),
      Example.file("A", "ExampleDecember", at = InDecember),
      Example.file("B", "ExampleLast", at = LastSecond),
      Example.file("C", "ExampleFirst", at = FirstSecond),
      Example.file("D", "ExampleJanuary", at = InJanuary),
      Example.file("Late", "ExampleLate", at = Instant.parse("2025-02-01T12:00:00Z"))
    )
    // Uploaded by one account for another.
    val authored = Vector(
      Example.file("H", "ExampleDecember", author = Some("ExampleHelper"), at = InDecember)
    )
    val ofSpring = Vector(Example.file("S", "ExampleSpring"))
    val undated = Vector(Example.file("U", "ExampleUndated").copy(uploaded = None))
    def members(of: Vector[FileFacts]) =
      CategoryRead(of.map(file => PageRef(Namespace.File, file.title)), 0)
    val old = Example.Before
    // Each named by when it was begun, and then by when it was edited.
    val articles = Vector(
      Example.facts(1, "In December", "ExampleDecember", InDecember),
      Example.facts(2, "In December, in January", "ExampleDecember", InDecember),
      Example.facts(3, "In January", "ExampleJanuary", InJanuary),
      Example.facts(4, "Before, in December", "ExampleFounder", old),
      Example.facts(5, "Before, in January", "ExampleFounder", old),
      Example.facts(6, "Before, undone", "ExampleFounder", old),
      Example.facts(7, "After", "ExampleLate", Instant.parse("2025-02-01T12:00:00Z"))
    )
    // Below what the rule asks, but for those that somebody else's decision is about.
    val small = Vector(
      Example.facts(8, "Small", "ExampleFounder", old),
      Example.facts(9, "New in December", "ExampleFounder", InDecember)
    )
    val existing = articles ++ small
    val later = Map(
      "In December, in January" -> Vector(Example.edit("ExampleJanuary", 2000, InJanuary)),
      "Before, in December" -> Vector(Example.edit("ExampleDecember", 2000, InDecember)),
      "Before, in January" -> Vector(Example.edit("ExampleJanuary", 2000, InJanuary)),
      "Before, undone" -> Vector(Example.edit("ExampleJanuary", 2000, InJanuary, reverted = true)),
      "Small" -> Vector(
        Example.edit("ExampleTwice", 600, InDecember),
        Example.edit("ExampleTwice", 600, InJanuary),
        Example.edit("ExampleSmall", 100, InJanuary),
        Example.edit("ExampleUndone", 2000, InJanuary, reverted = true)
      ),
      "New in December" -> Vector(Example.edit("ExampleHelper", 100, InDecember))
    )
    val people = Vector("Early", "December", "Last", "First", "January", "Late", "Spring") ++
      Vector("Founder", "Signer", "Twice", "Small", "Undone", "Helper", "Idle", "Undated")
    // Registered on the activity's first days, so after its first day and before its second year.
    val registered = Instant.parse("2024-12-12T12:00:00Z")
    FakeReads(
      categories = Map(
        (Commons, "Winter photos") -> members(files),
        (Commons, "Spring photos") -> members(ofSpring),
        (Commons, "Undated photos") -> members(undated),
        (Commons, "Authored photos") -> members(authored),
        (Wikipedia, "Winter articles") -> listOf(articles.map(_.page.title.value)*),
        (Wikipedia, "Small articles") -> listOf(small.map(_.page.title.value)*)
      ),
      uploads = Map(
        (Commons, "Winter photos") -> files,
        (Commons, "Spring photos") -> ofSpring,
        (Commons, "Undated photos") -> undated,
        (Commons, "Authored photos") -> authored
      ),
      pages = existing.map(of => (Wikipedia, of.page.title) -> of).toMap,
      history = existing.map { of =>
        val begun = of.creator.map(by => Edit(by, of.created, 3000, false, false))
        val title = of.page.title
        (Wikipedia, title) -> (begun.toVector ++ later.getOrElse(title.value, Vector.empty))
      }.toMap,
      users = (for
        wiki <- Vector(Commons, Wikipedia)
        name <- people.map("Example" + _)
      yield (wiki, name) -> Example.account(name, Some(registered))).toMap,
      links = Map((Wikipedia, "Example sign-up") -> Vector("ExampleSigner")),
      hashtagged = Map(
        (Wikipedia, "ExampleSigner") -> Vector(
          // Begun later than the edit, as when histories were merged.
          TaggedEdit(
            Some(PageId(3)),
            PageRef(Namespace.Main, PageTitle("In January")),
            RevisionId(7001),
            InDecember,
            reverted = false,
            restores = false
          )
        )
      ),
      tool = Map(Wikipedia -> ToolRead(Map.empty))
    )

  private final class Fixture(register: Seq[String], rules: Seq[String] = Nil):
    val dir: Path = folder()
    private val out = dir.resolve("report")
    private val lines = ConcurrentLinkedQueue[String]()
    private val reads = wikis()
    def told: Vector[String] = lines.asScala.toVector

    private def file(name: String, content: String*) = write(dir.resolve(name), content)

    val options: Options = Options(
      2025,
      file("activities.tsv", Header +: register*),
      Option.when(rules.nonEmpty)(file("rules.tsv", "rule\tscope\tvalue\tcompare" +: rules*)),
      None,
      None,
      Some(Example.Zone),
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
      HistoryChoice.Off,
      replicas = true
    )

    def run(year: Int, at: Instant = Now, of: Options = options): Outcome =
      val files = HistorySite(Map.empty).files(dir.resolve("history"))
      val told: RunEvent => Unit = _.line.foreach(lines.add(_): Unit)
      val history = HistorySource(files, told)
      Engine(reads, history, told, () => at).run(of.copy(year = year))

    /** Whether the authors of files were asked for, in each question about files. */
    def authorsAsked: Vector[Boolean] =
      reads.calls.collect { case Call.Files(_, _, withAuthor) => withAuthor }

    def text(name: String): String = Files.readString(out.resolve(name), UTF_8)
    def notes: String = text("notes.txt")

    /** What the last run has in the column `name` for the activity `id`, where there is one. */
    def cell(name: String, id: String): Option[String] =
      val rows = text("activity-figures.tsv").linesIterator.map(_.split("\t", -1).toVector).toVector
      for
        row <- rows.find(_.head == id)
        value <- row.lift(rows.head.indexOf(name))
      yield value

    /** The same after a run of `year`. */
    def figure(year: Int, name: String, id: String = "winter"): String =
      run(year) shouldBe Outcome.Done
      cell(name, id).get

    def people: Set[(String, String)] =
      text("local/people.tsv").linesIterator
        .drop(1)
        .map(_.split("\t").toVector)
        .collect { case Vector("winter", account, as) => account.stripPrefix("Example") -> as }
        .toSet

  private def by(value: String, scope: String = "") = s"year\t$scope\t$value\t"

  private def leftOut(of: String) =
    s"With days in this year and counted whole in another, by the rule year:\n$of\n"

  private def refusal(outcome: Outcome): Vector[String] = outcome match
    case Outcome.Refused(errors) => errors.map(error => s"${error.file}: ${error.message}")
    case other                   => fail(s"not refused: $other")

  "An activity across the new year" should "count whole in the year of its last day" in {
    val fixture = Fixture(Seq(Photos, Spring))
    fixture.figure(2025, "files") shouldBe "6"
    fixture.people.map((name, _) => name) shouldBe Set("December", "Last", "First", "January")
    fixture.notes should include(
      "winter: winter name\n- Across the new year: counted whole here, in the year of its last " +
        "day, by the rule year = end. With start it counts whole in the year of its first day, " +
        "and with days in each year by its days there.\n"
    )
    fixture.notes should not include "With days in this year"
    fixture.notes should include("- year = end\n")
  }

  it should "count whole in the year of its first day when the rule says start" in {
    val fixture = Fixture(Seq(Photos, Spring), Seq(by("start")))
    fixture.figure(2024, "files") shouldBe "6"
    fixture.notes should include(
      "- Across the new year: counted whole here, in the year of its first day, by the rule year " +
        "= start. With end it counts whole in the year of its last day, and with days in each " +
        "year by its days there.\n"
    )
    fixture.figure(2025, "files", "spring") shouldBe "1"
    fixture.notes should include(leftOut("- winter: 2024"))
    fixture.notes should not include "winter name"
  }

  it should "count by its days of each year when the rule says days, each file once" in {
    val fixture = Fixture(Seq(Photos), Seq(by("days")))
    fixture.figure(2024, "files") shouldBe "3"
    fixture.people shouldBe Set("December" -> "new_editors", "Last" -> "new_editors")
    fixture.notes should include(
      "- Across the new year: only its days from 2024-12-10 to 2024-12-31 are counted here, by " +
        "the rule year = days; the notes below mean these days. Who is new is told by its first " +
        "day, 2024-12-10. What each person did is judged in each year by itself, so somebody who " +
        "added 600 bytes to an article in each of two years passes added:1000 in neither. With " +
        "end it counts whole in the year of its last day, and with start in that of its first.\n"
    )
    fixture.notes should include(
      "- Files dated in another year, not counted here (they may count in that year): 3"
    )
    fixture.notes should include("(many may mean a wrong date in the register): 1")
    fixture.notes should not include "typed"

    fixture.figure(2025, "files") shouldBe "3"
    withClue("new by the activity's real first day: ") {
      fixture.people shouldBe Set("First" -> "new_editors", "January" -> "new_editors")
    }
    fixture.notes should include("only its days from 2025-01-01 to 2025-01-20 are counted here")
  }

  private val Left = """- Listed articles ([^,]+),.*: (\d+)""".r

  it should "count an article in the year of the work on it" in {
    def pages(value: String, counts: String)(year: Int) =
      val articles = winter(Wikipedia, "category", "Winter articles", counts)
      val fixture = Fixture(Seq(articles), Seq(by(value)))
      fixture.run(year) shouldBe Outcome.Done
      val figures = Vector("created", "improved").map(what =>
        fixture.cell(s"pages_$what:wikipedia", "winter").filter(_.nonEmpty).getOrElse("0")
      )
      val notes = fixture.notes.linesIterator.collect { case Left(what, n) => what -> n }
      figures.mkString("+") -> notes.toVector
    val nobody = "that nobody created or improved on the days counted here"
    val after = "begun after the activity"
    pages("end", "auto")(2025) shouldBe ("3+3", Vector(after -> "1"))
    pages("days", "auto")(2024) shouldBe ("2+1", Vector(after -> "1", nobody -> "3"))
    pages("days", "auto")(2025) shouldBe ("1+2", Vector(after -> "1", nobody -> "3"))
    withClue("one begun before or after all its days counts in the nearest: ") {
      pages("end", "created")(2025) shouldBe ("7+0", Vector.empty)
      pages("days", "created")(2024) shouldBe ("5+0", Vector(nobody -> "2"))
      pages("days", "created")(2025) shouldBe ("2+0", Vector(nobody -> "5"))
    }
    pages("end", "improved")(2025) shouldBe ("0+7", Vector.empty)
    pages("days", "improved")(2024) shouldBe ("0+3", Vector(nobody -> "4"))
    pages("days", "improved")(2025) shouldBe ("0+3", Vector(nobody -> "4"))
  }

  it should "count by the narrowest of the rules" in {
    val rules = Seq(by("end"), by("start", "contests"), by("days", "winter"))
    Fixture(Seq(Photos, Spring), rules).figure(2025, "files") shouldBe "3"
    Fixture(Seq(Photos, Spring), rules.take(2)).figure(2024, "files") shouldBe "6"
    Fixture(Seq(Photos, Spring), rules.take(1)).figure(2025, "files") shouldBe "6"
  }

  it should "have three years when it touches three, by its days" in {
    val long = row("winter", "2023-12-31", "2025-01-01")(Commons, "category", "Winter photos")
    val fixture = Fixture(Seq(long), Seq(by("days")))
    Vector(2023, 2024, 2025).map(fixture.figure(_, "files")) shouldBe Vector("0", "3", "3")
    fixture.run(2024): Unit
    fixture.notes should include("only its days from 2024-01-01 to 2024-12-31 are counted here")
  }

  it should "have its numbers as they are typed in each year, and say so" in {
    val typed = winter("", "typed", "12", "organisers")
    val note = "- Numbers typed in for it are taken as typed, not divided among its years.\n"
    val fixture = Fixture(Seq(Photos, typed), Seq(by("days")))
    for year <- Vector(2024, 2025) do
      fixture.figure(year, "organisers") shouldBe "12"
      fixture.notes should include(note)
    val whole = Fixture(Seq(Photos, typed))
    whole.figure(2025, "organisers") shouldBe "12"
    whole.notes should not include note
  }

  it should "be final when the days counted are over, and begin with them" in {
    val inJanuary = Instant.parse("2025-01-05T12:00:00Z")
    val days = Fixture(Seq(Photos), Seq(by("days")))
    days.run(2024, inJanuary) shouldBe Outcome.Done
    days.notes should not include "Not final"
    days.text("activity-figures.tsv") should include("\t2024-12-10\t2024-12-31\t\tyes\t")
    days.run(2025, inJanuary) shouldBe Outcome.Done
    days.notes should include("- Not final: it ends on 2025-01-20, ")
    days.run(2024, InDecember) shouldBe Outcome.Done
    days.notes should include("- Not final: the days counted end on 2024-12-31, ")
    days.run(2025, InDecember) shouldBe Outcome.Done
    days.notes should include("Not begun yet, so not counted: winter (its days of 2025)")

    val start = Fixture(Seq(Photos), Seq(by("start")))
    start.run(2024, inJanuary) shouldBe Outcome.Done
    start.notes should include("- Not final: it ends on 2025-01-20, ")
  }

  "A year without an activity to count" should "be refused, telling where those with days in it count" in {
    val fixture = Fixture(Seq(Photos))
    refusal(fixture.run(2024)) shouldBe Vector(
      "activities.tsv: no activity counts in 2024: by the rule year those with days in it count " +
        "in another year: winter (2025)"
    )
    refusal(fixture.run(2023)) shouldBe Vector("activities.tsv: no activity counts in 2023")
  }

  it should "not be told of when the rules cannot be read" in {
    val fixture = Fixture(Seq(Photos, Spring), Seq(by("both")))
    refusal(fixture.run(2024)) shouldBe Vector("rules.tsv: year is end, start or days")
    refusal(fixture.run(2023)) shouldBe
      Vector("activities.tsv: no activity counts in 2023", "rules.tsv: year is end, start or days")
  }

  private def photosOf(id: String, start: String, end: String, within: String) =
    row(id, start, end, within)(Commons, "category", "Winter photos", "")

  /** Beside `winter`: a part, of days in December alone, and a part of that; and an activity in
    * each of the years, with one file.
    */
  private val Parts = Seq(
    Photos,
    photosOf("part", "2024-12-10", "2024-12-31", "winter"),
    photosOf("inner", "2024-12-20", "2024-12-25", "part"),
    Spring,
    row("autumn", "2024-10-10", "2024-10-20")(Commons, "category", "Spring photos", "")
  )

  /** The year's files, and the sum of its people. */
  private def totals(fixture: Fixture, year: Int): (String, String) =
    fixture.run(year) shouldBe Outcome.Done
    val rows = fixture.text("totals.tsv").linesIterator.map(_.split("\t", -1).toVector).toVector
    def total(metric: String, figure: String) =
      rows.find(_.take(3) == Vector("", metric, figure)).get(3)
    total("files", "count") -> total("participants", "sum")

  "A part" should "count in the year of its whole, so that no work is in two years" in {
    def years(value: String) =
      val fixture = Fixture(Parts, Seq(by(value)))
      Vector(2024, 2025).map(totals(fixture, _))
    years("end") shouldBe Vector("1" -> "0", "7" -> "5")
    years("start") shouldBe Vector("7" -> "4", "1" -> "1")
    years("days") shouldBe Vector("4" -> "2", "4" -> "3")
  }

  it should "say where it counts and by which rule" in {
    val whole = Fixture(Parts)
    whole.run(2024) shouldBe Outcome.Done
    whole.notes should include(
      leftOut(
        "- winter: 2025\n- part: 2025, with winter, of which it is a part\n" +
          "- inner: 2025, with part, of which it is a part"
      )
    )
    whole.run(2025) shouldBe Outcome.Done
    val note = "- A part of winter: it is counted whole here, in the year of that activity.\n"
    whole.notes should include(s"part: part name\n$note")
    whole.text("report.wiki") should not include "not among the activities counted"

    val days = Fixture(Parts, Seq(by("days")))
    days.run(2024) shouldBe Outcome.Done
    days.cell("files", "part") shouldBe Some("3")
    days.run(2025) shouldBe Outcome.Done
    withClue("without days in 2025: ")(days.cell("files", "part") shouldBe None)
    days.notes should not include "part"
  }

  it should "say so in another year than its own, when neither crosses the new year" in {
    val whole = photosOf("whole", "2024-12-01", "2024-12-20", "")
    val part = photosOf("part", "2025-01-10", "2025-01-20", "whole")
    val fixture = Fixture(Seq(whole, part, Spring))
    fixture.run(2024) shouldBe Outcome.Done
    fixture.notes should include(
      "part: part name\n- A part of whole: it is counted whole here, in the year of that activity.\n"
    )
    fixture.run(2025) shouldBe Outcome.Done
    fixture.notes should include(leftOut("- part: 2024, with whole, of which it is a part"))
  }

  it should "not have a rule of its own" in {
    val rules = Seq(by("days"), by("end", "part"), by("start", "inner"))
    Fixture(Parts, rules).run(2025) match
      case Outcome.Refused(errors) =>
        errors.map(of => (of.line, of.column, of.message)) shouldBe Vector(
          (
            Some(3L),
            Some("scope"),
            "part is a part of winter: it counts in the year of the whole"
          ),
          (
            Some(4L),
            Some("scope"),
            "inner is a part of winter: it counts in the year of the whole"
          )
        )
      case other => fail(s"not refused: $other")
  }

  it should "share the works with a whole that has fewer days than it" in {
    val whole = photosOf("whole", "2025-01-02", "2025-01-20", "")
    val part = photosOf("part", "2024-12-10", "2025-01-20", "whole")
    val fixture = Fixture(Parts.drop(3) ++ Seq(whole, part), Seq(by("days")))
    Vector(2024, 2025).map(totals(fixture, _)).map((files, _) => files) shouldBe Vector("4", "4")
  }

  "A decision" should "hold in each year of its activity" in {
    val fixture = Fixture(Seq(Photos), Seq(by("days")))
    val decisions = write(
      fixture.dir.resolve("decisions.tsv"),
      Seq(
        "activity\trule\taccount\tdecision",
        "winter\tphoto-person\tExampleLast\tleave-out",
        "winter\tphoto-person\tExampleFirst\tleave-out"
      )
    )
    val of = fixture.options.copy(decisions = Some(decisions))
    fixture.run(2024, of = of) shouldBe Outcome.Done
    fixture.people.map((name, _) => name) shouldBe Set("December")
    fixture.run(2025, of = of) shouldBe Outcome.Done
    fixture.people.map((name, _) => name) shouldBe Set("January")
  }

  it should "make somebody an editor only in a year in which they did something" in {
    val names = Vector("Small", "Undone", "Helper", "Idle", "January")
    val articles = winter(Wikipedia, "category", "Small articles", "")
    def decided(value: String) =
      val fixture = Fixture(Seq(Photos, articles), Seq(by(value)))
      val lines = names.map(name => s"winter\timproved\tExample$name\tcount")
      val file = write(
        fixture.dir.resolve("decisions.tsv"),
        "activity\trule\taccount\tdecision" +: lines
      )
      (fixture, fixture.options.copy(decisions = Some(file)))
    def counted(fixture: Fixture) = fixture.people.map((name, _) => name).intersect(names.toSet)
    def note(n: Int) =
      "- Decisions to count somebody, not applied, as they have no edit on the days counted here " +
        s"and no work that counts here: ${n.toString}\n"
    def kept(fixture: Fixture) =
      val rows = fixture.text("local/differences.tsv").linesIterator.map(_.split("\t", -1)).toVector
      rows.filter(_.contains("count")).map(_(2).stripPrefix("Example")).toSet

    val (days, of) = decided("days")
    days.run(2024, of = of) shouldBe Outcome.Done
    counted(days) shouldBe Set("Helper")
    days.people.map((name, _) => name) should not contain "Twice"
    days.notes should include(note(4))
    days.text("report.wiki") should include("4 decisions to count somebody were not applied")
    kept(days) shouldBe names.toSet
    for name <- names do days.notes should not include s"Example$name"
    days.run(2025, of = of) shouldBe Outcome.Done
    counted(days) shouldBe Set("Small", "Undone", "January")
    days.people.map((name, _) => name) should not contain "Twice"
    days.notes should include(note(2))
    days.notes should include("- Decisions that changed nothing: 1\n")
    kept(days) shouldBe names.toSet

    val (whole, all) = decided("end")
    whole.run(2025, of = all) shouldBe Outcome.Done
    counted(whole) shouldBe names.toSet
    whole.people.map((name, _) => name) should contain("Twice")
    whole.notes should not include "not applied"
    whole.text("report.wiki") should not include "not applied"
  }

  it should "follow the work of the person: into the year in which a file or an article counts" in {
    def counted(register: Seq[String], rule: String, names: String*)(year: Int) =
      val fixture = Fixture(register, Seq(by("days")))
      val lines = names.map(name => s"winter\t$rule\tExample$name\tcount")
      val file = write(
        fixture.dir.resolve("decisions.tsv"),
        "activity\trule\taccount\tdecision" +: lines
      )
      fixture.run(year, of = fixture.options.copy(decisions = Some(file))) shouldBe Outcome.Done
      val notApplied = fixture.notes.linesIterator.find(_.contains("not applied")).map(_.last)
      fixture.people.map((name, _) => name).intersect(names.toSet) -> notApplied
    val undated = winter(Commons, "category", "Undated photos", "")
    val files = counted(Seq(Photos, undated), "photo-person", "Early", "Late", "Undated")
    withClue("a file dated before or after all the days, and one without a date: ") {
      files(2024) shouldBe (Set("Early", "Undated"), Some('1'))
      files(2025) shouldBe (Set("Late", "Undated"), Some('1'))
    }
    val created = winter(Wikipedia, "category", "Winter articles", "created")
    val articles = counted(Seq(created), "improved", "Founder", "Late")
    withClue("an article begun before or after all the days: ") {
      articles(2024) shouldBe (Set("Founder"), Some('1'))
      articles(2025) shouldBe (Set("Late"), Some('1'))
    }
  }

  it should "hold for the author of a file that counts, also when only the uploaders are" in {
    val authored = winter(Commons, "category", "Authored photos", "")
    def run(value: String, year: Int, decided: String) =
      val fixture = Fixture(Seq(authored), Seq(by(value), "photo-person\t\tuploader\t"))
      val file = write(
        fixture.dir.resolve("decisions.tsv"),
        Seq("activity\trule\taccount\tdecision", s"winter\t$decided")
      )
      fixture.run(year, of = fixture.options.copy(decisions = Some(file))) shouldBe Outcome.Done
      fixture
    def counted(value: String, year: Int) =
      val fixture = run(value, year, "photo-person\tExampleHelper\tcount")
      fixture.people.map((name, _) => name) -> fixture.notes.contains("not applied")
    counted("end", 2025) shouldBe (Set("December", "Helper"), false)
    counted("days", 2024) shouldBe (Set("December", "Helper"), false)
    withClue("a year without the file: ")(counted("days", 2025) shouldBe (Set.empty, true))
    withClue("asked for only where a decision needs them: ") {
      def asked(value: String, year: Int, decided: String) = run(value, year, decided).authorsAsked
      asked("days", 2024, "photo-person\tExampleHelper\tcount") shouldBe Vector(true)
      asked("end", 2025, "photo-person\tExampleHelper\tcount") shouldBe Vector(false)
      asked("days", 2024, "photo-person\tExampleHelper\tleave-out") shouldBe Vector(false)
      asked("days", 2024, "new\tExampleHelper\tcount") shouldBe Vector(false)
    }
  }

  it should "hold where the pages proofread were not read, as these may be what they did" in {
    val scans = winter("xx.wikisource", "proofread", "*", "")
    val fixture = Fixture(Seq(Photos, scans), Seq(by("days")))
    val file = write(
      fixture.dir.resolve("decisions.tsv"),
      Seq("activity\trule\taccount\tdecision", "winter\timproved\tExampleIdle\tcount")
    )
    for year <- Vector(2024, 2025) do
      fixture.run(year, of = fixture.options.copy(decisions = Some(file))) shouldBe Outcome.Done
      fixture.people.map((name, _) => name) should contain("Idle")
      fixture.notes should include("Pages proofread were not counted")
      fixture.notes should not include "not applied"
  }

  "An article found by a hashtag" should "be told when it is work of another year" in {
    val tag = winter(Wikipedia, "hashtag", "#ExampleWeek", "")
    val signUp = winter(Wikipedia, "people-page", "Example sign-up", "")
    val fixture = Fixture(Seq(tag, signUp), Seq(by("days")))
    fixture.run(2024) shouldBe Outcome.Done
    fixture.notes should include(
      "on the days counted here, not counted (they may count in another year): 1"
    )
    fixture.notes.linesIterator.collect { case Left(what, n) => what -> n }.toVector shouldBe
      Vector("that nobody created or improved on the days counted here" -> "1")
  }

  "The report of the year" should "tell the rule only when an activity crosses the new year" in {
    val rule = "Which year an activity over the new year counts in"
    val within = Fixture(Seq(Spring), Seq(by("days")))
    within.run(2025) shouldBe Outcome.Done
    within.text("report.wiki") should not include rule
    within.notes should not include "year ="
    within.notes should not include "new year"

    val whole = Fixture(Seq(Photos, Spring))
    whole.run(2025) shouldBe Outcome.Done
    whole.text("report.wiki") should include(
      s"| all activities || $rule || the year of its last day, with all its days"
    )
    whole.text("report.wiki") should not include "only the days in this year"

    val left = Fixture(Seq(Photos, Spring), Seq(by("start", "winter")))
    left.run(2025) shouldBe Outcome.Done
    withClue("one that is left out crosses it too: ") {
      left.text("report.wiki") should include(
        s"| winter name || $rule || the year of its first day, with all its days"
      )
    }

    withClue("nothing else of it is among the rules used here: ") {
      val author = Seq(by("start", "winter"), "photo-person\twinter\tauthor\t")
      val more = Fixture(Seq(Photos, Spring), author)
      more.run(2025) shouldBe Outcome.Done
      more.text("report.wiki").linesIterator.count(_.startsWith("| winter name ||")) shouldBe 1
    }

    val days = Fixture(Seq(Photos, Spring), Seq(by("days")))
    days.run(2025) shouldBe Outcome.Done
    withClue("the days of its figures: ") {
      days.text("report.wiki") should include("2025-01-01 – 2025-01-20")
      days.text("report.wiki") should not include "2024-12-10"
    }
    days.text("report.wiki") should include(
      s"| all activities || $rule || each year that it has days in, with the days of that year alone"
    )
    days.text("report.wiki") should include(
      "* Activities of which only the days in this year are counted here (“winter name”): "
    )
    days.run(2025, of = days.options.copy(labels = Labels.of("uk").toOption.get)): Unit
    days.text("report.wiki") should include(
      "* Заходи, з яких тут пораховано лише дні цього року («winter name»): "
    )
  }
