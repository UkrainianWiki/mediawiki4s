package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.io.IOException
import java.nio.charset.StandardCharsets.{UTF_16LE, UTF_8}
import java.nio.file.{Files, Path}
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{PrefixesLeft, Reading}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  Call,
  Example,
  FakeReads,
  FakeTables,
  InputFiles,
  NamedPipes,
  YearEvents
}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite
import ua.org.wikimedia.mediawiki4s.replicas.ReplicaError
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleCodec}

class EngineSpec extends AnyFlatSpec with Matchers with InputFiles with NamedPipes:

  import Example.{Before, Commons, Inside, Wikipedia}

  private val Broken = "yy.wikipedia"
  private val Now = Instant.parse("2025-06-01T12:00:00Z")

  private val Header =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin"

  private def row(id: String, wiki: String, source: String, value: String): String =
    s"$id\t$id name\tcontests\t2025-03-10\t2025-03-20\t$wiki\t$source\t$value\t\t\t"

  private val Photos = row("photos", Commons, "category", "Example photos")
  private val SignUp = row("photos", Wikipedia, "people-page", "Example sign-up")
  private val Typed = "photos\t\t\t\t\t\ttyped\t3\torganisers\t\t"
  private val Lost = row("lost", Broken, "category", "Example articles")

  private val ProgrammeHeader = "programme\tname\tdirection\toverlap"
  private val DirectionHeader =
    "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to"
  private val TargetHeader = "year\tmetric\tprogramme\ttarget\tbasis"

  private val Accounts = Vector("ExampleUploader", "ExampleAuthor", "ExampleSigner")

  private def wikis(contests: Map[String, PageText]): FakeReads =
    val photo = Example.file("A", "ExampleUploader", Some("ExampleAuthor"))
    def account(wiki: String, name: String, at: Instant) =
      (wiki, name) -> Example.account(name, Some(at))
    FakeReads(
      categories = Map(
        (Commons, "Example photos") ->
          CategoryRead(Vector(PageRef(Namespace.File, photo.title)), 0)
      ),
      uploads = Map((Commons, "Example photos") -> Vector(photo)),
      links = Map((Wikipedia, "Example sign-up") -> Vector("ExampleSigner")),
      users = Map(
        account(Commons, "ExampleUploader", Inside),
        account(Commons, "ExampleAuthor", Before),
        account(Wikipedia, "ExampleSigner", Before)
      ),
      texts = contests.map((title, page) => (Commons, title) -> page),
      userPrefixes = Map(Wikipedia -> Vector("Користувач", "Користувачка")),
      toolDown = true,
      broken = Some(Broken)
    )

  /** A folder of input files and what a run over them told. */
  private final class Fixture(
      register: Seq[String],
      onTell: (Path, String) => Unit,
      contests: Map[String, PageText]
  ):
    def this(register: Seq[String], onTell: (Path, String) => Unit) =
      this(register, onTell, Map.empty)
    def this(register: Seq[String]) = this(register, (_, _) => ())
    def this(contests: Map[String, PageText], register: String*) =
      this(register, (_, _) => (), contests)
    val dir: Path = folder()
    val out: Path = dir.resolve("report")
    private val lines = ConcurrentLinkedQueue[String]()
    private val heard = ConcurrentLinkedQueue[RunEvent]()
    val reads: FakeReads = wikis(contests)

    def told: Vector[String] = lines.asScala.toVector
    def events: Vector[RunEvent] = heard.asScala.toVector

    val options: Options = Options(
      2025,
      write(dir.resolve("activities.tsv"), Header +: register),
      None,
      None,
      None,
      Some(Example.Zone),
      out,
      dir.resolve("cache"),
      keep = false,
      None,
      Labels.English,
      HistoryChoice.Off,
      replicas = true
    )

    /** The options with the affiliate's files, whose one programme is that of the activities. */
    def yearly: Options = options.copy(affiliate =
      Some(
        AffiliateFiles(
          file("programmes.tsv", ProgrammeHeader, "contests\tContests\tcontent\t"),
          file("directions.tsv", DirectionHeader, "content\tContent\t\t\t\t"),
          Some(TargetsFile(file("targets.tsv", TargetHeader, "2025\tfiles\t\t2\t"), None))
        )
      )
    )

    def file(name: String, content: String*): Path = write(dir.resolve(name), content)

    private def told(event: RunEvent): Unit =
      heard.add(event): Unit
      event.line.foreach { line =>
        lines.add(line): Unit
        onTell(out, line)
      }

    def run(of: Options = options, at: Instant = Now, over: Wikis = reads): Outcome =
      val files = HistorySite(Map.empty).files(dir.resolve("history"))
      val history = HistorySource(files, told)
      Engine(over, history, told, () => at).run(of)

    def text(name: String): String = Files.readString(out.resolve(name), UTF_8)

  private def refused(outcome: Outcome): Vector[ReadError] = outcome match
    case Outcome.Refused(errors) => errors
    case other                   => fail(s"not refused: $other")

  private val Figures = "activity-figures.tsv"
  private val Written =
    Vector(Figures, "notes.txt", "local/people.tsv", "local/differences.tsv")

  private def compareRules(fixture: Fixture): Options =
    val rules = fixture.file(
      "rules.tsv",
      "rule\tvalue\tcompare",
      "photo-person\tuploader\tauthor"
    )
    fixture.options.copy(rules = Some(rules))

  private def differencesOf(dir: Path): Path = dir.resolve("local/differences.tsv")

  private val Kept = "activity\trule\taccount\tdecision\treason"

  private val NamesOfWikis = "Names in the input files that begin with a word and a colon"
  private val Listed = row("photos", "", "accounts", "guests.txt")

  /** The wikis of `fixture`, whose replicas are `tables`. */
  private def overReplicas(fixture: Fixture, tables: FakeTables): Wikis =
    val codec = TitleCodec(Vector.empty)
    new ReplicaReads(fixture.reads, _ => tables, _ => codec, (_, _, _) => Map.empty, () => Now)

  "A replica" should "stop the run before anything is asked when it cannot be read" in {
    val fixture = Fixture(Vector(Photos, SignUp))
    val down = FakeTables(broken = Some(ReplicaError.NoPort("ukwiki", "-L 3307:example:3306")))
    val why = fixture.run(over = overReplicas(fixture, down)) match
      case Outcome.NoReplicas(why) => why
      case other                   => fail(s"not stopped: $other")
    why should include("no port for ukwiki in the tunnel")
    fixture.told shouldBe Vector(why)
    fixture.reads.calls shouldBe empty
    Files.exists(fixture.out) shouldBe false
  }

  it should "stop the run, with nothing written, when it fails in the middle" in {
    val fixture = Fixture(Vector(Photos, SignUp))
    val tables = FakeTables(failing = Some(ReplicaError.Lost("the accounts")))
    fixture.run(over = overReplicas(fixture, tables)) should matchPattern {
      case Outcome.NoReplicas(_) =>
    }
    fixture.told.count(_.contains("not counted")) shouldBe 0
    Files.exists(fixture.out) shouldBe false
  }

  it should "stop the run at once when it is needed only to follow somebody" in {
    val followed = Photos.stripSuffix("\t\t") + "\tyes\t"
    val older = Lost.replace("2025-", "2023-")
    val fixture = Fixture(Vector(followed, older))
    def run(broken: Option[ReplicaError]) =
      val codec = TitleCodec(Vector.empty)
      def tables(wiki: String) =
        if wiki == Broken then FakeTables(broken = broken) else FakeTables()
      fixture.run(over =
        new ReplicaReads(fixture.reads, tables, _ => codec, (_, _, _) => Map.empty, () => Now)
      )
    run(Some(ReplicaError.NoPort("yywiki", "-L 3307:example:3306"))) should matchPattern {
      case Outcome.NoReplicas(_) =>
    }
    fixture.reads.calls shouldBe empty
    run(None) shouldBe Outcome.Done
  }

  it should "tell of every edit with a hashtag, without the hashtag tool" in {
    val fixture = Fixture(Vector(row("week", Wikipedia, "hashtag", "#ExampleWeek")))
    fixture.run(fixture.yearly, over = overReplicas(fixture, FakeTables())) shouldBe Outcome.Done
    fixture.text("report.wiki") should include("looked for in a copy of the wiki’s database")
    fixture.reads.calls.collect { case call: Call.HashtagTool => call } shouldBe empty
  }

  it should "not be needed to repeat a count whose answers are kept" in {
    val fixture = Fixture(Vector(Photos, SignUp))
    val kept = fixture.options.copy(keep = true)
    fixture.run(kept, over = overReplicas(fixture, FakeTables())) shouldBe Outcome.Done
    val down = FakeTables(broken = Some(ReplicaError.Unreachable("ukwiki")))
    fixture.run(kept, over = overReplicas(fixture, down)) shouldBe Outcome.Done
  }

  it should "be told in the notes when it was read" in {
    val fixture = Fixture(Vector(Photos, SignUp))
    fixture.run(over = overReplicas(fixture, FakeTables())) shouldBe Outcome.Done
    fixture.text("notes.txt") should include("are read from the wikis' replicas")
    val without = Fixture(Vector(Photos, SignUp))
    without.run() shouldBe Outcome.Done
    without.text("notes.txt") should not include "replicas"
  }

  "A name typed with a prefix" should "be read by what the register's wikis call user pages" in {
    val fixture = Fixture(Vector(Photos, SignUp, Listed))
    fixture.file("guests.txt", "Користувачка:exampleSigner", "КОРИСТУВАЧ : Guest"): Unit
    val excluded = fixture.file("not-people.txt", "Користувач:ExampleUploader")
    fixture.run(fixture.options.copy(notPeople = Some(excluded))) shouldBe Outcome.Done
    val people = fixture.text("local/people.tsv")
    people should include("\tExampleSigner\t")
    people should include("\tGuest\t")
    people should not include "ExampleUploader"
    people should not include ":"
    fixture.text("notes.txt") should not include NamesOfWikis
    fixture.reads.calls.count(_ == Call.UserPages(Wikipedia)) shouldBe 1
    // A person sees what is waited for before the activities are told.
    fixture.events.take(2) match
      case Vector(RunEvent.AskingUserPages, RunEvent.Begun(_, _)) => succeed
      case others                                                 => fail(s"told: $others")
  }

  it should "stay as typed, and be told without its name, when no wiki knows the prefix" in {
    val fixture = Fixture(Vector(Photos, SignUp, Listed, Lost))
    fixture.file("guests.txt", "Benutzer:Guest", "2001:db8::1", "User:Other"): Unit
    fixture.run() shouldBe Outcome.Incomplete
    val notes = fixture.text("notes.txt")
    notes should include(NamesOfWikis)
    notes should include("in decisions: 1.\n")
    notes should include(s"their user pages: $Broken. ")
    notes should not include "Guest"
    fixture.text("local/people.tsv") should include("\tBenutzer:Guest\t")
    fixture.events should contain(RunEvent.NamesAsWritten(PrefixesLeft(1, Vector(Broken))))
  }

  it should "make no wiki be asked when no name has one" in {
    val fixture = Fixture(Vector(Photos, SignUp, Listed))
    fixture.file("guests.txt", "Guest", "User:Other", "2001:db8::1"): Unit
    fixture.run() shouldBe Outcome.Done
    fixture.reads.calls.collect { case Call.UserPages(wiki) => wiki } shouldBe empty
    fixture.events should not contain RunEvent.AskingUserPages
  }

  it should "refuse decisions that contradict one another once it is read" in {
    val fixture = Fixture(Vector(Photos, SignUp))
    val decisions = fixture.file(
      "decisions.tsv",
      Kept,
      "photos\tnew\tExampleSigner\tcount\t",
      "photos\tnew\tКористувач:ExampleSigner\tleave-out\t"
    )
    val errors = refused(fixture.run(fixture.options.copy(decisions = Some(decisions))))
    errors.map(_.file) shouldBe Vector("decisions.tsv")
    fixture.events shouldBe RunEvent.AskingUserPages +: errors.map(RunEvent.DecisionsDiffer(_))
    val message = errors.map(_.message).mkString
    message should include("photos")
    message should not include "ExampleSigner"
    Files.exists(fixture.out) shouldBe false
  }

  it should "leave a decision in the report's folder known to the next run" in {
    val fixture = Fixture(Vector(Photos, SignUp))
    val own = differencesOf(fixture.out)
    Files.createDirectories(own.getParent): Unit
    write(own, Vector(Kept, "photos\tnew\tКористувач:ExampleSigner\tcount\tasked")): Unit
    val options = fixture.options.copy(decisions = Some(own))
    fixture.run(options) shouldBe Outcome.Done
    fixture.events.collect { case RunEvent.DecisionsKept(name) => name } shouldBe empty
    val counted = ujson.read(fixture.text("report.json"))("from").obj.view.mapValues(_.str).toMap
    Fingerprint.changed(Fingerprint.of(options), counted) shouldBe empty
    val written = fixture.text("local/differences.tsv")
    written should include("photos\tnew\tExampleSigner\t")
    written should not include "Користувач"
  }

  "A check" should "give the problems a run refuses with, by whole path, and write nothing" in {
    val fixture = Fixture(Vector(row("photos", Commons, "categry", "Example photos")))
    val found = Engine.check(fixture.options)
    found.map(_.file).distinct shouldBe Vector(fixture.options.register.toString)
    found.map(_.line) shouldBe Vector(Some(2L))
    Files.exists(fixture.out) shouldBe false
    Files.exists(fixture.options.cache) shouldBe false
    fixture.run() shouldBe Outcome.Refused(found.map(_.copy(file = "activities.tsv")))
  }

  it should "tell a row whose accounts cannot be a file's name" in {
    val fixture = Fixture(Seq(Photos, row("contest", "", "accounts", "a\u0000b")))
    val found = Engine.check(fixture.options)
    found.map(of => (of.file, of.line, of.column)) shouldBe
      Vector((fixture.options.register.toString, Some(3L), Some("value")))
  }

  it should "say that the names that are not people are not UTF-8 text" in {
    val fixture = Fixture(Seq(Photos))
    val names = fixture.dir.resolve("not-people.txt")
    Files.write(names, "\uFEFFМузей\n".getBytes(UTF_16LE)): Unit
    Engine.check(fixture.options.copy(notPeople = Some(names))) shouldBe Vector(
      ReadError(
        names.toString,
        None,
        None,
        "the file is not UTF-8 text: save it as UTF-8, for example in a text editor"
      )
    )
  }

  it should "give none for files that a run takes" in {
    val fixture = Fixture(Seq(Photos, SignUp, Typed))
    val yearly = fixture.yearly
    Engine.check(fixture.options) shouldBe empty
    Engine.check(yearly) shouldBe empty
    Files.exists(fixture.out) shouldBe false
    fixture.run(yearly) shouldBe Outcome.Done
  }

  private def data(fixture: Fixture): ReportData =
    ReportData.read(fixture.text("report.json")).get

  "A run" should "write its report as data too, with the year only when given its files" in {
    val fixture = Fixture(Seq(Photos, SignUp, Typed))
    fixture.run() shouldBe Outcome.Done
    val alone = data(fixture)
    alone.whole shouldBe None
    alone.activities.map(_.id) shouldBe Vector("photos")
    alone.keptAnswers shouldBe false
    alone.countedOn shouldBe Now
    alone.from shouldBe Fingerprint.of(fixture.options)
    fixture.told.mkString should not include "report.json"

    val kept = fixture.yearly.copy(keep = true)
    fixture.run(kept) shouldBe Outcome.Done
    data(fixture).keptAnswers shouldBe true
    data(fixture).whole.flatMap(_.day) shouldBe Some(152)
    data(fixture).whole.map(_.targets.map(_.reached.value)) shouldBe Some(Vector(Some(1)))
  }

  it should "take the fingerprint before it asks the wikis" in {
    val edit = AtomicBoolean()
    val changed = "rule\tvalue\n"
    val fixture = Fixture(
      Seq(Photos),
      (out, line) =>
        if edit.get && line == "photos: counted" then
          Files.writeString(out.resolveSibling("rules.tsv"), changed): Unit
    )
    val options = compareRules(fixture)
    val before = Fingerprint.of(options)
    edit.set(true)
    fixture.run(options) shouldBe Outcome.Done
    data(fixture).from shouldBe before
    Fingerprint.changed(Fingerprint.of(options), before) shouldBe Vector("rules")
  }

  it should "read the names that are not people from a pipe, which holds them once" in {
    def figures(names: Fixture => Option[Path])(run: (Fixture, Options) => Outcome): String =
      val fixture = Fixture(Seq(Photos))
      run(fixture, fixture.options.copy(notPeople = names(fixture))) shouldBe Outcome.Done
      fixture.text(Figures)
    val tool = "ExampleUploader"
    val without = figures(_ => None)(_.run(_))
    val listed = figures(fixture => Some(fixture.file("tools.txt", tool)))(_.run(_))
    listed should not be without
    figures(fixture => Some(pipe(fixture.dir.resolve("tools"))))((fixture, options) =>
      feeding(options.notPeople.get, tool)(())(fixture.run(options))
    ) shouldBe listed
  }

  it should "tell in the data an activity that failed, by its code, and one not begun" in {
    val later = dated("later", "2025-07-01", "2025-07-02")
    val fixture = Fixture(Seq(Lost, Photos, later))
    fixture.run() shouldBe Outcome.Incomplete
    data(fixture).notCounted shouldBe Vector(
      NotCountedData("lost", "lost name", Some("IOException"), Some(FailureKind.Other)),
      NotCountedData("later", "later name", None, None)
    )
    data(fixture).activities.map(_.id) shouldBe Vector("photos")
  }

  it should "write the four files" in {
    val fixture = Fixture(Seq(Photos, SignUp, Typed))
    fixture.run() shouldBe Outcome.Done
    fixture.text(Figures).linesIterator.toVector shouldBe Vector(
      "activity\tname\tprogramme\tstart\tend\twithin\tfinal\tparticipants\teditors\tnew_editors" +
        "\treturning_editors\tnon_editors\torganisers\tpartnerships\tfiles\ttyped",
      "photos\tphotos name\tcontests\t2025-03-10\t2025-03-20\t\tyes\t2\t1\t1\t0\t1\t3\t" +
        "\t1\torganisers=3"
    )
    fixture.text("local/people.tsv").linesIterator.toVector shouldBe Vector(
      "activity\taccount\tcounts_as",
      "photos\tExampleSigner\tnon_editors",
      "photos\tExampleUploader\tnew_editors"
    )
    val notes = fixture.text("notes.txt")
    notes should include("Counted on 2025-06-01T12:00:00Z")
    notes should include("The oldest answer used was read on 2025-06-01T12:00:00Z")
    notes should include("photo-person = uploader")
    notes should include("photos: photos name")
    notes should include("Decisions applied: 0")
    notes should include(
      "Accounts that signed up and made no article, file or tagged edit that counts: 1"
    )
    notes should not include "incomplete"
  }

  it should "tell every problem of every input file, by its name, and ask no wiki" in {
    val fixture = Fixture(Seq(row("photos", "", "category", "Example photos")))
    val rules = fixture.file("rules.tsv", "rule\tvalue\tscope", "new\tnever\tphotos")
    val decisions = fixture.file(
      "decisions.tsv",
      "activity\trule\taccount\tdecision",
      "photos\tnew\tExampleUser\tmaybe"
    )
    val options = fixture.options.copy(
      rules = Some(rules),
      decisions = Some(decisions),
      notPeople = Some(fixture.dir.resolve("missing.txt"))
    )
    val errors = refused(fixture.run(options))
    errors.map(_.file) shouldBe
      Vector("activities.tsv", "rules.tsv", "decisions.tsv", "missing.txt")
    fixture.told shouldBe errors.map(_.text)
    fixture.told.mkString should not include fixture.dir.toString
    fixture.reads.calls shouldBe empty
    Files.exists(fixture.out) shouldBe false
    Files.exists(fixture.options.cache) shouldBe false
  }

  it should "check the rules' scopes against the register, when it reads" in {
    val fixture = Fixture(Seq(Photos))
    val rules = fixture.file("rules.tsv", "rule\tvalue\tscope", "new\twiki:1\tabsent")
    val errors = refused(fixture.run(fixture.options.copy(rules = Some(rules))))
    errors.map(_.column) shouldBe Vector(Some("scope"))
  }

  it should "refuse a year without activities" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run(fixture.options.copy(year = 2024)) shouldBe a[Outcome.Refused]
    Files.exists(fixture.out) shouldBe false
  }

  it should "refuse a report folder that is a file" in {
    val fixture = Fixture(Seq(Photos))
    val file = fixture.file("report", "kept")
    fixture.run() shouldBe a[Outcome.Refused]
    Files.readString(file) shouldBe "kept\n"
    fixture.reads.calls shouldBe empty
  }

  /** A run is refused over the file `name` alone, asking no wiki, and `file` is as it was. */
  private def keeps(fixture: Fixture, options: Options, file: Path, name: String): Unit =
    val before = Files.readString(file)
    refused(fixture.run(options)).map(error => error.file -> error.message) shouldBe Vector(
      name -> "the run would write its report over this file: choose another --out"
    )
    fixture.reads.calls shouldBe empty
    Files.readString(file) shouldBe before

  it should "leave a register beside its report, both in one folder" in {
    val fixture = Fixture(Seq(Photos))
    val before = Files.readString(fixture.options.register)
    fixture.run(fixture.options.copy(out = fixture.dir)) shouldBe Outcome.Done
    Files.readString(fixture.options.register) shouldBe before
    Files.exists(fixture.dir.resolve(Figures)) shouldBe true
  }

  it should "refuse to write its report over the register, by a link or another path too" in {
    val fixture = Fixture(Seq(Photos))
    val register = Files.copy(fixture.options.register, fixture.dir.resolve(Figures))
    val there = fixture.options.copy(out = fixture.dir)
    keeps(fixture, there.copy(register = register), register, Figures)

    val link = Files.createSymbolicLink(fixture.dir.resolve("linked.tsv"), register)
    keeps(fixture, there.copy(register = link), register, "linked.tsv")

    val around = fixture.dir.resolve("around")
    Files.createDirectory(around)
    val out = around.resolve("..")
    keeps(fixture, there.copy(register = register, out = out), register, Figures)
    val folder = Files.createSymbolicLink(fixture.dir.resolve("folder"), fixture.dir)
    keeps(fixture, there.copy(register = register, out = folder), register, Figures)
  }

  it should "refuse to write its report over any other input" in {
    val fixture = Fixture(Seq(Photos))
    val out = fixture.dir
    val here = fixture.options.copy(out = out)
    val notes = fixture.file("notes.txt", "rule\tvalue", "new\twiki:1")
    keeps(fixture, here.copy(rules = Some(notes)), notes, "notes.txt")
    keeps(fixture, here.copy(notPeople = Some(notes)), notes, "notes.txt")
    write(notes, Seq(Kept))
    keeps(fixture, here.copy(decisions = Some(notes)), notes, "notes.txt")

    val data = fixture.file("report.json", "ExampleUser")
    keeps(fixture, here.copy(notPeople = Some(data)), data, "report.json")

    write(notes, Seq("ExampleUser"))
    val guests = "guests\tGuests\tcontests\t2024-03-10\t2024-03-20\t\taccounts\tnotes.txt\t\t\t"
    val register = fixture.file("guests.tsv", Header, Photos, guests)
    keeps(fixture, here.copy(register = register), notes, "notes.txt")
  }

  it should "name an activity that fails, count the others and say incomplete everywhere" in {
    val fixture = Fixture(Seq(Lost, Photos))
    fixture.run() shouldBe Outcome.Incomplete
    fixture.told should contain("lost: not counted: IOException")
    fixture.told.mkString should not include "cannot be read"
    for name <- Written do
      fixture.text(name).linesIterator.next() shouldBe "# incomplete: not counted: lost"
    fixture.text("notes.txt") should include("Not counted: IOException")
    fixture.text(Figures) should include("\nphotos\t")
    data(fixture).completeness shouldBe Completeness.CountAgain
  }

  it should "tell in the data whose editors could not be followed, and end incomplete" in {
    val dates = "2024-05-01\t2024-05-02"
    val older = s"older\tOlder\tcontests\t$dates\t$Broken\tcategory\tOf older\t\tyes\t"
    val fixture = Fixture(Seq(older, Photos))
    fixture.run() shouldBe Outcome.Incomplete
    data(fixture).notCounted shouldBe empty
    data(fixture).notFollowed shouldBe
      Vector(NotCountedData("older", "Older", Some("IOException"), Some(FailureKind.Other)))
    data(fixture).completeness shouldBe Completeness.CountAgain
  }

  it should "not count an activity whose hashtag tool is down, and count the others" in {
    val fixture = Fixture(Seq(row("week", Wikipedia, "hashtag", "#ExampleWeek"), Photos))
    fixture.run() shouldBe Outcome.Incomplete
    fixture.told should contain("week: not counted: HashtagToolNotAnswering(502)")
    fixture.text("notes.txt") should include("Not counted: HashtagToolNotAnswering(502)")
    fixture.text(Figures) should (include("\nphotos\t") and not include "\nweek\t")
  }

  it should "tell once, before any count, the activities that are to be counted" in {
    val later = "later\tLater\tcontests\t2025-07-01\t2025-07-02\t\ttyped\t1\tfiles\t\t"
    val fixture = Fixture(Seq(later, Photos))
    fixture.run() shouldBe Outcome.Done
    val events = fixture.events
    events.collect { case begun: RunEvent.Begun => begun } shouldBe
      Vector(
        RunEvent.Begun(Vector(BegunActivity("photos", "photos name", "contests")), Vector.empty)
      )
    events.indexWhere(_.isInstanceOf[RunEvent.Begun]) should be <
      events.indexWhere(_.isInstanceOf[RunEvent.Counted])
  }

  it should "tell its stages, then each as it begins, and what is counted in turn" in {
    val fixture = Fixture(Seq(Photos, Lost, row("more", Commons, "category", "Example photos")))
    fixture.run() shouldBe Outcome.Incomplete
    val stages = Vector(RunStage.Counting, RunStage.Writing)
    fixture.events.collect { case RunEvent.Stages(all) => all } shouldBe Vector(stages)
    fixture.events.collect { case begun: RunEvent.StageBegun => begun } shouldBe Vector(
      YearEvents.StageBegun(
        RunStage.Counting,
        Vector(Vector("lost"), Vector("photos", "more"))
      )
    )
    val ofPhotos = fixture.events.collect {
      case RunEvent.ActivityBegun(of)    => s"${of.activity} begun"
      case RunEvent.Counted(id, _, _)    => s"$id counted"
      case RunEvent.NotCounted(id, _)    => s"$id not counted"
      case RunEvent.ActivitySteps(of, _) => s"${of.activity} steps"
    }
    ofPhotos.filter(_.startsWith("lost")) shouldBe
      Vector("lost begun", "lost steps", "lost not counted")
    val inTurn = ofPhotos.filterNot(_.startsWith("lost"))
    inTurn.distinct shouldBe Vector(
      "photos begun",
      "photos steps",
      "photos counted",
      "more begun",
      "more steps",
      "more counted"
    )
  }

  /** What `fixture` told of the sizes, with the stages begun before that. */
  private def sizesTold(fixture: Fixture): Vector[(Map[String, Int], Int)] =
    val events = fixture.events
    events.zipWithIndex.collect { case (RunEvent.SizesKnown(things), at) =>
      things -> events.take(at).count(_.isInstanceOf[RunEvent.StageBegun])
    }

  private def sizesAsked(fixture: Fixture): Set[Call] =
    fixture.reads.calls.collect { case call: Call.CategorySizes => call }.toSet

  it should "ask for the sizes of all categories before any activity is read" in {
    val more = row("more", Commons, "category", "Example photos")
    val rows = Seq(Photos, SignUp, more, row("gone", Commons, "category", "Gone"))
    val fixture = Fixture(rows)
    fixture.run() shouldBe Outcome.Done
    sizesTold(fixture) shouldBe Vector(Map("photos" -> 1, "more" -> 1) -> 0)
    val asked = Call.CategorySizes(Commons, Vector("Example photos", "Gone"))
    withClue("one question for each wiki: ")(sizesAsked(fixture) shouldBe Set(asked))
    fixture.reads.calls.head shouldBe asked
    fixture.run() shouldBe Outcome.Done
    withClue("the answers are kept: ")(fixture.reads.calls.count(_ == asked) shouldBe 1)
  }

  it should "count the same without the sizes of a wiki that does not answer" in {
    val fixture = Fixture(Seq(Photos, Lost))
    fixture.run() shouldBe Outcome.Incomplete
    sizesTold(fixture) shouldBe Vector(Map("photos" -> 1) -> 0)
    fixture.told.filter(_.startsWith("lost")) should have size 1
    fixture.text(Figures) should include("\nphotos\t")
  }

  it should "end at a stop while it asks for the sizes" in {
    val fixture = Fixture(Seq(Lost))
    val stopped = FakeReads(
      broken = Some(Broken),
      failure = _ => IOException(InterruptedException())
    )
    an[IOException] should be thrownBy fixture.run(over = stopped)
    stopped.calls shouldBe Vector(Call.CategorySizes(Broken, Vector("Example articles")))
  }

  it should "tell a size that is of some rows only as the least, before it" in {
    val more = row("more", Commons, "category", "Example photos")
    val fixture = Fixture(Seq(Photos, SignUp, more))
    fixture.run() shouldBe Outcome.Done
    val events = fixture.events
    withClue("the page of those who signed up tells no size: ")(
      events.collect { case RunEvent.SizesInPart(of) => of } shouldBe Vector(Set("photos"))
    )
    events.indexWhere(_.isInstanceOf[RunEvent.SizesInPart]) should be <
      events.indexWhere(_.isInstanceOf[RunEvent.SizesKnown])
  }

  it should "tell with the sizes which activities are counted in turn" in {
    val fixture = Fixture(Seq(Photos, Lost, row("more", Commons, "category", "Example photos")))
    fixture.run() shouldBe Outcome.Incomplete
    val events = fixture.events
    events.collect { case RunEvent.InTurn(groups) => groups.map(_.map(_.activity)) } shouldBe
      Vector(Vector(Vector("lost"), Vector("photos", "more")))
    events.indexWhere(_.isInstanceOf[RunEvent.InTurn]) should be <
      events.indexWhere(_.isInstanceOf[RunEvent.SizesKnown])
  }

  /** `reads`, but for the sizes of the categories of `wiki`: that question waits until `open` is,
    * having told `asked`, and tells `ended` when it is interrupted meanwhile.
    */
  private final class SlowSizes(reads: Wikis, wiki: String) extends Wikis:
    val asked: CountDownLatch = CountDownLatch(1)
    val open: CountDownLatch = CountDownLatch(1)
    val ended: CountDownLatch = CountDownLatch(1)

    def apply(of: String): WikiReads =
      val inner = reads(of)
      if of != wiki then inner
      else
        new WikiReads:
          export inner.{categorySizes as _, *}
          def categorySizes(titles: Vector[String]): Map[String, CategorySize] =
            asked.countDown()
            try open.await()
            catch
              case stopped: InterruptedException =>
                ended.countDown()
                throw stopped
            inner.categorySizes(titles)

    export reads.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}

  private val LimitSeconds = 20L

  private def reached(gate: CountDownLatch): Boolean = gate.await(LimitSeconds, TimeUnit.SECONDS)

  /** A run of the register of `fixture` over `wikis` on a thread of its own, which waits so long
    * for the sizes and gives each event to `tell`.
    */
  private final class Running(fixture: Fixture, wikis: Wikis, patience: Option[Duration])(
      tell: RunEvent => Unit
  ):
    private val heard = ConcurrentLinkedQueue[RunEvent]()
    private val result = AtomicReference(Option.empty[Either[Throwable, Outcome]])
    val over: CountDownLatch = CountDownLatch(1)
    val thread: Thread = Thread.ofVirtual.start { () =>
      val files = HistorySite(Map.empty).files(fixture.dir.resolve("history"))
      val history = HistorySource(files, _ => ())
      def told(event: RunEvent): Unit =
        heard.add(event): Unit
        tell(event)
      val engine = Engine(wikis, history, told, () => Now, patience, None)
      // Of any kind, an interrupt too: the spec reads how it ended.
      try result.set(Some(Right(engine.run(fixture.options))))
      catch case error: Throwable => result.set(Some(Left(error)))
      finally over.countDown()
    }

    def events: Vector[RunEvent] = heard.asScala.toVector

    /** How it ended, when it has. */
    def ended: Option[Either[Throwable, Outcome]] =
      reached(over): Unit
      result.get

  private def sizesOf(events: Vector[RunEvent]): Vector[(Map[String, Int], Int)] =
    events.zipWithIndex.collect { case (RunEvent.SizesKnown(things), at) =>
      things -> events.take(at).count(_.isInstanceOf[RunEvent.StageBegun])
    }

  it should "not wait for the sizes of a wiki that does not answer, and end its question" in {
    val fixture = Fixture(Seq(Photos))
    val slow = SlowSizes(fixture.reads, Commons)
    try
      val run = Running(fixture, slow, Some(Duration.ZERO)) {
        // The run goes on once the wiki is being asked, so that the order is the same each time.
        case RunEvent.InTurn(_) => reached(slow.asked): Unit
        case _                  => ()
      }
      run.ended shouldBe Some(Right(Outcome.Done))
      sizesOf(run.events) shouldBe Vector(Map.empty -> 0)
      fixture.text(Figures) should include("\nphotos\t")
      withClue("the question is over with the run: ")(reached(slow.ended) shouldBe true)
    finally slow.open.countDown()
  }

  it should "ask for no sizes when nobody is shown how far it is" in {
    val fixture = Fixture(Seq(Photos))
    val run = Running(fixture, fixture.reads, None)(_ => ())
    run.ended shouldBe Some(Right(Outcome.Done))
    sizesAsked(fixture) shouldBe empty
    fixture.text(Figures) should include("\nphotos\t")
  }

  it should "take in the sizes that a wiki tells later, when they come" in {
    val fixture = Fixture(Seq(Photos))
    val slow = SlowSizes(fixture.reads, Commons)
    val came = CountDownLatch(1)
    try
      val run = Running(fixture, slow, Some(Duration.ZERO)) {
        case RunEvent.StageBegun(RunStage.Counting, _)      => slow.open.countDown()
        case RunEvent.SizesKnown(things) if things.nonEmpty => came.countDown()
        // The activity goes on once its size has come, so that the order is the same each time.
        case RunEvent.ActivityBegun(_) => reached(came): Unit
        case _                         => ()
      }
      run.ended shouldBe Some(Right(Outcome.Done))
      sizesOf(run.events) shouldBe Vector(Map.empty -> 0, Map("photos" -> 1) -> 1)
      val steps = run.events.collectFirst {
        case RunEvent.ActivitySteps(RunUnit("photos", _), steps) => steps
      }
      withClue("an activity that begins after them goes by them: ")(
        steps.flatMap(_.headOption) shouldBe
          Some(StepAt(ActivityStep.Lists, 0, Some(1), StepState.Doing))
      )
    finally
      slow.open.countDown()
      came.countDown()
  }

  it should "end the question about the sizes when it is stopped while it waits for them" in {
    val fixture = Fixture(Seq(Photos))
    val slow = SlowSizes(fixture.reads, Commons)
    try
      val run = Running(fixture, slow, Some(Duration.ofSeconds(LimitSeconds)))(_ => ())
      reached(slow.asked) shouldBe true
      run.thread.interrupt()
      run.ended.map(_.left.map(_.getClass)) shouldBe Some(Left(classOf[InterruptedException]))
      reached(slow.ended) shouldBe true
      run.events.collect { case begun: RunEvent.ActivityBegun => begun } shouldBe empty
    finally slow.open.countDown()
  }

  it should "tell, before it writes, how much was saved before and how much it asked" in {
    val fixture = Fixture(Seq(Photos, SignUp))
    def used(run: => Outcome): (Long, Long) =
      val before = fixture.events.size
      run shouldBe Outcome.Done
      val events = fixture.events.drop(before)
      events.indexWhere(_.isInstanceOf[RunEvent.AnswersUsed]) should be <
        events.indexOf(RunEvent.Writing)
      events.collect { case RunEvent.AnswersUsed(saved, asked) => (saved, asked) } match
        case Vector(one) => one
        case other       => fail(other.toString)
    val (saved, asked) = used(fixture.run())
    saved shouldBe 0
    asked should be > 0L
    used(fixture.run()) shouldBe (asked, 0L)
  }

  it should "tell of a counted activity the figures that the report has" in {
    val open = "open\tOpen\tcontests\t2025-05-20\t2025-06-10\t\ttyped\t5\torganisers\t\t"
    val contests = Map(Monuments -> page((2025, 61, 11)))
    val rows = Seq(Photos, SignUp, Typed, open, wlx("lost", "Commons:Lost"), wlx("won"))
    val fixture = Fixture(contests, rows*)
    fixture.run() shouldBe Outcome.Done
    val told = fixture.events.collect { case counted: RunEvent.Counted => counted }
    val report = ReportData.read(fixture.text("report.json")).get.activities
    told.map(of => of.activity -> of.figures).toMap shouldBe
      report.map(of => of.id -> of.figures).toMap
    told.map(of => of.activity -> of.marks).toMap shouldBe
      report.map(of => of.id -> of.marks).toMap
    report.filter(_.marks.contains(Mark.SoFar)).map(_.id) shouldBe Vector("open")
  }

  it should "tell that figures from a contest's page of before its end are not final" in {
    val early = Example.contestPage(1, Inside, (2025, 61, 11))
    val fixture = Fixture(Map(Monuments -> early), wlx("one"))
    fixture.run() shouldBe Outcome.Done
    fixture.events.collect { case of: RunEvent.Counted => of.marks } shouldBe
      Vector(Vector(Mark.SoFar))
  }

  it should "not count an activity that has not begun, and say so" in {
    val later = "later\tLater\tcontests\t2025-07-01\t2025-07-02\t" +
      s"$Wikipedia\tpeople-page\tExample sign-up\t\t\t"
    val fixture = Fixture(Seq(later, Photos))
    fixture.run() shouldBe Outcome.Done
    fixture.text(Figures) should not include "later"
    fixture.text("notes.txt") should include("Not begun yet, so not counted: later")
    fixture.reads.calls.collect { case call: Call.LinkedUsers => call } shouldBe empty
  }

  it should "keep a person's decisions and reasons when given its own differences" in {
    val fixture = Fixture(Seq(Photos))
    val options = compareRules(fixture)
    fixture.run(options) shouldBe Outcome.Done
    val differences = fixture.out.resolve("local/differences.tsv")
    val first = fixture.text("local/differences.tsv").linesIterator.toVector
    first should have size 3
    val decided = first.map(line =>
      if line.contains("\tExampleAuthor\t") then line.stripSuffix("\t\t") + "\tcount\twas there"
      else line
    )
    write(differences, decided)

    fixture.run(options.copy(decisions = Some(differences))) shouldBe Outcome.Done
    fixture.text("local/differences.tsv") should include("\tcount\twas there")
    fixture.text("notes.txt") should include("Decisions applied: 1")
    fixture.text("notes.txt") should include("editors 1 by uploader, 1 by author")
  }

  it should "refuse to write over decisions that it was not given" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run() shouldBe Outcome.Done
    val differences = write(
      fixture.out.resolve("local/differences.tsv"),
      Seq("activity\trule\taccount\tdecision\treason", "photos\tnew\tExampleUploader\t\tmine")
    )
    val errors = refused(fixture.run())
    errors.map(_.file) shouldBe Vector("differences.tsv")
    fixture.text("local/differences.tsv") should include("mine")
    fixture.run(fixture.options.copy(decisions = Some(differences))) shouldBe Outcome.Done
    fixture.text("local/differences.tsv") should include("mine")
  }

  it should "name no account outside local/, nor in a told line" in {
    val fixture = Fixture(Seq(Lost, Photos, SignUp))
    fixture.run(compareRules(fixture)) shouldBe Outcome.Incomplete
    val shared = Vector(Figures, "notes.txt", "report.json").map(fixture.text) ++ fixture.told
    for account <- Accounts; text <- shared do text should not include account
    val local = fixture.text("local/people.tsv") + fixture.text("local/differences.tsv")
    for account <- Accounts do local should include(account)
  }

  it should "take the names that are not people out of the count" in {
    val fixture = Fixture(Seq(Photos, SignUp))
    val notPeople = fixture.file("not-people.txt", "# a tool", "ExampleSigner")
    fixture.run(fixture.options.copy(notPeople = Some(notPeople))) shouldBe Outcome.Done
    fixture.text("local/people.tsv") should not include "ExampleSigner"
  }

  private val Yearly = Vector("report.wiki", "totals.tsv")

  it should "write the year's report too when given the affiliate's files, naming no account" in {
    val fixture = Fixture(Seq(Photos, SignUp, Typed))
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    fixture.text("report.wiki") should include("day 152 of 365")
    fixture.text("report.wiki") should include("| Files || whole affiliate || 2 || 1 || 50% ||")
    fixture.text("totals.tsv") should include("\tfiles\tcount\t1\t\t2\t2025\tno\tyes\tno")
    for
      name <- Written ++ Yearly :+ "report.json"; account <- Accounts
      if !name.startsWith("local/")
    do fixture.text(name) should not include account
  }

  it should "write no report of the year without them, and tell of an earlier one there" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run() shouldBe Outcome.Done
    for name <- Yearly do Files.exists(fixture.out.resolve(name)) shouldBe false
    fixture.told.mkString should not include "earlier run"

    fixture.run(fixture.yearly) shouldBe Outcome.Done
    val before = Yearly.map(fixture.text)
    fixture.run() shouldBe Outcome.Done
    fixture.told should contain(
      "report.wiki, totals.tsv: of an earlier run, as this one was given no programmes"
    )
    Yearly.map(fixture.text) shouldBe before
  }

  it should "say in the year's report too what was not counted, not begun and not over" in {
    val fixture = Fixture(
      Seq(
        Lost,
        Photos,
        dated("running", "2025-05-30", "2025-06-05"),
        dated("later", "2025-07-01", "2025-07-02")
      )
    )
    fixture.run(fixture.yearly) shouldBe Outcome.Incomplete
    fixture.text("totals.tsv").linesIterator.next() shouldBe "# incomplete: not counted: lost"
    val report = fixture.text("report.wiki")
    report should include("could not be counted: “lost name”.")
    report should include("or when the data used for them was made: “running name”.")
    report should include("have not begun yet: “later name”.")
  }

  it should "follow a part through the register, also by an activity of another year" in {
    val part = Photos.stripSuffix("\t") + "\tolder"
    val older = Photos
      .replace("photos\tphotos", "older\tolder")
      .replace("2025-", "2024-")
      .stripSuffix("\t") + "\twhole"
    val whole = Photos.replace("photos\tphotos", "whole\twhole")
    val fixture = Fixture(Seq(whole, older, part))
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    // One file and one editor, not two, in the sum of the activities.
    fixture.text("totals.tsv") should include("\teditors\tsum\t1\t")
  }

  it should "name an activity of another year that one is a part of" in {
    val older = row("older", Commons, "category", "Example photos").replace("2025-", "2024-")
    val fixture = Fixture(Seq(older, Photos.stripSuffix("\t") + "\tolder"))
    withClue("a part counts in the year of its whole, but by its own days: ") {
      fixture.run(fixture.yearly) shouldBe a[Outcome.Refused]
    }
    val byDays = fixture.file("by-days.tsv", "rule\tvalue", "year\tdays")
    fixture.run(fixture.yearly.copy(rules = Some(byDays))) shouldBe Outcome.Done
    val report = fixture.text("report.wiki")
    report should include("2025-03-20 || older name ||")
    report should include("is a part of “older name”")
  }

  it should "compare the rules before the decisions, and follow them in the figures" in {
    val fixture = Fixture(Seq(Photos))
    val decisions =
      fixture.file("decided.tsv", Kept, "photos\tphoto-person\tExampleUploader\tleave-out\t")
    val options = fixture.yearly.copy(
      rules = compareRules(fixture).rules,
      decisions = Some(decisions)
    )
    fixture.run(options) shouldBe Outcome.Done
    val report = fixture.text("report.wiki")
    report should include("| Editors || 0 || 0 || 0\n")
    report should include("|| Editors || 1: the account that uploaded it first || 1: ")
    report should include("before what people decided on the rule compared")
  }

  it should "tell the problems of the affiliate's files with the others, and ask no wiki" in {
    val fixture = Fixture(Seq(Photos, Typed.replace("photos\t\t\t", "x\tX\tabsent\t2025-03-10")))
    val good = fixture.yearly
    val unknown =
      Seq(Photos, Photos.replace("photos\tphotos", "x\tx").replace("contests", "absent"))
    val register = fixture.file("two.tsv", (Header +: unknown)*)
    val rules = fixture.file("rules.tsv", "rule\tvalue", "new\tnever")
    val errors = refused(fixture.run(good.copy(register = register, rules = Some(rules))))
    errors.map(error => (error.file, error.line, error.column)) shouldBe Vector(
      ("two.tsv", Some(3), Some("programme")),
      ("rules.tsv", Some(2), Some("value"))
    )
    fixture.file("targets.tsv", TargetHeader, "2025\tfiles\t\tmany\t")
    // A mistake in the targets hides none in the register: the programmes alone tell of it.
    refused(fixture.run(good.copy(register = register))).map(_.file) shouldBe
      Vector("two.tsv", "targets.tsv")
    fixture.reads.calls shouldBe empty
    Files.exists(fixture.out) shouldBe false
  }

  /** The options of `fixture` for targets of 2024 alone, compared with those of the year `of`. */
  private def withTargetsOf(fixture: Fixture, of: Option[Int]): Options =
    val options = fixture.yearly
    val file = fixture.file("targets.tsv", TargetHeader, "2024\tfiles\t\t2\t")
    withFiles(options, options.affiliate.get.copy(targets = Some(TargetsFile(file, of))))

  it should "use no targets of another year by itself, and say that there are none" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run(withTargetsOf(fixture, None)) shouldBe Outcome.Done
    fixture.text("report.wiki") should include("* There are no targets for 2025.\n")
    data(fixture).whole.map(_.targets) shouldBe Some(Vector.empty)
    data(fixture).from.keySet should not contain "targets-of"
  }

  it should "compare with the targets of another year when asked, and say of which" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run(withTargetsOf(fixture, Some(2024))) shouldBe Outcome.Done
    fixture.text("report.wiki") should include("== Totals against the targets of 2024 ==\n")
    fixture.text("totals.tsv") should include("\tfiles\tcount\t1\t\t2\t2024\tno\tyes\tno")
    data(fixture).whole.map(_.targets.flatMap(_.year)) shouldBe Some(Vector(2024))
    data(fixture).from.get("targets-of") shouldBe Some("2024")
  }

  it should "refuse a year chosen for its targets that has none, and ask no wiki" in {
    val fixture = Fixture(Seq(Photos))
    val chosen = withTargetsOf(fixture, Some(2023))
    refused(fixture.run(chosen)).map(_.text) shouldBe
      Vector("targets.tsv: there are no targets for 2023: the file has those for 2024")
    Engine.check(chosen).map(_.column) shouldBe Vector(Some("year"))
    fixture.reads.calls shouldBe empty
    Files.exists(fixture.out) shouldBe false
  }

  it should "not ask for the programme of an activity of another year" in {
    val older = Photos
      .replace("photos\tphotos", "older\tolder")
      .replace("2025-", "2024-")
      .replace("contests", "retired")
    val fixture = Fixture(Seq(Photos, older))
    fixture.run(fixture.yearly) shouldBe Outcome.Done
  }

  it should "refuse to write its report over the affiliate's files" in {
    val fixture = Fixture(Seq(Photos))
    val here = fixture.yearly.copy(out = fixture.dir)
    val files = here.affiliate.get
    val totals = Files.copy(files.programmes, fixture.dir.resolve("totals.tsv"))
    keeps(fixture, withFiles(here, files.copy(programmes = totals)), totals, "totals.tsv")
    val report = Files.copy(files.directions, fixture.dir.resolve("report.wiki"))
    keeps(fixture, withFiles(here, files.copy(directions = report)), report, "report.wiki")
    val notes = Files.copy(files.targets.get.file, fixture.dir.resolve("notes.txt"))
    keeps(
      fixture,
      withFiles(here, files.copy(targets = Some(TargetsFile(notes, None)))),
      notes,
      "notes.txt"
    )
    val link = Files.createSymbolicLink(fixture.dir.resolve("linked.tsv"), notes)
    keeps(
      fixture,
      withFiles(here, files.copy(targets = Some(TargetsFile(link, None)))),
      notes,
      "linked.tsv"
    )
  }

  private def withFiles(options: Options, files: AffiliateFiles): Options =
    options.copy(affiliate = Some(files))

  it should "refuse a register in the place of the year's totals, only when it writes them" in {
    val fixture = Fixture(Seq(Photos))
    val register = Files.copy(fixture.options.register, fixture.dir.resolve("totals.tsv"))
    val here = fixture.yearly.copy(out = fixture.dir, register = register)
    keeps(fixture, here, register, "totals.tsv")
    fixture.run(here.copy(affiliate = None)) shouldBe Outcome.Done
  }

  private val Counting = "photos\tnew\tExampleUploader\tcount\t"
  private val Leaving = "photos\tnew\tExampleUploader\tleave-out\t"
  private val Aside = "local/differences-before-20250601-120000.tsv"

  private def localFiles(fixture: Fixture): Vector[String] =
    Using.resource(Files.list(fixture.out.resolve("local")))(
      _.iterator.asScala.map(_.getFileName.toString).toVector.sorted
    )

  private val Usual = Vector("differences.tsv", "people.tsv")

  /** A run with a copy of the decisions that holds `rows`, apart from the report's folder. */
  private def withCopy(fixture: Fixture, rows: String*): Outcome =
    val copy = fixture.file("differences-2025.tsv", (Kept +: rows)*)
    fixture.run(fixture.options.copy(decisions = Some(copy)))

  it should "refuse when a stopped run left the decisions only in the file kept aside" in {
    val fixture = Fixture(Seq(Photos))
    withCopy(fixture, Counting) shouldBe Outcome.Done
    // As a run leaves it that is killed after it moved the file aside: an older one is there too.
    val aside = fixture.out.resolve(Aside)
    Files.move(differencesOf(fixture.out), aside)
    write(fixture.out.resolve("local/differences-before-20250501-120000-2.tsv"), Seq(Kept))
    val before = Files.readString(aside)

    val errors = refused(fixture.run())
    errors.map(_.file) shouldBe Vector("differences-before-20250601-120000.tsv")
    fixture.told.last should include("pass this file with --decisions")
    Files.readString(aside) shouldBe before
    Files.exists(differencesOf(fixture.out)) shouldBe false

    fixture.run(fixture.options.copy(decisions = Some(aside))) shouldBe Outcome.Done
    fixture.text("local/differences.tsv") should include("\tcount\t")
    withClue("the file is back, so the one aside stops nothing: ") {
      write(differencesOf(fixture.out), Seq(Kept))
      fixture.run() shouldBe Outcome.Done
    }
  }

  it should "look at the last file kept aside, and start when it holds no decision" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run() shouldBe Outcome.Done
    Files.delete(differencesOf(fixture.out))
    def aside(name: String, rows: String*) =
      write(fixture.out.resolve(s"local/differences-before-$name.tsv"), Kept +: rows)
    aside("20250601-120000-9", Counting)
    aside("20250601-120000-10")
    fixture.run() shouldBe Outcome.Done
    Files.delete(differencesOf(fixture.out))
    aside("20250601-120000-11", Leaving)
    refused(fixture.run()).map(_.file) shouldBe Vector("differences-before-20250601-120000-11.tsv")
  }

  it should "name the file kept aside when it could not be put back" in {
    Engine.unwritten(IOException("a path"), None).flatMap(_.line) shouldBe
      Vector("the report cannot be written: IOException")
    val last = LastNotMoved(TableWritten("local/differences-new.tsv", Some(Aside)), IOException())
    Engine.unwritten(last, None) shouldBe Vector(
      RunEvent.DifferencesChanged("local/differences-new.tsv"),
      RunEvent.SavedMeanwhile(Aside),
      RunEvent.NotWritten("IOException")
    )
    Engine
      .unwritten(NotPutBack(Aside, IOException("a path")), None)
      .flatMap(_.line) shouldBe Vector(
      "the report cannot be written: IOException",
      s"local/differences.tsv could not be put back: it is kept as $Aside"
    )
  }

  it should "tell of the copy kept aside when only the last file could not be moved" in {
    val table = TableWritten("local/differences.tsv", None)
    Engine.unwritten(LastNotMoved(table, IOException()), Some(Aside)) shouldBe Vector(
      RunEvent.DecisionsKept(Aside),
      RunEvent.NotWritten("IOException")
    )
  }

  it should "not tell of the copy when the differences were not replaced" in {
    Engine.unwritten(IOException(), Some(Aside)) shouldBe Vector(
      RunEvent.NotWritten("IOException")
    )
    val fixture = Fixture(Seq(Photos))
    withCopy(fixture, Counting) shouldBe Outcome.Done
    val first = fixture.text("local/differences.tsv")
    // Found before any file is replaced.
    Files.delete(fixture.out.resolve("report.json"))
    Files.createDirectory(fixture.out.resolve("report.json"))
    withCopy(fixture, Leaving) shouldBe Outcome.Incomplete
    fixture.text("local/differences.tsv") shouldBe first
    fixture.text(Aside) shouldBe first
    fixture.events.collect { case kept: RunEvent.DecisionsKept => kept } shouldBe empty
  }

  it should "tell of the copy once when a run cannot move report.json alone" in {
    val dir = folder()
    val armed = AtomicBoolean()
    val report = AtomicReference[Path]()
    def blockReport(): Unit =
      Files.delete(report.get)
      Files.createDirectory(report.get)
      Files.writeString(report.get.resolve("in-the-way"), ""): Unit
    feedingOnceMade(dir.resolve("feed"))(blockReport()) { make =>
      val fixture = Fixture(
        Seq(Photos),
        (out, line) =>
          if armed.get && line == "writing the report" then
            // The run has read the differences and kept its copy: it now reads them once more,
            // when the other files are in place and only report.json is still to be moved.
            val differences = differencesOf(out)
            val text = Files.readString(differences, UTF_8)
            Files.delete(differences)
            make(differences, text)
      )
      withCopy(fixture, Counting) shouldBe Outcome.Done
      val first = fixture.text("local/differences.tsv")
      report.set(fixture.out.resolve("report.json"))
      val before = fixture.events.size
      armed.set(true)
      withCopy(fixture, Leaving) shouldBe Outcome.Incomplete

      val second = fixture.events.drop(before)
      second.collect { case RunEvent.DecisionsKept(aside) => aside } shouldBe Vector(Aside)
      second.collect { case RunEvent.NotWritten(_) => () } should have size 1
      fixture.text(Aside) shouldBe first
      fixture.text("local/differences.tsv") should include("leave-out")
    }
  }

  private def saysKept(fixture: Fixture, name: String): Unit =
    fixture.told should contain(
      "local/differences.tsv held decisions or notes that this run does not have as they " +
        s"were: it is kept as $name"
    )
    fixture.text("notes.txt") should include(
      s"The earlier local/differences.tsv held decisions or notes that this run does not have " +
        s"as they were. It is kept as $name."
    )
    fixture.text("notes.txt") should not include "ExampleUploader"

  it should "take a verdict changed in a separate copy, keeping the old file beside" in {
    val fixture = Fixture(Seq(Photos))
    withCopy(fixture, Counting) shouldBe Outcome.Done
    localFiles(fixture) shouldBe Usual
    val first = fixture.text("local/differences.tsv")

    withCopy(fixture, Leaving) shouldBe Outcome.Done
    fixture.text("local/differences.tsv") should include("leave-out")
    fixture.text(Aside) shouldBe first
    saysKept(fixture, Aside)
  }

  it should "take a decision withdrawn in the copy, never writing over a file kept before" in {
    val fixture = Fixture(Seq(Photos))
    withCopy(fixture, Counting) shouldBe Outcome.Done
    val first = fixture.text("local/differences.tsv")

    withCopy(fixture) shouldBe Outcome.Done
    fixture.text("local/differences.tsv") should not include "ExampleUploader"
    fixture.text(Aside) shouldBe first

    withCopy(fixture, Leaving) shouldBe Outcome.Done
    // Nothing was lost by that run: the folder's file held no decision.
    localFiles(fixture) shouldBe (Aside.stripPrefix("local/") +: Usual)
    withCopy(fixture, Counting) shouldBe Outcome.Done
    val second = "local/differences-before-20250601-120000-2.tsv"
    fixture.text(second) should include("leave-out")
    fixture.text(Aside) shouldBe first
    saysKept(fixture, second)
  }

  it should "keep the folder's file beside when an unrelated older file is given" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run() shouldBe Outcome.Done
    write(differencesOf(fixture.out), Seq(Kept, Counting))
    withCopy(fixture, "photos\tnew\tExampleAuthor\t\tfrom last year") shouldBe Outcome.Done
    fixture.text(Aside) shouldBe s"$Kept\n$Counting\n"
    fixture.text("local/differences.tsv") should include("from last year")
    saysKept(fixture, Aside)
  }

  it should "keep a folder's file that cannot be read beside, when decisions are given" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run() shouldBe Outcome.Done
    write(differencesOf(fixture.out), Seq("something else"))
    withCopy(fixture, Counting) shouldBe Outcome.Done
    fixture.text(Aside) shouldBe "something else\n"
  }

  it should "keep nothing beside when given the folder's own file" in {
    val fixture = Fixture(Seq(Photos))
    withCopy(fixture, Counting) shouldBe Outcome.Done
    val own = write(differencesOf(fixture.out), Seq(Kept))
    fixture.run(fixture.options.copy(decisions = Some(own))) shouldBe Outcome.Done
    fixture.text("local/differences.tsv") should not include "ExampleUploader"
    localFiles(fixture) shouldBe Usual
    fixture.text("notes.txt") should not include "earlier local"
  }

  it should "keep a differences.tsv that changed during the run, and write beside it" in {
    val edited = Vector(Kept, "photos\tnew\tExampleUploader\tcount\twritten meanwhile")
    val edit = AtomicBoolean()
    val fixture = Fixture(
      Seq(Photos),
      (out, line) =>
        if edit.get && line == "photos: counted" then write(differencesOf(out), edited): Unit
    )
    fixture.run() shouldBe Outcome.Done
    edit.set(true)
    fixture.run() shouldBe Outcome.Done
    fixture.text("local/differences.tsv") shouldBe edited.map(_ + "\n").mkString
    fixture.text("local/differences-new.tsv") should startWith("activity\trule\taccount\tvalue")
    fixture.told should contain(
      "local/differences.tsv changed during the run: it is kept as it is, " +
        "and the new table is local/differences-new.tsv"
    )

    write(fixture.out.resolve("local/differences-new.tsv"), Seq("a person's own"))
    write(differencesOf(fixture.out), Vector(Kept))
    fixture.run() shouldBe Outcome.Done
    fixture.text("local/differences-new.tsv") shouldBe "a person's own\n"
    fixture.text("local/differences-new-2.tsv") should startWith("activity\trule")
  }

  it should "keep beside what a person saves while the report is being written" in {
    val saved = Vector(Kept, "photos\tnew\tExampleUploader\tcount\tsaved at the last moment")
    val edit = AtomicBoolean()
    val fixture = Fixture(
      Seq(Photos),
      (out, line) =>
        if edit.get && RunEvent.Writing.line.contains(line) then
          write(differencesOf(out), saved): Unit
    )
    fixture.run() shouldBe Outcome.Done
    edit.set(true)
    fixture.run() shouldBe Outcome.Done
    fixture.text("local/differences.tsv") should startWith("activity\trule\taccount\tvalue")
    fixture.text(Aside) shouldBe saved.map(_ + "\n").mkString
    fixture.told should contain(
      "local/differences.tsv was saved while the report was being written: what was saved is " +
        s"kept as $Aside"
    )
    localFiles(fixture) shouldBe (Aside.stripPrefix("local/") +: Usual)
  }

  it should "keep a file changed during the run also when decisions are given" in {
    val meanwhile = Vector(Kept, "photos\tnew\tExampleUploader\t\twritten meanwhile")
    val edit = AtomicBoolean()
    val fixture = Fixture(
      Seq(Photos),
      (out, line) =>
        if edit.get && line == "photos: counted" then write(differencesOf(out), meanwhile): Unit
    )
    withCopy(fixture, Counting) shouldBe Outcome.Done
    edit.set(true)
    withCopy(fixture, Leaving) shouldBe Outcome.Done
    fixture.text("local/differences.tsv") shouldBe meanwhile.map(_ + "\n").mkString
    fixture.text("local/differences-new.tsv") should include("leave-out")
    localFiles(fixture) shouldBe ("differences-new.tsv" +: Usual)
  }

  private def dated(id: String, start: String, end: String): String =
    s"$id\t$id name\tcontests\t$start\t$end\t$Wikipedia\tpeople-page\tExample sign-up\t\t\t"

  /** The column `final` of each activity. */
  private def finals(fixture: Fixture): Vector[String] =
    val rows = fixture.text(Figures).linesIterator.map(_.split("\t", -1).toVector).toVector
    rows.tail.map(_(rows.head.indexOf("final")))

  private def finalOf(fixture: Fixture): String = finals(fixture).head

  it should "say that an activity still running is not final" in {
    val fixture = Fixture(Seq(dated("running", "2025-05-30", "2025-06-05")))
    fixture.run() shouldBe Outcome.Done
    finalOf(fixture) shouldBe "no"
    fixture.text("notes.txt") should include(
      "- Not final: it ends on 2025-06-05, and the oldest answer used for it was read on " +
        "2025-06-01T12:00:00Z."
    )
  }

  it should "say so too of one counted from an answer read while it ran" in {
    val fixture = Fixture(Seq(dated("ended", "2025-05-30", "2025-06-01")))
    fixture.run(at = Now) shouldBe Outcome.Done
    fixture.run(at = Instant.parse("2025-06-02T06:00:00Z")) shouldBe Outcome.Done
    finalOf(fixture) shouldBe "no"
    fixture.text("notes.txt") should include("Counted on 2025-06-02T06:00:00Z")
    fixture.text("notes.txt") should include(
      "- Not final: it ends on 2025-06-01, and the oldest answer used for it was read on " +
        "2025-06-01T12:00:00Z."
    )
  }

  it should "tell for each of two ended activities whether its own answers were read while it ran" in {
    val signUp = dated("sign-up", "2025-05-30", "2025-06-01")
    val photos = Photos.replace("2025-03-20", "2025-06-01")
    val fixture = Fixture(Seq(signUp))
    fixture.run(at = Now) shouldBe Outcome.Done
    val both = fixture.options.copy(register = fixture.file("both.tsv", Header, signUp, photos))
    fixture.run(both, Instant.parse("2025-06-02T06:00:00Z")) shouldBe Outcome.Done
    finals(fixture) shouldBe Vector("no", "yes")
    fixture.text("notes.txt").split("Not final") should have size 2
  }

  it should "call final an ended activity counted afresh, beside one that is not" in {
    val fixture = Fixture(
      Seq(
        dated("ended", "2025-03-10", "2025-03-20"),
        dated("running", "2025-05-30", "2025-06-05")
      )
    )
    fixture.run() shouldBe Outcome.Done
    finalOf(fixture) shouldBe "yes"
    fixture.text("notes.txt").split("Not final") should have size 2
  }

  it should "leave the new and the returning empty where editors were typed without the new" in {
    val editors = "photos\t\t\t\t\t\ttyped\t5\teditors\t\t"
    val fixture = Fixture(Seq(Photos, editors, dated("signed", "2025-03-10", "2025-03-20")))
    fixture.run() shouldBe Outcome.Done
    val rows = fixture.text(Figures).linesIterator.map(_.split("\t", -1).toVector).toVector
    def of(column: String) = rows.tail.map(_(rows.head.indexOf(column)))
    of("editors") shouldBe Vector("6", "")
    of("new_editors") shouldBe Vector("", "")
    of("returning_editors") shouldBe Vector("", "")
    of("participants") shouldBe Vector("6", "1")
    val told = "- Editors typed without new_editors, so it is not known how many of the " +
      "activity's editors are new or returning: 5"
    fixture.text("notes.txt").linesIterator.count(_ == told) shouldBe 1
    fixture.text("notes.txt").split("typed without new_editors") should have size 2
  }

  it should "count the editors that a row names, and tell how many they are without names" in {
    def named(counts: String) =
      val results = s"photos\t\t\t\t\t$Wikipedia\taccounts\tresults.txt\t$counts\t\t"
      val fixture = Fixture(Seq(Photos, results))
      fixture.file("results.txt", "ExampleSigner", "ExampleUploader")
      fixture
    val fixture = named("editors")
    fixture.run() shouldBe Outcome.Done
    fixture.text("local/people.tsv").linesIterator.drop(1).toVector shouldBe Vector(
      "photos\tExampleSigner\treturning_editors",
      "photos\tExampleUploader\tnew_editors"
    )
    val notes = fixture.text("notes.txt")
    notes should include("- Editors named by the register, whatever is found of their work: 2\n")
    notes should not include "ExampleSigner"

    val refused = named("new_editors")
    refused.run() should matchPattern { case Outcome.Refused(_) => }
    refused.reads.calls shouldBe empty
  }

  it should "give the year and the time zone, and say when UTC was taken" in {
    val fixture = Fixture(Seq(Photos))
    fixture.run() shouldBe Outcome.Done
    fixture.text("notes.txt") should include("Year 2025. Days are in the time zone +02:00.")
    fixture.run(fixture.options.copy(zone = None)) shouldBe Outcome.Done
    fixture.text("notes.txt") should include(
      "Year 2025. Days are in UTC, as no time zone was given."
    )
  }

  it should "count the decisions that changed nothing, without names" in {
    val earlier = "old\told name\tcontests\t2024-03-10\t2024-03-20\t\ttyped\t1\tfiles\t\t"
    val later = "later\tLater\tcontests\t2025-07-01\t2025-07-31\t\ttyped\t1\tfiles\t\t"
    val fixture = Fixture(Seq(Photos, earlier, Lost, later))
    val decisions = fixture.file(
      "decisions.tsv",
      Kept,
      "photos\tphoto-person\tExampleAuthor\tcount\t",
      "photos\tphoto-person\tExampleUploader\tcount\t",
      "photos\tnew\tExampleNobody\tleave-out\t",
      "photos\tnew\tExampleNoted\t\ta note only",
      "old\tnew\tExampleUploader\tcount\t",
      "lost\tnew\tExampleUploader\tcount\t",
      "later\tnew\tExampleUploader\tcount\t",
      "later\tnew\tExampleNoted\t\ta note only",
      "photo\tnew\tExampleUploader\tcount\t"
    )
    fixture.run(fixture.options.copy(decisions = Some(decisions))) shouldBe Outcome.Incomplete
    val notes = fixture.text("notes.txt")
    notes should include("- Decisions applied: 1\n- Decisions that changed nothing: 2")
    notes should include("Decisions for an activity that the register does not have: 1")
    notes should include(
      "Decisions for an activity of the register that this run did not count (it failed, has not " +
        "begun or is of another year): 3"
    )
    for account <- Vector("ExampleNobody", "ExampleAuthor", "ExampleUploader") do
      notes should not include account
  }

  "Activities" should "be grouped by the wikis they share, also through a third" in {
    def of(id: String, wikis: String*) =
      Example
        .activity(wikis.map(_ -> Reading.PeoplePage("Sign-up"))*)
        .copy(id = id)
    val all = Vector(
      of("a", "xx.wikipedia"),
      of("b", "yy.wikipedia"),
      of("typed", ""),
      of("c", "xx.wikipedia", "zz.wikipedia"),
      of("d", "zz.wikipedia", "yy.wikipedia"),
      of("e", "ww.wikipedia"),
      of("other", "")
    )
    Engine.sharingWikis(all).map(_.map(_.id)) shouldBe
      Vector(Vector("typed"), Vector("a", "b", "c", "d"), Vector("e"), Vector("other"))
  }

  private val Monuments = "Commons:Wiki Loves Monuments in Exampleland/Statistics"
  private val Earth = "Commons:Wiki Loves Earth in Exampleland/Statistics"
  private val After = Instant.parse("2025-04-02T09:30:15Z")

  private def wlx(id: String, page: String = Monuments) = row(id, Commons, "wlx", page)

  private def page(years: (Int, Long, Long)*): PageText = Example.contestPage(1, After, years*)

  private def column(fixture: Fixture, name: String): Vector[String] =
    val rows = fixture.text(Figures).linesIterator.map(_.split("\t", -1).toVector).toVector
    rows.tail.map(_(rows.head.indexOf(name)))

  /** The value of a total of the year, and whether it is incomplete. */
  private def total(fixture: Fixture, metric: String): (String, String) =
    val rows = fixture.text("totals.tsv").linesIterator.map(_.split("\t", -1).toVector).toVector
    val found = rows.find(row => row.head.isEmpty && row(1) == metric).get
    (found(rows.head.indexOf("value")), found(rows.head.indexOf("incomplete")))

  "The objects of a contest" should "be read from its page, once for a page and a year" in {
    val fixture = Fixture(
      Map(
        Monuments -> page((2025, 61, 11), (2024, 65, 0)),
        // The same page by another title.
        "Commons:WLM Exampleland" -> page((2025, 61, 11), (2024, 65, 0)),
        Earth -> Example.contestPage(2, After, (2025, 5, 2)),
        "Commons:Example" -> Example.contestPage(3, After, (2025, 30, 7))
      ),
      wlx("one"),
      wlx("two", "Commons:WLM Exampleland"),
      wlx("part", "Commons:Example") + "one",
      wlx("three", Earth)
    )
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("61", "61", "30", "5")
    column(fixture, "objects_first") shouldBe Vector("11", "11", "7", "2")
    column(fixture, "editors") shouldBe Vector("", "", "", "")
    column(fixture, "files") shouldBe Vector("", "", "", "")
    column(fixture, "final") shouldBe Vector("yes", "yes", "yes", "yes")
    total(fixture, "objects") shouldBe ("66", "no")
    total(fixture, "objects_first") shouldBe ("13", "no")
    val report = fixture.text("report.wiki")
    report should include("Objects pictured for the first time")
    val note = "Objects pictured: the number of “part name” (30) is not added to that of " +
      "“one name”"
    report should include(note)
    val data = ReportData.read(fixture.text(ReportData.FileName)).get
    data.activities.head.figures.map(of => of.metric -> of.value) should contain allOf (
      "objects" -> Some(61L),
      "objects_first" -> Some(11L)
    )
    data.activities.flatMap(_.marks) shouldBe empty
    data.completeness shouldBe Completeness.Complete
    data.whole.get.notes.mkString should include(note)
    data.whole.get.content.map(of => of.metric -> of.value) should contain allOf (
      "objects" -> Some(66L),
      "objects_first" -> Some(13L)
    )
  }

  it should "name the revision they are from, in the notes and the data" in {
    val fixture = Fixture(Map(Monuments -> page((2025, 61, 11))), wlx("one"))
    fixture.run() shouldBe Outcome.Done
    val from = "Line 2 of the register: its objects are read from " +
      "https://commons.wikimedia.org/w/index.php?oldid=7001, the page's revision of " +
      "2025-04-02T09:30:15Z"
    fixture.text("notes.txt") should include(s"- $from\n")
    ReportData.read(fixture.text(ReportData.FileName)).get.activities.head.notes should
      contain(from)
  }

  it should "leave alone the first ones of a year that is not the page's newest" in {
    val pages = Map(Monuments -> page((2026, 70, 3), (2025, 61, 11)))
    val fixture = Fixture(pages, wlx("one"))
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("61")
    column(fixture, "objects_first") shouldBe Vector("")
    total(fixture, "objects") shouldBe ("61", "no")
    total(fixture, "objects_first") shouldBe ("", "yes")
    total(fixture, "participants")(1) shouldBe "no"
    fixture.text("notes.txt") should include(
      "- Line 2 of the register: which objects were pictured for the first time is not known: " +
        "the page has no table with a column \"2025 newly pictured\", which it has for its " +
        "newest year only\n"
    )
    fixture.text("report.wiki") should include(
      "“incomplete” also stands beside numbers of objects pictured for the first time"
    )
    val data = ReportData.read(fixture.text(ReportData.FileName)).get
    withClue("no count could tell them, so none is asked for: ") {
      data.completeness shouldBe Completeness.Gaps
      data.notCounted shouldBe empty
    }
    data.activities.head.marks shouldBe Vector(Mark.Incomplete)
    data.activities.head.figures should contain(FigureData("objects_first", None, Vector.empty))
    data.whole.get.content should contain(
      FigureData("objects_first", None, Vector(Mark.Incomplete))
    )
  }

  it should "not be known where the wiki lacks the page or the page does not tell them" in {
    def unknown(pages: Map[String, PageText], why: String) =
      val fixture = Fixture(pages, wlx("one"), wlx("two", Earth))
      fixture.run(fixture.yearly) shouldBe Outcome.Done
      column(fixture, "objects") shouldBe Vector("", "5")
      column(fixture, "objects_first") shouldBe Vector("", "2")
      total(fixture, "objects") shouldBe ("5", "yes")
      total(fixture, "objects_first") shouldBe ("2", "yes")
      total(fixture, "participants")(1) shouldBe "no"
      fixture.text("notes.txt") should include(
        s"- Line 2 of the register: its objects are not known: $why\n"
      )
      val data = ReportData.read(fixture.text(ReportData.FileName)).get
      data.activities.map(_.marks) shouldBe Vector(Vector(Mark.Incomplete), Vector.empty)
    val other = Map(Earth -> Example.contestPage(2, After, (2025, 5, 2)))
    val good = page((2025, 61, 11))
    def text(change: String => String) =
      other.updated(Monuments, good.copy(text = change(good.text)))
    unknown(other, "the wiki has no such page, or its text is hidden")
    unknown(
      other.updated(Monuments, page((2024, 65, 1))),
      "the page has no table with a column \"2025 Objects\""
    )
    unknown(text(_.replace("Total", "All")), "the table has no row \"Total\"")
    unknown(
      text(_.replace("|| 61 ||", "|| 6l ||")),
      "the total of \"2025 Objects\" is not a whole number"
    )
  }

  it should "not be known for a whole whose page does not tell them, whatever a part has" in {
    val pages = Map(
      Monuments -> page((2024, 65, 1)),
      Earth -> Example.contestPage(2, After, (2025, 5, 2))
    )
    val fixture = Fixture(pages, wlx("whole"), wlx("part", Earth) + "whole")
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("", "5")
    total(fixture, "objects") shouldBe ("5", "yes")
    total(fixture, "objects_first") shouldBe ("2", "yes")
  }

  it should "not be added for a part that ended in the year before its whole did" in {
    val whole = wlx("whole").replace("2025-03-10\t2025-03-20", "2024-12-20\t2025-01-10")
    val part = wlx("part").replace("2025-03-10\t2025-03-20", "2024-12-20\t2024-12-30") + "whole"
    val fixture = Fixture(Map(Monuments -> page((2025, 61, 11), (2024, 65, 0))), whole, part)
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("61", "65")
    total(fixture, "objects") shouldBe ("61", "no")
  }

  it should "be read from a kept answer for a day, also when the page was changed meanwhile" in {
    def saved(at: String, objects: Long) =
      Fixture(
        Map(Monuments -> Example.contestPage(1, Instant.parse(at), (2025, objects, 1))),
        wlx("one")
      )
    val first = saved("2025-03-20T12:00:00Z", 50)
    first.run(at = Now) shouldBe Outcome.Done
    column(first, "final") shouldBe Vector("no")
    // The same files and cache, on wikis where the page was written again after the contest.
    val later = saved("2025-06-01T13:00:00Z", 61)
    def again(options: Options, at: Instant): (Vector[String], Vector[String]) =
      later.run(options, at) shouldBe Outcome.Done
      (column(first, "objects"), column(first, "final"))
    again(first.options, Now.plus(Duration.ofHours(2))) shouldBe (Vector("50"), Vector("no"))
    val empty = first.options.copy(cache = first.dir.resolve("other-cache"))
    again(empty, Now.plus(Duration.ofHours(2))) shouldBe (Vector("61"), Vector("yes"))
    again(first.options, Now.plus(Duration.ofDays(1))) shouldBe (Vector("61"), Vector("yes"))
  }

  it should "be 0 where the page says so" in {
    val fixture = Fixture(Map(Monuments -> page((2025, 0, 0))), wlx("one"))
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("0")
    total(fixture, "objects") shouldBe ("0", "no")
    total(fixture, "objects_first") shouldBe ("0", "no")
  }

  it should "be incomplete while the contest goes on and its page has no such year" in {
    val open = wlx("open").replace("2025-03-20", "2025-06-30")
    val pages = Map(Monuments -> page((2024, 65, 1)))
    val fixture = Fixture(pages, open)
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("")
    column(fixture, "objects_first") shouldBe Vector("")
    column(fixture, "final") shouldBe Vector("no")
    total(fixture, "objects") shouldBe ("", "yes")
    total(fixture, "objects_first") shouldBe ("", "yes")
    val notes = fixture.text("notes.txt")
    notes should include(
      "- Line 2 of the register: the contest is not over and its page has no objects of 2025 yet, " +
        "so they are not known\n"
    )
    notes.split("Not final") should have size 2
    val data = ReportData.read(fixture.text(ReportData.FileName)).get
    data.activities.head.marks shouldBe Vector(Mark.Incomplete, Mark.SoFar)
    val over = Fixture(pages, open)
    over.run(at = Instant.parse("2025-07-01T12:00:00Z")) shouldBe Outcome.Done
    over.text("notes.txt") should include("its objects are not known: the page has no table")
  }

  it should "not be final by a revision that was saved before the contest was over" in {
    def run(saved: String): Fixture =
      val contest = Example.contestPage(1, Instant.parse(saved), (2025, 61, 11))
      val fixture = Fixture(Map(Monuments -> contest), wlx("one"))
      fixture.run(fixture.yearly) shouldBe Outcome.Done
      column(fixture, "objects") shouldBe Vector("61")
      fixture
    // Its last day ends at 22:00 by UTC.
    val early = run("2025-03-20T21:59:59Z")
    column(early, "final") shouldBe Vector("no")
    val notes = early.text("notes.txt")
    notes should include(
      "- Not final: it ends on 2025-03-20, and the revision of its contest's page is of " +
        "2025-03-20T21:59:59Z.\n"
    )
    notes should not include "after this count"
    val data = ReportData.read(early.text(ReportData.FileName)).get
    data.activities.head.marks shouldBe Vector(Mark.SoFar)
    val late = run("2025-03-20T22:00:00Z")
    column(late, "final") shouldBe Vector("yes")
    late.text("notes.txt") should not include "Not final"
  }

  it should "not be asked for before the contest begins" in {
    val fixture = Fixture(Seq(Photos, wlx("later").replace("2025-03", "2025-09")))
    fixture.run() shouldBe Outcome.Done
    fixture.reads.calls should not contain Call.PageText(Commons, Monuments)
  }

  it should "leave an activity uncounted when its page cannot be read" in {
    val fixture = Fixture(Seq(Photos, row("one", Broken, "wlx", Monuments)))
    fixture.run() shouldBe Outcome.Incomplete
    fixture.text("notes.txt") should include("- Not counted: IOException")
  }

  it should "count whole in the year of the last day alone" in {
    val across = wlx("winter").replace("2025-03-10\t2025-03-20", "2024-12-20\t2025-01-10")
    val fixture = Fixture(Map(Monuments -> page((2025, 61, 11), (2024, 65, 0))), across)
    val rules = fixture.file("rules.tsv", "rule\tvalue", "year\tdays")
    val of = fixture.options.copy(rules = Some(rules))
    fixture.run(of.copy(year = 2024)) shouldBe Outcome.Done
    fixture.reads.calls shouldBe empty
    fixture.text(Figures).linesIterator.next() should not include "objects"
    fixture.text("notes.txt") should include(
      "- Line 2 of the register: its objects count whole in 2025, the year of the last day, and " +
        "not here\n"
    )
    fixture.run(of) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("61")
    column(fixture, "objects_first") shouldBe Vector("11")
    val start = fixture.file("start.tsv", "rule\tvalue", "year\tstart")
    fixture.run(of.copy(year = 2024, rules = Some(start))) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("61")
  }

  it should "be added to those typed elsewhere, and be held by a number typed for the whole" in {
    val fixture = Fixture(
      Map(
        Monuments -> page((2025, 61, 11)),
        Earth -> Example.contestPage(2, After, (2025, 5, 2))
      ),
      wlx("one"),
      row("other", "", "typed", "10").replace("\t10\t\t", "\t10\tobjects\t"),
      row("whole", "", "typed", "50").replace("\t50\t\t", "\t50\tobjects\t"),
      wlx("part", Earth) + "whole"
    )
    fixture.run(fixture.yearly) shouldBe Outcome.Done
    column(fixture, "objects") shouldBe Vector("61", "10", "50", "5")
    total(fixture, "objects") shouldBe ("121", "no")
    total(fixture, "objects_first") shouldBe ("13", "no")
  }
