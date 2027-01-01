package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.file.{Files, Path}
import java.time.{YearMonth, ZoneId}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.HistoryChoice
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{AffiliateFiles, Options, TargetsFile}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.ProjectFolder
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion

class CommandLineSpec extends AnyFlatSpec with Matchers:

  private val cache = Path.of("cache")
  private val Needed =
    Vector("--year", "2025", "--register", "activities.tsv", "--out", "report")

  private def invoked(args: String*) = CommandLine.parse(args, cache)

  /** What a line of a count gives. */
  private def parse(args: String*) = invoked(args*).map {
    case Invocation.Count(options) => options
    case other                     => fail(s"not a count: $other")
  }

  private def refused(args: String*): String =
    parse(args*).left.toOption.filterNot(_.helpWanted).get.text

  "parse" should "read the three options a run needs, with the defaults" in {
    parse(Needed*) shouldBe Right(
      Options(
        2025,
        Path.of("activities.tsv"),
        None,
        None,
        None,
        None,
        Path.of("report"),
        cache,
        keep = false,
        None,
        Labels.English,
        HistoryChoice.Newest,
        replicas = true
      )
    )
  }

  it should "read every option" in {
    val more = Vector(
      "--rules",
      "rules.tsv",
      "--decisions",
      "differences.tsv",
      "--not-people",
      "not-people.txt",
      "--zone",
      "Europe/Kyiv",
      "--cache",
      "elsewhere",
      "--keep",
      "--programmes",
      "programmes.tsv",
      "--directions",
      "directions.tsv",
      "--targets",
      "targets.tsv",
      "--targets-of",
      "2026",
      "--language",
      "uk",
      "--history-version",
      "2026-11"
    )
    parse((Needed ++ more)*) shouldBe Right(
      Options(
        2025,
        Path.of("activities.tsv"),
        Some(Path.of("rules.tsv")),
        Some(Path.of("differences.tsv")),
        Some(Path.of("not-people.txt")),
        Some(ZoneId.of("Europe/Kyiv")),
        Path.of("report"),
        Path.of("elsewhere"),
        keep = true,
        Some(
          AffiliateFiles(
            Path.of("programmes.tsv"),
            Path.of("directions.tsv"),
            Some(TargetsFile(Path.of("targets.tsv"), Some(2026)))
          )
        ),
        Labels.of("uk").toOption.get,
        HistoryChoice.Of(HistoryVersion(YearMonth.of(2026, 11))),
        replicas = true
      )
    )
  }

  it should "turn the replicas off" in {
    parse((Needed :+ "--no-replicas")*).map(_.replicas) shouldBe Right(false)
  }

  it should "refuse an unknown time zone" in {
    refused((Needed ++ Vector("--zone", "Nowhere"))*) should include("--zone is a time zone")
  }

  it should "take the affiliate's files without targets, and refuse a part of them" in {
    val programmes = Vector("--programmes", "p.tsv")
    val directions = Vector("--directions", "d.tsv")
    val targets = Vector("--targets", "t.tsv")
    parse((Needed ++ programmes ++ directions)*).map(_.affiliate) shouldBe
      Right(Some(AffiliateFiles(Path.of("p.tsv"), Path.of("d.tsv"), None)))
    for some <- Vector(programmes, directions, targets, programmes ++ targets) do
      refused((Needed ++ some)*) should include(
        "--programmes and --directions go together, and --targets with them"
      )
  }

  it should "choose another year's targets only with the targets, by four digits" in {
    val files = Vector("--programmes", "p.tsv", "--directions", "d.tsv")
    val targets = Vector("--targets", "t.tsv")
    def chosen(more: Vector[String]) =
      parse((Needed ++ files ++ targets ++ more)*).map(_.affiliate.flatMap(_.targets).get.of)
    chosen(Vector.empty) shouldBe Right(None)
    chosen(Vector("--targets-of", "2024")) shouldBe Right(Some(2024))
    for some <- Vector(Vector.empty, files) do
      refused((Needed ++ some ++ Vector("--targets-of", "2024"))*) should include(
        "--targets-of chooses a year of --targets: give both"
      )
    refused((Needed ++ files ++ targets ++ Vector("--targets-of", "24"))*) should include(
      "--targets-of is a year of four digits"
    )
  }

  it should "refuse a language without labels, naming those there are" in {
    refused((Needed ++ Vector("--language", "xx"))*) should include(
      Labels.Languages.mkString("only in: ", ", ", "")
    )
  }

  it should "ask the wikis alone when told so, and refuse that with a version" in {
    parse((Needed :+ "--no-history")*).map(_.history) shouldBe Right(HistoryChoice.Off)
    refused((Needed ++ Vector("--no-history", "--history-version", "2026-11"))*) should include(
      "--no-history and --history-version do not go together"
    )
  }

  it should "refuse a version that is no month" in {
    for text <- Vector("2026", "2026-13", "newest") do
      refused((Needed ++ Vector("--history-version", text))*) should include(
        "--history-version is a month, as 2026-11"
      )
  }

  it should "refuse a year that is not four digits" in {
    refused("--year", "25", "--register", "a.tsv", "--out", "o") should include("--year")
  }

  it should "need the year, the register and the report folder" in {
    val text = refused()
    for flag <- Vector("--year", "--register", "--out") do text should include(flag)
  }

  it should "give the help when asked" in {
    val stop = parse("--help").left.getOrElse(fail("no help"))
    stop.helpWanted shouldBe true
    for flag <- Vector("--rules", "--decisions", "--not-people", "--zone", "--cache", "--keep") ++
        Vector("--programmes", "--directions", "--targets", "--targets-of", "--language") ++
        Vector("--no-history", "--history-version")
    do stop.text should include(flag)
  }

  /** The text for a count's line whose one error is `error`: the count's usage follows it. */
  private def before(error: String): String =
    val text = refused()
    s"$error\n\n" + text.substring(text.indexOf("Usage:"))

  it should "name the page's command in the help alone, and not in a count's errors" in {
    val help = parse("--help").left.getOrElse(fail("no help")).text
    help should include("metrics ui")
    refused() should not include "metrics ui"
    refused() should startWith("Missing expected flag --year!")
    refused((Needed :+ "--bogus")*) shouldBe before("Unexpected option: --bogus")
  }

  "The command ui" should "open the folder it is given, else the current one" in {
    invoked("ui") shouldBe Right(Invocation.Ui(Path.of("."), browser = true))
    invoked("ui", "report-files") shouldBe
      Right(Invocation.Ui(Path.of("report-files"), browser = true))
  }

  it should "open no browser with --no-browser" in {
    invoked("ui", "--no-browser") shouldBe Right(Invocation.Ui(Path.of("."), browser = false))
    for words <- Vector(
        Vector("report-files", "--no-browser"),
        Vector("--no-browser", "report-files")
      )
    do
      invoked(("ui" +: words)*) shouldBe
        Right(Invocation.Ui(Path.of("report-files"), browser = false))
  }

  it should "refuse a second folder and an option of a count" in {
    refused("ui", "a", "b") should include("Unexpected argument: b")
    refused("ui", "--year", "2025") should include("Unexpected option: --year")
    refused((Needed :+ "--no-browser")*) should include("--no-browser")
  }

  it should "give its own usage for --help" in {
    val stop = invoked("ui", "--help").left.getOrElse(fail("no help"))
    stop.helpWanted shouldBe true
    for word <- Vector("metrics ui", "--no-browser", "folder") do stop.text should include(word)
    stop.text should not include "--year"
  }

  "The page's options" should "be those of the command line for the same folder" in {
    val dir = Files.createTempDirectory("metrics")
    val decided = Files.createDirectories(dir.resolve("report-2025").resolve("local"))
    val names =
      Vector("activities.tsv", "programmes.tsv", "directions.tsv", "targets.tsv", "rules.tsv")
    (names :+ "not-people.txt").foreach(name => Files.writeString(dir.resolve(name), ""))
    Files.writeString(decided.resolve("differences.tsv"), "")
    Files.writeString(dir.resolve("project.json"), """{"zone": "Europe/Paris", "language": "uk"}""")
    def in(name: String) = dir.resolve(name).toString
    val whole = Vector(
      Vector("--year", "2025", "--register", in("activities.tsv")),
      Vector("--programmes", in("programmes.tsv"), "--directions", in("directions.tsv")),
      Vector("--targets", in("targets.tsv"), "--rules", in("rules.tsv")),
      Vector("--not-people", in("not-people.txt"), "--out", in("report-2025")),
      Vector("--decisions", decided.resolve("differences.tsv").toString),
      Vector("--zone", "Europe/Paris", "--language", "uk")
    ).flatten
    val project = ProjectFolder(dir, cache)
    project.options(2025, keep = false, history = true, None) shouldBe parse(whole*)
    project.options(2025, keep = true, history = false, None) shouldBe
      parse((whole ++ Vector("--keep", "--no-history"))*)
    Files.writeString(
      dir.resolve("targets.tsv"),
      "year\tmetric\tprogramme\ttarget\tbasis\n2024\tfiles\t\t5\t\n"
    )
    project.options(2025, keep = false, history = true, Some(2024)) shouldBe
      parse((whole ++ Vector("--targets-of", "2024"))*)
  }
