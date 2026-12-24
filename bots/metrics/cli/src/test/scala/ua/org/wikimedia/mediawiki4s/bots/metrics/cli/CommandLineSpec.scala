package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.file.Path
import java.time.ZoneId

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.{AffiliateFiles, Labels, Options}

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
        Labels.English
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
      "uk"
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
        Labels.of("uk").toOption.get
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
        Vector("--programmes", "--directions", "--targets", "--language")
    do stop.text should include(flag)
  }
