package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, ZoneId}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{HistoryChoice, HistorySource}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{
  AffiliateFiles,
  Engine,
  Options,
  Outcome,
  TargetsFile
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{FakeReads, InputFiles}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite

class ProjectFolderSpec extends AnyFlatSpec with Matchers with InputFiles:

  private val Header =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin"

  private def accounts(id: String, file: String): String =
    s"$id\t$id\tcontests\t2025-03-10\t2025-03-20\t\taccounts\t$file\t\t\t"

  private def typed(id: String, start: String, end: String): String =
    s"$id\t$id\tcontests\t$start\t$end\t\ttyped\t3\tfiles\t\t"

  /** A project in a folder of its own inside another, so that there is a place beside it. */
  private final class Fixture:
    val dir: Path = Files.createDirectory(folder().resolve("example-project"))
    val cache: Path = dir.resolveSibling("cache")
    val project: ProjectFolder = ProjectFolder(dir, cache)

    def file(name: String, lines: String*): Path = write(dir.resolve(name), lines)

    def register(rows: String*): Path = file("activities.tsv", Header +: rows*)

    def text(name: String, content: String): Path =
      val path = dir.resolve(name)
      Files.createDirectories(path.getParent)
      Files.writeString(path, content, UTF_8)

    def listed: Vector[String] =
      Using.resource(Files.list(dir))(_.iterator.asScala.map(_.getFileName.toString).toVector)

    def options: Options =
      project.options(2025, keep = false, history = true, None).fold(fail(_), identity)

  "A table of decisions" should "not be replaced when it changed after it was read" in {
    val fixture = Fixture()
    import fixture.*
    val path = text("report-2025/local/differences.tsv", "read\n")
    val version = project.decisions(2025).fold("")(_.version)
    text("report-2025/local/differences.tsv", "saved meanwhile\n")
    project.replaceDecisions(2025, version, "mine\n") shouldBe Left(NotSaved.OtherVersion)
    Files.readString(path, UTF_8) shouldBe "saved meanwhile\n"
    withClue("no part file is left: ") {
      Using.resource(Files.list(path.getParent))(_.count) shouldBe 1L
    }
    val now = project.decisions(2025).fold("")(_.version)
    project.replaceDecisions(2025, now, "mine\n") shouldBe Right(())
    Files.readString(path, UTF_8) shouldBe "mine\n"
    Files.delete(path)
    project.replaceDecisions(2025, now, "mine\n") shouldBe Left(NotSaved.OtherVersion)
    Files.exists(path) shouldBe false
  }

  "ProjectFolder" should "open an empty folder in UTC and English, and make no file" in {
    val fixture = Fixture()
    import fixture.*
    project.name shouldBe "example-project"
    project.settings shouldBe Settings("UTC", "en", Links.Empty)
    project.years shouldBe empty
    project.reports shouldBe empty
    Role.values.filter(project.has) shouldBe empty
    project.table(Role.Register) shouldBe None
    options.zone shouldBe Some(ZoneId.of("UTC"))
    options.labels.language shouldBe "en"
    listed shouldBe empty
  }

  it should "be named as its folder, however that is given" in {
    ProjectFolder(Path.of(""), folder()).name shouldBe Path
      .of("")
      .toAbsolutePath
      .getFileName
      .toString
    ProjectFolder(Path.of("."), folder()).name shouldBe Path
      .of("")
      .toAbsolutePath
      .getFileName
      .toString
  }

  it should "find its files by their roles" in {
    Role.values.map(role => role.id -> role.file).toVector shouldBe Vector(
      "register" -> "activities.tsv",
      "programmes" -> "programmes.tsv",
      "directions" -> "directions.tsv",
      "targets" -> "targets.tsv",
      "rules" -> "rules.tsv",
      "not-people" -> "not-people.txt"
    )
    for role <- Role.values do
      val fixture = Fixture()
      fixture.file(role.file, "a\tb", "1\t2")
      Role.values.filter(fixture.project.has).toVector shouldBe Vector(role)
      fixture.project.roleOf(fixture.dir.resolve(role.file)) shouldBe Some(role)
      val opened = fixture.project.table(role).map(_.rows)
      // A list of names is no table, and names accounts.
      opened shouldBe Option.when(role != Role.NotPeople)(Vector(TableRow(2, Vector("1", "2"))))
  }

  it should "tell the role of the file of each problem that the engine finds" in {
    // Relative to the working folder, as `metrics ui {folder}` may be given it.
    val made = Fixture()
    val working = Path.of("").toAbsolutePath
    val project = ProjectFolder(working.relativize(made.dir), made.cache)
    made.register(typed("photos", "2025-01-35", "2025-02-01"))
    made.file("rules.tsv", "nothing")
    made.file("programmes.tsv", "nothing")
    made.file("directions.tsv", "nothing")
    val options = project.options(2025, keep = false, history = true, None).fold(fail(_), identity)

    val roles = Engine.check(options).map(error => project.roleOf(Path.of(error.file)))

    roles.toSet shouldBe
      Set(Role.Register, Role.Rules, Role.Programmes, Role.Directions).map(Some(_))
  }

  it should "give no role to another file" in {
    val fixture = Fixture()
    import fixture.*
    project.roleOf(dir.resolve("signed-up.txt")) shouldBe None
    project.roleOf(dir.resolve("report-2025/local/differences.tsv")) shouldBe None
    project.roleOf(dir.resolveSibling("activities.tsv")) shouldBe None
  }

  "names" should "give an accounts file only when the register names it" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "signed-up.txt"), accounts("meetup", "lists/people.txt"))
    text("signed-up.txt", "ExampleUser\n")
    text("lists/people.txt", "ExampleEditor\n")
    text("other.txt", "ExampleOther\n")
    project.names("signed-up.txt") shouldBe NamesFile.Found("ExampleUser\n")
    project.names("lists/people.txt") shouldBe NamesFile.Found("ExampleEditor\n")
    for name <- Vector("other.txt", "activities.tsv", "", "a\u0000b") do
      project.names(name) shouldBe NamesFile.Missing
  }

  it should "give the names that are not people without a register" in {
    val fixture = Fixture()
    import fixture.*
    project.names("not-people.txt") shouldBe NamesFile.Missing
    text("not-people.txt", "Example Museum\n")
    project.names("not-people.txt") shouldBe NamesFile.Found("Example Museum\n")
  }

  it should "find a file missing that the register names and that is not there" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "signed-up.txt"), accounts("meetup", "folder"))
    Files.createDirectory(dir.resolve("folder"))
    project.names("signed-up.txt") shouldBe NamesFile.Missing
    project.names("folder") shouldBe NamesFile.Missing
  }

  it should "not open what lies elsewhere" in {
    val fixture = Fixture()
    import fixture.*
    val outside = write(dir.resolveSibling("x.txt"), Vector("ExampleUser"))
    Files.createSymbolicLink(dir.resolve("link.txt"), outside)
    Files.createSymbolicLink(dir.resolve("beside"), dir.getParent)
    val inside = text("inside.txt", "ExampleUser\n")
    Files.createSymbolicLink(dir.resolve("near.txt"), inside)
    val elsewhere = Vector(
      "../x.txt",
      "../not-there.txt",
      outside.toString,
      inside.toString,
      "link.txt",
      "beside/x.txt",
      "beside/not-there.txt"
    )
    // Named by nobody, they are only missing.
    elsewhere.map(project.names).distinct shouldBe Vector(NamesFile.Missing)
    register((elsewhere :+ "near.txt").zipWithIndex.map((name, i) => accounts(s"a$i", name))*)
    for name <- elsewhere do
      val refusal =
        if name == inside.toString then NamesFile.ByWholePath else NamesFile.Elsewhere
      withClue(name)(project.names(name) shouldBe refusal)
    project.names("near.txt") shouldBe NamesFile.Found("ExampleUser\n")
  }

  it should "open the files of a project that is itself reached through a link" in {
    val fixture = Fixture()
    import fixture.*
    register(accounts("contest", "signed-up.txt"))
    text("signed-up.txt", "ExampleUser\n")
    val link = Files.createSymbolicLink(dir.resolveSibling("linked"), dir)
    ProjectFolder(link, cache).names("signed-up.txt") shouldBe NamesFile.Found("ExampleUser\n")
  }

  "years" should "be those in which the register's activities count by the rules" in {
    val fixture = Fixture()
    import fixture.*
    register(
      typed("photos", "2023-03-10", "2023-03-20"),
      typed("winter", "2024-12-20", "2025-01-10")
    )
    project.years shouldBe Vector(2023, 2025)
    file("rules.tsv", "rule\tvalue", "year\tstart")
    project.years shouldBe Vector(2023, 2024)
    // Rules that cannot be read are told by the check; the years are then the built-in rule's.
    file("rules.tsv", "nothing")
    project.years shouldBe Vector(2023, 2025)
    file("activities.tsv", "nothing")
    project.years shouldBe empty
    register(accounts("contest", "a\u0000b"))
    project.years shouldBe empty
    project.names("signed-up.txt") shouldBe NamesFile.Missing
  }

  "reports" should "be the years whose folder holds a file of a report" in {
    val fixture = Fixture()
    import fixture.*
    text("report-2025/report.json", "{}")
    text("report-2023/activity-figures.tsv", "activity\n")
    text("report-2024/local/differences-before-20250601-120000.tsv", "")
    text("report-old/report.json", "{}")
    text("report-2022", "a file")
    project.reports shouldBe Vector(2023, 2025)
  }

  "report" should "give only the report's own files" in {
    val fixture = Fixture()
    import fixture.*
    val own = Vector(
      "report.json",
      "report.wiki",
      "totals.tsv",
      "activity-figures.tsv",
      "retention.tsv",
      "notes.txt"
    )
    own.map(project.report(2025, _)).distinct shouldBe Vector(None)
    register()
    for name <- own :+ "local/people.tsv" do text(s"report-2025/$name", name)
    for name <- own do project.report(2025, name) shouldBe Some(name.getBytes(UTF_8).toVector)
    for name <- Vector("local/people.tsv", "../activities.tsv", "./notes.txt", "") do
      project.report(2025, name) shouldBe None
    project.report(2024, "notes.txt") shouldBe None
  }

  it should "not follow a link to another file" in {
    val fixture = Fixture()
    import fixture.*
    val outside = write(dir.resolveSibling("x.txt"), Vector("ExampleUser"))
    val people = text("report-2025/local/people.tsv", "ExampleUser\n")
    Files.createSymbolicLink(dir.resolve("report-2025/notes.txt"), outside)
    Files.createSymbolicLink(dir.resolve("report-2025/totals.tsv"), people)
    val beside = Files.createDirectory(dir.resolveSibling("another"))
    write(beside.resolve("notes.txt"), Vector("ExampleUser"))
    Files.createSymbolicLink(dir.resolve("report-2024"), beside)
    project.report(2025, "notes.txt") shouldBe None
    project.report(2025, "totals.tsv") shouldBe None
    project.report(2024, "notes.txt") shouldBe None
    // No year is listed whose files are then refused.
    project.reports shouldBe empty
    text("report-2025/report.json", "{}")
    project.reports shouldBe Vector(2025)
  }

  it should "be found in a project that is itself reached through a link" in {
    val fixture = Fixture()
    import fixture.*
    text("report-2025/notes.txt", "notes")
    val linked = ProjectFolder(Files.createSymbolicLink(dir.resolveSibling("linked"), dir), cache)
    linked.reports shouldBe Vector(2025)
    linked.report(2025, "notes.txt") shouldBe Some("notes".getBytes(UTF_8).toVector)
  }

  "options" should "name only the files that are there" in {
    val fixture = Fixture()
    import fixture.*
    options.year shouldBe 2025
    options.register shouldBe dir.resolve("activities.tsv")
    options.out shouldBe dir.resolve("report-2025")
    options.cache shouldBe cache
    (options.rules, options.notPeople, options.decisions, options.affiliate) shouldBe
      (None, None, None, None)
    file("rules.tsv")
    file("not-people.txt")
    text("report-2025/local/differences.tsv", "")
    options.rules shouldBe Some(dir.resolve("rules.tsv"))
    options.notPeople shouldBe Some(dir.resolve("not-people.txt"))
    options.decisions shouldBe Some(dir.resolve("report-2025/local/differences.tsv"))
  }

  it should "report the year only with both the programmes and the directions" in {
    val fixture = Fixture()
    import fixture.*
    val programmes = file("programmes.tsv")
    val targets = file("targets.tsv")
    options.affiliate shouldBe None
    val directions = file("directions.tsv")
    options.affiliate shouldBe Some(
      AffiliateFiles(programmes, directions, Some(TargetsFile(targets, None)))
    )
    Files.delete(targets)
    options.affiliate shouldBe Some(AffiliateFiles(programmes, directions, None))
  }

  it should "choose the targets of another year only when there are some that a count uses" in {
    val fixture = Fixture()
    import fixture.*
    def of(year: Int) = project
      .options(2025, keep = false, history = true, Some(year))
      .map(_.affiliate.flatMap(_.targets).flatMap(_.of))
    val none = Left("targets.tsv has no targets for 2026 that a count can use")
    withClue("without the file: ")(of(2026) shouldBe none)
    text("targets.tsv", "year\tmetric\tprogramme\ttarget\tbasis\n2026\tfiles\t\t5\t\n")
    withClue("without the programmes: ")((project.targetYears, of(2026)) shouldBe (Vector(), none))
    file("programmes.tsv")
    file("directions.tsv")
    project.targetYears shouldBe Vector(2026)
    of(2026) shouldBe Right(Some(2026))
    of(2024).isLeft shouldBe true
  }

  "A file taken away after a count with another year's targets" should "be told as itself" in {
    for (name, told) <- Vector(
        "targets.tsv" -> Vector("targets"),
        "programmes.tsv" -> Vector("directions", "programmes", "targets")
      )
    do
      val fixture = Fixture()
      import fixture.*
      register(typed("photos", "2025-03-10", "2025-03-20"))
      file("programmes.tsv", "programme\tname\tdirection\toverlap", "contests\tContests\td\t")
      file(
        "directions.tsv",
        "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to",
        "d\tDirection\t\t\t\t"
      )
      file("targets.tsv", "year\tmetric\tprogramme\ttarget\tbasis", "2024\tfiles\t\t5\t")
      val files = HistorySite(Map.empty).files(folder())
      val history = HistorySource(files, _ => ())
      val now = Instant.parse("2026-01-10T12:00:00Z")
      project
        .options(2025, keep = false, history = true, Some(2024))
        .map(Engine(FakeReads(), history, _ => (), () => now).run(_)) shouldBe Right(Outcome.Done)
      def changed = project.yearReport(2025).map(_.changed)
      changed shouldBe Some(Vector.empty)
      Files.delete(dir.resolve(name))
      withClue(name)(changed shouldBe Some(told))
  }

  it should "say how the answers and the history files are used" in {
    val fixture = Fixture()
    import fixture.*
    def of(keep: Boolean, history: Boolean) =
      project.options(2025, keep, history, None).map(made => (made.keep, made.history))
    of(keep = true, history = false) shouldBe Right((true, HistoryChoice.Off))
    of(keep = false, history = true) shouldBe Right((false, HistoryChoice.Newest))
  }

  it should "not leave out a file whose link leads nowhere" in {
    val fixture = Fixture()
    import fixture.*
    Files.createSymbolicLink(dir.resolve("rules.tsv"), dir.resolve("gone.tsv"))
    options.rules shouldBe Some(dir.resolve("rules.tsv"))
  }

  "The settings" should "be saved, and used by the options" in {
    val fixture = Fixture()
    import fixture.*
    project.save(Settings("Europe/Paris", "uk", Links.Empty)) shouldBe Right(())
    project.settings shouldBe Settings("Europe/Paris", "uk", Links.Empty)
    listed shouldBe Vector("project.json")
    options.zone shouldBe Some(ZoneId.of("Europe/Paris"))
    options.labels.language shouldBe "uk"
  }

  it should "be saved without losing what else their file holds" in {
    val fixture = Fixture()
    import fixture.*
    text("project.json", """{"title": "Example", "zone": "UTC", "language": "en", "more": [1]}""")
    project.save(Settings("Europe/Paris", "uk", Links.Empty)) shouldBe Right(())
    ujson.read(Files.readString(dir.resolve("project.json"))) shouldBe ujson.Obj(
      "title" -> "Example",
      "zone" -> "Europe/Paris",
      "language" -> "uk",
      "more" -> ujson.Arr(1)
    )
  }

  it should "not be saved with an unknown zone or a language without texts" in {
    val fixture = Fixture()
    import fixture.*
    for wrong <- Vector(
        Settings("Nowhere", "en", Links.Empty),
        Settings("", "en", Links.Empty),
        Settings("UTC", "xx", Links.Empty)
      )
    do project.save(wrong).isLeft shouldBe true
    listed shouldBe empty
  }

  it should "keep the addresses, beside what else their file holds" in {
    val fixture = Fixture()
    import fixture.*
    text("project.json", """{"zone": "UTC", "language": "en", "links": {"more": 1}}""")
    val links =
      Links(Some("https://example.org/grant"), Map(2025 -> "https://example.org/report-2025"))
    project.save(Settings("UTC", "en", links)) shouldBe Right(())
    project.settings.links shouldBe links
    ujson.read(Files.readString(dir.resolve("project.json")))("links") shouldBe ujson.Obj(
      "more" -> 1,
      "grant" -> "https://example.org/grant",
      "reports" -> ujson.Obj("2025" -> "https://example.org/report-2025")
    )
  }

  it should "not be saved with an address that is not one" in {
    val fixture = Fixture()
    import fixture.*
    val wrong = Links(Some("http://example.org/grant"), Map.empty)
    project.save(Settings("UTC", "en", wrong)).left.toOption.get should
      startWith("the address of the grant request")
    listed shouldBe empty
  }

  it should "let a year be counted whatever address their file holds" in {
    val fixture = Fixture()
    import fixture.*
    text(
      "project.json",
      """{"zone": "UTC", "language": "en", "links": {"grant": "http://example.org"}}"""
    )
    project.settings.links.grant shouldBe Some("http://example.org")
    options.labels.language shouldBe "en"
  }

  it should "stop a count when their file has an unknown zone or language, until they are saved" in {
    val fixture = Fixture()
    import fixture.*
    for wrong <- Vector(Settings("Nowhere", "en", Links.Empty), Settings("UTC", "xx", Links.Empty))
    do
      text("project.json", s"""{"zone": "${wrong.zone}", "language": "${wrong.language}"}""")
      project.settings shouldBe wrong
      project.options(2025, keep = false, history = true, None).isLeft shouldBe true
      project.save(Settings("UTC", "en", Links.Empty)) shouldBe Right(())
      project.options(2025, keep = false, history = true, None).isRight shouldBe true
  }

  it should "stop a count and stay as it is when their file is not one of settings" in {
    val fixture = Fixture()
    import fixture.*
    for content <- Vector(
        "",
        "zone: UTC",
        "[]",
        """{"zone": "UTC"}""",
        """{"zone": null, "language": "en"}"""
      )
    do
      withClue(content) {
        text("project.json", content)
        val refusals = Vector(
          project.options(2025, keep = false, history = true, None),
          project.save(Settings("UTC", "en", Links.Empty))
        ).map(_.left.toOption)
        refusals.distinct shouldBe
          Vector(Some("project.json does not hold the page's settings: correct it or delete it"))
        Files.readString(dir.resolve("project.json")) shouldBe content
      }
  }

  it should "tell that they cannot be saved, without a path" in {
    val fixture = Fixture()
    import fixture.*
    Files.delete(dir)
    project.save(Settings("UTC", "en", Links.Empty)) shouldBe
      Left("project.json cannot be written: NoSuchFileException")
  }
