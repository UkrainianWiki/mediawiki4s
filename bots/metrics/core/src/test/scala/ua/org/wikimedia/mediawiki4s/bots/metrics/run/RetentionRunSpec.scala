package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{
  Actor,
  CategoryRead,
  HistoryChoice,
  HistorySource,
  PageRef,
  PageText
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Labels, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Call, Example, FakeReads, InputFiles}
import ua.org.wikimedia.mediawiki4s.HttpError
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** Whole runs for 2025 with cohorts, on 1 June 2025: photo contests, whose uploaders are their
  * editors.
  */
class RetentionRunSpec extends AnyFlatSpec with Matchers with InputFiles:

  import Example.{Commons, Wikipedia}

  private val Broken = "yy.wikipedia"
  private val Now = Instant.parse("2025-06-01T12:00:00Z")
  private val Header =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin"

  private def photos(id: String, start: String, end: String, cohort: String = "yes") =
    s"$id\t$id name\tcontests\t$start\t$end\t$Commons\tcategory\tOf $id\t\t$cohort\t"

  /** Ended last year: its windows after 1 and 3 months are over, the others are not. */
  private val Autumn = photos("autumn", "2024-11-01", "2024-11-30")
  private val Spring = photos("spring", "2025-03-10", "2025-03-20")

  /** Across the new year. */
  private val Winter = photos("winter", "2024-12-20", "2025-01-10")

  /** Makes the bot know a second wiki to look on. */
  private val Quiz =
    s"quiz\tQuiz\tcontests\t2025-02-01\t2025-02-02\t$Wikipedia\tpeople-page\tExample sign-up\t\t\t"

  private val InMonth = Instant.parse("2025-01-05T12:00:00Z")

  private def file(title: String, by: String, at: String) =
    Example.file(title, by, None, Instant.parse(at))
  private val Uploads = Map(
    "autumn" -> Vector(
      file("A", "ExampleNewer", "2024-11-05T12:00:00Z"),
      file("B", "ExampleOlder", "2024-11-06T12:00:00Z"),
      file("C", "ExampleUndated", "2024-11-07T12:00:00Z"),
      file("D", "ExampleRobot", "2024-11-08T12:00:00Z"),
      file("E", "ExampleHelper", "2024-11-08T12:00:00Z"),
      // An account that the wiki does not have.
      file("I", "ExampleGone", "2024-11-09T12:00:00Z")
    ),
    "spring" -> Vector(
      file("F", "ExampleOlder", "2025-03-15T12:00:00Z"),
      file("J", "ExampleRobot", "2025-03-15T12:00:00Z")
    ),
    "faulty" -> Vector(file("K", "ExampleLost", "2024-11-05T12:00:00Z")),
    "winter" -> Vector(
      file("G", "ExampleOlder", "2024-12-25T12:00:00Z"),
      file("H", "ExampleHelper", "2025-01-05T12:00:00Z")
    )
  )

  /** Every account that the bot reads of, by the wikis or the files uploaded. */
  private val Names =
    Uploads.values.flatten.map(_.uploader).collect { case Actor.Account(name) => name }.toSet

  private def wikis(contest: Option[PageText]): FakeReads =
    def account(name: String, registered: Option[String], bot: Boolean = false) =
      (Commons, name) -> Example.account(name, registered.map(Instant.parse(_)), bot)
    FakeReads(
      categories = Uploads.map((id, of) =>
        (Commons, s"Of $id") ->
          CategoryRead(of.map(one => PageRef(Namespace.File, one.title)), 0)
      ),
      uploads = Uploads.map((id, of) => (Commons, s"Of $id") -> of),
      users = Map(
        account("ExampleNewer", Some("2024-11-04T12:00:00Z")),
        account("ExampleOlder", Some("2020-01-01T12:00:00Z")),
        account("ExampleUndated", None),
        account("ExampleLost", None),
        account("ExampleHelper", Some("2020-01-01T12:00:00Z")),
        account("ExampleRobot", Some("2020-01-01T12:00:00Z"), bot = true)
      ),
      activity = Map(
        (Wikipedia, "ExampleNewer") -> Vector(InMonth),
        (Commons, "ExampleOlder") -> Vector(InMonth, Instant.parse("2025-04-25T12:00:00Z"))
      ),
      texts = contest.map((Commons, Statistics) -> _).toMap,
      broken = Some(Broken),
      lost = Set("ExampleLost"),
      failure = _ => HttpError(503, None, "")
    )

  private val Statistics = "Commons:Wiki Loves Monuments in Exampleland/Statistics"

  private def contest(at: String): Option[PageText] =
    Some(Example.contestPage(1, Instant.parse(at), (2025, 5, 2)))

  private final class Fixture(contest: Option[PageText], register: String*):
    def this(register: String*) = this(None, register*)
    val dir: Path = folder()
    val out: Path = dir.resolve("report")
    val reads: FakeReads = wikis(contest)
    private val all = ConcurrentLinkedQueue[RunEvent]()
    def events: Vector[RunEvent] = all.asScala.toVector
    def told: Vector[String] = events.flatMap(_.line)

    def file(name: String, content: String*): Path = write(dir.resolve(name), content)

    /** Every group is shown. */
    val options: Options = Options(
      2025,
      file("activities.tsv", Header +: register*),
      Some(file("rules.tsv", "rule\tvalue", "small-group\t1")),
      None,
      None,
      Some(Example.Zone),
      out,
      dir.resolve("cache"),
      keep = false,
      Some(
        AffiliateFiles(
          file("p.tsv", "programme\tname\tdirection\toverlap", "contests\tContests\tc\t"),
          file(
            "d.tsv",
            "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to",
            "c\tContent\t\t\t\t"
          ),
          None
        )
      ),
      Labels.English,
      HistoryChoice.Off,
      replicas = true
    )

    def run(of: Options = options): Outcome =
      val files = HistorySite(Map.empty).files(dir.resolve("history"))
      val told: RunEvent => Unit = all.add(_): Unit
      val history = HistorySource(files, told)
      Engine(reads, history, told, () => Now).run(of)

    def text(name: String): String = Files.readString(out.resolve(name), UTF_8)

    /** The rows of retention.tsv: the activity, the group, its people and its windows. */
    def groups: Vector[Vector[String]] =
      text("retention.tsv").linesIterator
        .filterNot(_.startsWith("#"))
        .drop(1)
        .map(_.split("\t", -1).toVector)
        .map(row => row.head +: row.drop(5))
        .toVector

    def followed: Set[String] =
      reads.calls.collect { case Call.EditedIn(_, names, _) => names }.flatten.toSet

  private val AutumnsNew =
    Vector("autumn", "new_editors", "1", "1", "0", "not yet", "not yet")
  private val AutumnsOthers =
    Vector("autumn", "returning_editors", "3", "1", "0", "not yet", "not yet")

  "The report of a year" should "have the cohort of the year before, and no figure of it" in {
    val fixture = Fixture(Autumn, Spring, Quiz)
    fixture.run() shouldBe Outcome.Done
    fixture.groups shouldBe Vector(
      AutumnsNew,
      AutumnsOthers,
      Vector("spring", "new_editors", "0", "0", "not yet", "not yet", "not yet"),
      Vector("spring", "returning_editors", "1", "1", "not yet", "not yet", "not yet")
    )
    val report = fixture.text("report.wiki")
    report should include("== Who still edits ==\n")
    report should include("| autumn name || 2024-11-01 – 2024-11-30 || New editors || 1 || 1 ||")
    for name <- Vector("activity-figures.tsv", "local/people.tsv", "local/differences.tsv") do
      withClue(s"$name: ")(fixture.text(name) should not include "autumn")
    val without = Fixture(Spring, Quiz)
    without.run() shouldBe Outcome.Done
    for name <- Vector("activity-figures.tsv", "totals.tsv", "local/people.tsv") do
      withClue(s"$name: ")(fixture.text(name) shouldBe without.text(name))
  }

  it should "say what it does for a cohort, without names" in {
    val fixture = Fixture(Autumn, Spring)
    fixture.run() shouldBe Outcome.Done
    fixture.told should contain allOf (
      "autumn, for its retention: counted",
      "autumn, for its retention: asking about later edits. Editors: 4, windows over: 2 of 4",
      "spring, for its retention: asking about later edits. Editors: 1, windows over: 1 of 4",
      "spring: counted"
    )
    val said =
      fixture.told.mkString("\n") + fixture.text("notes.txt") + fixture.text("retention.tsv") +
        fixture.text("report.wiki")
    Names should have size 7
    for name <- Names do said should not include name
  }

  it should "tell how many windows were looked at of those that were over" in {
    def measured(fixture: Fixture) =
      fixture.events.collect { case RunEvent.Measured(RunStage.Later, done, of) => done -> of }
    val fixture = Fixture(Autumn, Spring)
    fixture.run() shouldBe Outcome.Done
    measured(fixture) shouldBe Vector(0 -> 3, 1 -> 3, 2 -> 3, 3 -> 3)
    val faulty = Fixture(photos("faulty", "2024-11-01", "2024-11-30"), Spring)
    faulty.run() shouldBe Outcome.Incomplete
    withClue("one that cannot be followed is done with: ")(measured(faulty).last shouldBe 3 -> 3)
  }

  it should "tell of a cohort by events of its own, apart from the year's activities" in {
    val fixture = Fixture(Autumn, Spring)
    fixture.run() shouldBe Outcome.Done
    fixture.events.collect { case RunEvent.Begun(activities, _) => activities.map(_.id) } shouldBe
      Vector(Vector("spring"))
    fixture.events.collect { case RunEvent.Counted(id, _, _) => id } shouldBe Vector("spring")
    fixture.events.collect { case RunEvent.CohortCounted(id) => id } shouldBe Vector("autumn")
    val lost = Fixture(Autumn.replace("autumn", "lost").replace(Commons, Broken), Spring)
    lost.run() shouldBe Outcome.Incomplete
    lost.events.collect { case event: RunEvent.NotCounted => event } shouldBe empty
    lost.events should contain(RunEvent.CohortNotCounted("lost", "HttpError(503)"))
  }

  it should "have no problem and write nothing when its files are only checked" in {
    val fixture = Fixture(Autumn, Spring)
    Engine.check(fixture.options) shouldBe empty
    Files.exists(fixture.out) shouldBe false
    Files.exists(fixture.options.cache) shouldBe false
  }

  it should "leave no cohort of an earlier run in retention.tsv" in {
    val fixture = Fixture(Autumn, Spring)
    fixture.run() shouldBe Outcome.Done
    fixture.groups should not be empty
    val without = fixture.file("without.tsv", Header, Spring.replace("\tyes\t", "\t\t"))
    fixture.run(fixture.options.copy(register = without)) shouldBe Outcome.Done
    fixture.groups shouldBe empty
  }

  it should "change nothing of the year in report.json" in {
    def data(register: String*) =
      val fixture = Fixture(register*)
      fixture.run() shouldBe Outcome.Done
      fixture.text("report.json") should not include "autumn"
      ReportData.read(fixture.text("report.json")).get
    val (having, lacking) = (data(Spring, Quiz, Autumn), data(Spring, Quiz))
    having.activities shouldBe lacking.activities
    having.whole shouldBe lacking.whole
    having.notCounted shouldBe lacking.notCounted
  }

  it should "tell how many editors are in neither group, and follow no bot" in {
    val fixture = Fixture(Autumn, Spring)
    fixture.run() shouldBe Outcome.Done
    fixture.text("notes.txt") should include(
      "- autumn: editors in neither group, as it is not known whether they are new: 1\n"
    )
    withClue("one without a date of registration is an old one: ")(
      fixture.followed shouldBe
        Set("ExampleNewer", "ExampleOlder", "ExampleHelper", "ExampleUndated")
    )
  }

  it should "tell apart the editors typed as a number, whether new or not" in {
    val typed = Vector("45\teditors", "12\tnew_editors")
      .map(value => s"autumn\t\t\t\t\t\ttyped\t$value\t\t")
    val fixture = Fixture((Autumn +: typed) ++ Vector(Spring, Quiz)*)
    fixture.run() shouldBe Outcome.Done
    fixture.groups.take(2) shouldBe Vector(AutumnsNew, AutumnsOthers)
    val notes = fixture.text("notes.txt")
    notes should include(
      "- autumn: editors in neither group, as it is not known whether they are new: 1\n" +
        "- autumn: editors in neither group, as they were typed as a number: 45\n"
    )
    val report = fixture.text("report.wiki")
    report should include(
      "“autumn name” in neither group, as it is not known whether they are new: 1."
    )
    report should include("the bot does not know who they are: 45.")
  }

  it should "say what was left out of the editors of last year, and of this year's once" in {
    val fixture = Fixture(Autumn, Spring)
    fixture.run() shouldBe Outcome.Done
    val notes = fixture.text("notes.txt")
    notes should include("- autumn: Bots, left out of the people: 1\n")
    notes should include("- autumn: Accounts the activity's wikis do not know")
    notes should not include "- spring:"
  }

  it should "not read a contest's page for the editors of last year" in {
    val fixture = Fixture(Autumn, s"autumn\t\t\t\t\t$Commons\twlx\t$Statistics\t\t\t", Spring)
    fixture.run() shouldBe Outcome.Done
    fixture.reads.calls should not contain Call.PageText(Commons, Statistics)
    fixture.text("notes.txt") should not include "of the register"
    fixture.groups.map(_.head) should contain("autumn")
  }

  it should "not look for editors on a wiki that wlx rows alone name" in {
    val contest = "wlx\tWlx\tcontests\t2025-02-01\t2025-02-01\tzz.wikipedia\twlx\tExample\t\t\t"
    val fixture = Fixture(Autumn, contest)
    fixture.run() shouldBe Outcome.Done
    fixture.reads.calls.collect { case Call.EditedIn(wiki, _, _) => wiki }.distinct shouldBe
      Vector(Commons)
  }

  it should "follow the editors as the decisions and the list of others have them" in {
    val fixture = Fixture(Autumn, Spring)
    val decisions = fixture.file(
      "decisions.tsv",
      "activity\trule\taccount\tdecision\treason",
      "autumn\tnew\tExampleNewer\tleave-out\t",
      "autumn\tnew\tExampleUndated\tleave-out\t",
      "older\tnew\tExampleUndated\tleave-out\t"
    )
    val others = fixture.file("others.txt", "ExampleHelper")
    val options = fixture.options.copy(decisions = Some(decisions), notPeople = Some(others))
    fixture.run(options) shouldBe Outcome.Done
    fixture.groups.take(2).map(_.take(3)) shouldBe
      Vector(Vector("autumn", "new_editors", "0"), Vector("autumn", "returning_editors", "3"))
    fixture.followed shouldBe Set("ExampleNewer", "ExampleOlder", "ExampleUndated")
    val notes = fixture.text("notes.txt")
    notes should include("whether they are new: 1\n")
    notes should not include "that this run did not count"
    notes should include("- autumn: Decisions that changed nothing: 1\n")
    notes should include("Decisions for an activity that the register does not have: 1")
  }

  it should "follow all the editors of an activity of which it counts some days" in {
    def run(rule: String) =
      val fixture = Fixture(Winter, Spring)
      val rules = fixture.file("days.tsv", "rule\tvalue", "small-group\t1", s"year\t$rule")
      fixture.run(fixture.options.copy(rules = Some(rules))) shouldBe Outcome.Done
      fixture
    val divided = run("days")
    divided.text("local/people.tsv") should not include "winter\tExampleOlder"
    divided.text("local/people.tsv") should include("winter\tExampleHelper")
    val whole =
      Vector("winter", "returning_editors", "2", "0", "1", "not yet", "not yet")
    divided.groups(1) shouldBe whole
    withClue("counted in the year of its first day: ") {
      val elsewhere = run("start")
      elsewhere.text("activity-figures.tsv") should not include "winter"
      elsewhere.groups(1) shouldBe whole
    }
  }

  it should "not count again an activity that it counts whole" in {
    val fixture = Fixture(Spring)
    fixture.run() shouldBe Outcome.Done
    val plain = Fixture(Spring.replace("\tyes\t", "\t\t"))
    plain.run() shouldBe Outcome.Done
    fixture.reads.calls.filter {
      case Call.EditedIn(_, _, _) => false
      case _                      => true
    } shouldBe plain.reads.calls
    fixture.told should not contain "spring, for its retention: counted"
  }

  it should "go on without a cohort that cannot be counted, and say so" in {
    val lost = Autumn.replace("autumn", "lost").replace(Commons, Broken)
    val alone = Fixture(lost, Spring)
    alone.run() shouldBe Outcome.Incomplete
    val why = "HttpError(503)"
    alone.text("retention.tsv") should startWith("# incomplete: not counted: lost")
    alone.text("notes.txt") should include(s"- lost: not counted: $why")
    alone.text("report.wiki") should include(
      "* The editors of these activities could not be followed: “lost name”."
    )
    alone.groups.map(_.head).distinct shouldBe Vector("spring")
    for name <- Vector("activity-figures.tsv", "totals.tsv", "local/people.tsv", "notes.txt") do
      withClue(s"$name: ")(alone.text(name) should not startWith "#")
    alone.text("activity-figures.tsv") should include("spring name")
  }

  it should "go on without a cohort for which a wiki of another activity does not answer" in {
    val older = photos("older", "2023-05-01", "2023-05-31", cohort = "").replace(Commons, Broken)
    val fixture = Fixture(Spring, Autumn, older)
    fixture.run() shouldBe Outcome.Incomplete
    fixture.text("retention.tsv") should startWith("# incomplete: not counted: autumn\n")
    val why = s"on $Broken: HttpError(503)"
    // Its one editor edited on the activity's own wiki.
    fixture.groups.map(_.head).distinct shouldBe Vector("spring")
    fixture.told should contain(s"autumn, for its retention: not counted: $why")
    fixture.text("notes.txt") should include(s"- autumn: not counted: $why\n")
  }

  it should "go on without a cohort that fails by no wiki's fault, and name none" in {
    val fixture = Fixture(photos("faulty", "2024-11-01", "2024-11-30"), Spring)
    fixture.run() shouldBe Outcome.Incomplete
    fixture.events should contain(RunEvent.CohortNotCounted("faulty", "IOException"))
    fixture.text("notes.txt") should include("- faulty: not counted: IOException\n")
    fixture.groups.map(_.head).distinct shouldBe Vector("spring")
  }

  it should "have no cohort of an activity whose people are only typed" in {
    val typed = "talk\tTalk\tcontests\t2025-02-01\t2025-02-01\t\ttyped\t12\teditors\tyes\t"
    val fixture = Fixture(typed, Spring.replace("\tyes\t", "\t\t"))
    fixture.run() shouldBe Outcome.Done
    fixture.groups shouldBe empty
    fixture.text("notes.txt") should include(
      "- talk: nobody to follow: its editors are only typed as a number\n"
    )
    fixture.text("report.wiki") should not include "Who still edits"
  }

  it should "say so of an activity that has no editors, the objects of a wlx row or not" in {
    val signed = Quiz.replace("\t\t\t", "\t\tyes\t")
    val wlx =
      s"wlx\tWlx\tcontests\t2025-02-01\t2025-02-01\t$Commons\twlx\t$Statistics\t\tyes\t"
    val fixture = Fixture(contest("2025-02-02T12:00:00Z"), signed, wlx)
    fixture.run() shouldBe Outcome.Done
    fixture.text("notes.txt") should include(
      "- quiz: nobody to follow: it has no editors\n" +
        "- wlx: nobody to follow: it has no editors\n"
    )
  }

  it should "not change while a contest's page is older than the end, though the activity may" in {
    def stillEdit(saved: String, isFinal: String): String =
      val fixture =
        Fixture(contest(saved), Spring, s"spring\t\t\t\t\t$Commons\twlx\t$Statistics\t\t\t")
      fixture.run() shouldBe Outcome.Done
      val rows = fixture.text("activity-figures.tsv").linesIterator.map(_.split("\t", -1)).toVector
      rows.last(rows.head.indexOf("final")) shouldBe isFinal
      fixture.text("report.wiki").split("== Who still edits ==")(1).split("\n== ")(0)
    val early = stillEdit("2025-03-15T12:00:00Z", "no")
    early should not include "so far"
    early shouldBe stillEdit("2025-03-21T12:00:00Z", "yes")
  }

  it should "hide the groups smaller than the rule of their activity says" in {
    val fixture = Fixture(Autumn, Spring)
    val rules = fixture.file(
      "small.tsv",
      "rule\tscope\tvalue",
      "small-group\t\t1",
      "small-group\tautumn\t2"
    )
    fixture.run(fixture.options.copy(rules = Some(rules))) shouldBe Outcome.Done
    fixture.groups.head shouldBe Vector("autumn", "new_editors", "fewer than 2", "", "", "", "")
    fixture.groups(1) shouldBe AutumnsOthers
    fixture.followed should not contain "ExampleNewer"
  }

  it should "have the header of retention.tsv alone, and no word of it, without cohorts" in {
    val fixture = Fixture(Spring.replace("\tyes\t", "\t\t"))
    fixture.run() shouldBe Outcome.Done
    fixture.text("retention.tsv").linesIterator.toVector should have size 1
    fixture.text("notes.txt") should not include "etention"
    fixture.text("report.wiki") should not include "Who still edits"
  }

  it should "not be written over a register called retention.tsv" in {
    val fixture = Fixture(Spring)
    val register = Files.copy(fixture.options.register, fixture.dir.resolve("retention.tsv"))
    val before = Files.readString(register)
    fixture.run(fixture.options.copy(register = register, out = fixture.dir)) should
      matchPattern { case Outcome.Refused(_) => }
    Files.readString(register) shouldBe before
  }
