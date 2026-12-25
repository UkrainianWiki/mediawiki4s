package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.file.Path
import java.time.{YearMonth, ZoneId}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.{AffiliateFiles, HistoryChoice, Labels, Options}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion

class CommandLineSpec extends AnyFlatSpec with Matchers:

  private val cache = Path.of("cache")
  private val Needed =
    Vector("--year", "2025", "--register", "activities.tsv", "--out", "report")

  private def parse(args: String*) = CommandLine.parse(args, cache)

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
        HistoryChoice.Newest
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
            Some(Path.of("targets.tsv"))
          )
        ),
        Labels.of("uk").toOption.get,
        HistoryChoice.Of(HistoryVersion(YearMonth.of(2026, 11)))
      )
    )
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
        Vector("--programmes", "--directions", "--targets", "--language") ++
        Vector("--no-history", "--history-version")
    do stop.text should include(flag)
  }
