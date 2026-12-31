package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.file.{Files, Path}
import java.time.{Instant, ZoneId}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Decisions
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{HistoryChoice, HistorySource}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Labels, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, FakeReads, InputFiles, NamedPipes}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite

class FingerprintSpec
    extends AnyFlatSpec
    with Matchers
    with EitherValues
    with InputFiles
    with NamedPipes:

  private val Header = "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts"
  private def named(file: String) =
    s"talks\tTalks\ttalks\t2025-03-10\t2025-03-20\t\taccounts\t$file\t"

  private val Decided = "activity\trule\taccount\tdecision\treason"
  private val Counting = "talks\tnew\tExampleOne\tcount\t"
  private val Leaving = "talks\tphoto-person\tExampleTwo\tleave-out\t"

  private def file(dir: Path, name: String, lines: String*): Path =
    write(dir.resolve(name), lines)

  /** Options with every file but the decisions. */
  private def inputs(dir: Path = folder()): Options =
    file(dir, "one.txt", "ExampleOne"): Unit
    file(dir, "two.txt", "ExampleTwo"): Unit
    Options(
      2025,
      file(dir, "activities.tsv", Header, named("one.txt"), named("two.txt")),
      Some(file(dir, "rules.tsv", "rule\tvalue", "new\twiki:1")),
      None,
      Some(file(dir, "not-people.txt", "ExampleTool")),
      Some(Example.Zone),
      dir.resolve("report"),
      dir.resolve("cache"),
      keep = false,
      Some(
        AffiliateFiles(
          file(dir, "programmes.tsv", "programme\tname\tdirection\toverlap", "talks\tT\td\t"),
          file(
            dir,
            "directions.tsv",
            "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to",
            "d\tD\t\t\t\t"
          ),
          Some(
            TargetsFile(
              file(
                dir,
                "targets.tsv",
                "year\tmetric\tprogramme\ttarget\tbasis",
                "2025\teditors\t\t5\t"
              ),
              None
            )
          )
        )
      ),
      Labels.English,
      HistoryChoice.Off,
      replicas = true
    )

  private def beside(options: Options, name: String): Path =
    options.register.resolveSibling(name)

  /** The keys that `act` changes. */
  private def changedBy(before: Options, after: Options)(act: => Unit): Vector[String] =
    val counted = Fingerprint.of(before)
    act
    Fingerprint.changed(Fingerprint.of(after), counted)

  /** The report of a run that counts, as data. */
  private def run(options: Options): ReportData =
    val files = HistorySite(Map.empty).files(folder())
    val history = HistorySource(files, _ => ())
    val now = Instant.parse("2025-06-01T12:00:00Z")
    Engine(FakeReads(), history, _ => (), () => now).run(options) shouldBe Outcome.Done
    ReportData.read(Files.readString(options.out.resolve(ReportData.FileName))).get

  private def decided(options: Options, lines: String*): Options =
    options.copy(decisions = Some(file(folder(), "differences.tsv", lines*)))

  "The fingerprint" should "have a key for each input given, and a hash or a setting for each" in {
    val options = decided(inputs(), Decided, Counting)
    val of = Fingerprint.of(options)
    of.keySet shouldBe Set(
      "register",
      "accounts",
      "rules",
      "not-people",
      "programmes",
      "directions",
      "targets",
      "decisions",
      "zone",
      "language"
    )
    of("zone") shouldBe "+02:00"
    of("language") shouldBe "en"
    for (key, value) <- of.removedAll(Vector("zone", "language")) do
      withClue(key)(value should fullyMatch regex "[0-9a-f]{64}")
    val bare = options.copy(
      rules = None,
      decisions = None,
      notPeople = None,
      zone = None,
      affiliate = None
    )
    Fingerprint.of(bare).keySet shouldBe Set("register", "accounts", "zone", "language")
    Fingerprint.of(bare)("zone") shouldBe "UTC"
  }

  it should "be the same while nothing changed, also in another folder" in {
    val options = inputs()
    changedBy(options, options)(()) shouldBe empty
    changedBy(options, inputs())(()) shouldBe empty
  }

  it should "be the same after a run that made the differences, which is given them" in {
    val options = inputs()
    val counted = Fingerprint.of(options)
    val report = run(options)
    val differences = options.out.resolve("local/differences.tsv")
    Files.exists(differences) shouldBe true
    val handed = options.copy(decisions = Some(differences))
    Fingerprint.changed(Fingerprint.of(handed), counted) shouldBe empty
    report.from shouldBe counted
  }

  it should "be the same after a run that wrote the differences with a verdict anew" in {
    val options = inputs()
    run(options): Unit
    val differences = options.out.resolve("local/differences.tsv")
    val begun = Files.readString(differences)
    val row = Decisions.ColumnNames.map {
      case "activity" => "talks"
      case "rule"     => "new"
      case "account"  => "ExampleOne"
      case "decision" => "count"
      case _          => ""
    }
    Files.writeString(differences, begun + row.mkString("\t") + "\n\n# a comment\n")
    val handed = options.copy(decisions = Some(differences))
    val before = Files.readString(differences)
    val report = run(handed)
    Files.readString(differences) should not be before
    report.from.keySet should contain("decisions")
    Fingerprint.changed(Fingerprint.of(handed), report.from) shouldBe empty
  }

  it should "be taken before any input is read" in {
    val options = inputs()
    val before = Fingerprint.of(options)
    val register = Files.readString(options.register)
    val piped = options.copy(register = pipe(beside(options, "register")))
    // The register is the first input that a run reads: its pipe tells when.
    val report = feeding(piped.register, register) {
      write(beside(options, "rules.tsv"), Seq("rule\tvalue", "new\twiki:2")): Unit
    }(run(piped))
    report.from("rules") shouldBe before("rules")
    Fingerprint.changed(Fingerprint.of(options), before) shouldBe Vector("rules")
  }

  it should "open no input that is a pipe, and have no key for it" in {
    val options = inputs()
    val input = pipe(folder().resolve("pipe"))
    val affiliate = AffiliateFiles(input, input, Some(TargetsFile(input, None)))
    val piped = options.copy(
      register = input,
      rules = Some(input),
      decisions = Some(input),
      notPeople = Some(input),
      affiliate = Some(affiliate)
    )
    unopened(input)(Fingerprint.of(piped)).keySet shouldBe Set("zone", "language")
    Files.delete(beside(options, "one.txt"))
    val accounts = pipe(beside(options, "one.txt"))
    unopened(accounts)(Fingerprint.of(options)).keySet should contain("accounts")
    Files.delete(beside(options, "two.txt"))
    unopened(accounts)(Fingerprint.of(options)).keySet should not contain "accounts"
  }

  it should "tell which file changed" in {
    val changes = Vector(
      "one.txt" -> "accounts",
      "two.txt" -> "accounts",
      "activities.tsv" -> "register",
      "rules.tsv" -> "rules",
      "not-people.txt" -> "not-people",
      "programmes.tsv" -> "programmes",
      "directions.tsv" -> "directions"
    )
    for (name, key) <- changes do
      val options = inputs()
      val path = beside(options, name)
      withClue(name) {
        changedBy(options, options)(write(path, Seq(Files.readString(path)))) shouldBe Vector(key)
      }
  }

  it should "tell a changed section of a programme" in {
    val options = inputs()
    def sectioned(as: String) =
      write(
        beside(options, "programmes.tsv"),
        Seq("programme\tname\tdirection\toverlap\tsection", s"talks\tT\td\t\t$as")
      )
    sectioned("One")
    changedBy(options, options)(sectioned("Another")) shouldBe Vector("programmes")
  }

  it should "tell a file taken away or no more given, and one given now" in {
    val options = inputs()
    val fewer = options.copy(affiliate = options.affiliate.map(_.copy(targets = None)))
    changedBy(options, fewer)(()) shouldBe Vector("targets")
    changedBy(fewer, options)(()) shouldBe Vector("targets")
    changedBy(options, options)(Files.delete(beside(options, "targets.tsv"))) shouldBe
      Vector("targets")
  }

  private val TargetHeader = "year\tmetric\tprogramme\ttarget\tbasis"
  private val OfEditors = "2025\teditors\t\t5\t"

  /** The keys that differ between the targets `before` and `after`, for `options` of them. */
  private def changedTargets(options: Options)(before: String*)(after: String*): Vector[String] =
    val path = beside(options, "targets.tsv")
    write(path, TargetHeader +: before)
    changedBy(options, options)(write(path, TargetHeader +: after))

  /** `options` compared with the targets of `year`. */
  private def withTargetsOf(options: Options, year: Int): Options =
    options.copy(affiliate =
      options.affiliate.map(files =>
        files.copy(targets = files.targets.map(_.copy(of = Some(year))))
      )
    )

  it should "tell only the targets of the year that a report is compared with" in {
    val changed = Vector("targets")
    val options = inputs()
    val ofFiles = "2025\tfiles\ttalks\t7\t"
    def own(after: String*) = changedTargets(options)(OfEditors, ofFiles)(after*)
    withClue("rows of other years: ") {
      own(OfEditors, ofFiles, "2026\teditors\t\t9\t", "2024\tfiles\t\tmany\t") shouldBe empty
    }
    withClue("another order, a comment, the basis spelt out: ") {
      own("# a comment", ofFiles, "", "2025\teditors\t\t5\tmethod") shouldBe empty
    }
    for row <- Vector("2025\teditors\t\t6\t", "2025\teditors\ttalks\t5\t") ++
        Vector("2025\teditors\t\t5\texact", "2025\tnew_editors\t\t5\t", "2026\teditors\t\t5\t")
    do withClue(row)(own(row, ofFiles) shouldBe changed)
    withClue("one row fewer: ")(own(OfEditors) shouldBe changed)
  }

  it should "tell the targets of the chosen year, and not the report's own" in {
    val options = withTargetsOf(inputs(), 2024)
    def chosen(after: String*) = changedTargets(options)("2024\tfiles\t\t5\t")(after*)
    chosen("2024\tfiles\t\t5\t", OfEditors) shouldBe empty
    chosen("2024\tfiles\t\t6\t") shouldBe Vector("targets")
  }

  it should "have no key for the targets of a year without any, until it has some" in {
    val options = inputs()
    write(beside(options, "targets.tsv"), Seq(TargetHeader, "2026\tfiles\t\t5\t"))
    Fingerprint.of(options).keySet should not contain "targets"
    changedTargets(options)("2026\tfiles\t\t5\t")("2026\tfiles\t\t6\t") shouldBe empty
    changedTargets(options)("2026\tfiles\t\t5\t")(OfEditors) shouldBe Vector("targets")
  }

  it should "tell targets that cannot be read as targets" in {
    val options = inputs()
    val path = beside(options, "targets.tsv")
    for lines <- Vector(
        Seq("metric\tprogramme\ttarget\tbasis", "editors\t\t5\t"),
        Seq(TargetHeader, "2025\teditors\t\tmany\t")
      )
    do
      write(path, Seq(TargetHeader, OfEditors))
      withClue(lines)(changedBy(options, options)(write(path, lines)) shouldBe Vector("targets"))
  }

  it should "tell the year whose targets were chosen, when it is another" in {
    val options = inputs()
    write(
      beside(options, "targets.tsv"),
      Seq(TargetHeader, OfEditors, OfEditors.replace("2025", "2024"))
    )
    def of(year: Int) = withTargetsOf(options, year)
    Fingerprint.of(options).keySet should not contain "targets-of"
    withClue("the year's own, by itself or chosen: ") {
      Fingerprint.of(of(2025)) shouldBe Fingerprint.of(options)
    }
    Fingerprint.of(of(2024)).get("targets-of") shouldBe Some("2024")
    changedBy(options, of(2024))(()) shouldBe Vector("targets-of")
  }

  it should "be the same without a zone and with UTC, by whatever name" in {
    val options = inputs().copy(zone = None)
    for name <- Vector("UTC", "Z", "+00:00", "Etc/UTC") do
      withClue(name) {
        changedBy(options, options.copy(zone = Some(ZoneId.of(name))))(()) shouldBe empty
      }
  }

  it should "tell another zone and another language" in {
    val options = inputs()
    changedBy(options, options.copy(zone = Some(ZoneId.of("+03:00"))))(()) shouldBe Vector("zone")
    changedBy(options, options.copy(zone = None))(()) shouldBe Vector("zone")
    val other = options.copy(zone = None, labels = Labels.of("uk").value)
    changedBy(options, other)(()) shouldBe Vector("language", "zone")
  }

  it should "tell a verdict, and not a reason alone nor another order" in {
    val none = inputs()
    def between(before: Options, after: Options) = changedBy(before, after)(())
    val both = decided(none, Decided, Counting, Leaving)
    between(none, decided(none, Decided)) shouldBe empty
    between(none, decided(none, Decided, "talks\tnew\tExampleOne\t\ta note")) shouldBe empty
    between(none, both) shouldBe Vector("decisions")
    between(both, decided(none, Decided, Leaving, Counting + "was there")) shouldBe empty
    val others = Vector(
      Seq(Counting),
      Seq(Counting.replace("count", "leave-out"), Leaving),
      Seq(Counting.replace("One", "Three"), Leaving),
      Seq(Counting.replace("new", "improved"), Leaving),
      Seq(Counting.replace("talks", "walks"), Leaving)
    )
    for lines <- others do
      withClue(lines)(
        between(both, decided(none, (Decided +: lines)*)) shouldBe Vector("decisions")
      )
  }

  it should "tell decisions that cannot be read as decisions" in {
    val options = decided(inputs(), Decided, Counting)
    changedBy(options, options) {
      write(options.decisions.get, Seq("something else"))
    } shouldBe Vector("decisions")
    Fingerprint.of(options).keySet should contain("decisions")
  }

  it should "tell an account moved from one list to the next" in {
    val options = inputs()
    changedBy(options, options) {
      write(beside(options, "one.txt"), Seq("ExampleTwo"))
      write(beside(options, "two.txt"), Seq("ExampleOne"))
    } shouldBe Vector("accounts")
  }

  it should "have no key for what cannot be read, and never fail" in {
    val options = inputs()
    write(options.register, Seq("something else"))
    val of = Fingerprint.of(options)
    of.keySet should (contain("register") and not contain "accounts")
    val missing = folder().resolve("missing")
    val folders = options.copy(
      register = missing,
      rules = Some(folder()),
      decisions = Some(missing),
      notPeople = Some(folder())
    )
    Fingerprint.of(folders).keySet shouldBe
      Set("programmes", "directions", "targets", "zone", "language")
    write(options.register, Seq(Header, named("\u0000")))
    Fingerprint.of(options).keySet should not contain "accounts"
  }

  "What changed" should "be the keys that differ or are on one side alone, sorted" in {
    Fingerprint.changed(
      Map("zone" -> "a", "rules" -> "1", "register" -> "1"),
      Map("zone" -> "b", "register" -> "1", "accounts" -> "2")
    ) shouldBe Vector("accounts", "rules", "zone")
  }
