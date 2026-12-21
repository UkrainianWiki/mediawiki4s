package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class OptionsSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val cache = Path.of("cache")
  private def parse(args: String*) = Options.parse(args, today, cache)
  private def refused(args: String*): String =
    parse(args*).left.toOption.filterNot(_.helpWanted).get.text

  "parse" should "read a year with the defaults" in {
    parse("--year", "2025") shouldBe Right(
      Options(
        "uk.wikipedia",
        LocalDate.of(2025, 1, 1),
        LocalDate.of(2025, 12, 31),
        Selection.Top(50),
        allTraffic = false,
        exclusions = None,
        Format.Text,
        out = None,
        cache
      )
    )
  }

  it should "read every option" in {
    val args = "--wiki xx.wikibooks --from 2026-02-24 --to 2026-05-24 --min-views 10000 " +
      "--all-traffic --exclude out.txt --format wiki --out list.txt --cache here"
    parse(args.split(' ')*) shouldBe Right(
      Options(
        "xx.wikibooks",
        LocalDate.of(2026, 2, 24),
        LocalDate.of(2026, 5, 24),
        Selection.AtLeast(10000),
        allTraffic = true,
        Some(Path.of("out.txt")),
        Format.Wiki,
        Some(Path.of("list.txt")),
        Path.of("here")
      )
    )
  }

  it should "refuse a period without counted views" in {
    refused("--year", "2026") should include("must end before today")
    refused("--from", "2026-12-20", "--to", "2026-12-21") should include("must end before today")
    refused("--year", "2015") should include("counted from 2015-07-01")
    refused("--from", "2026-02-02", "--to", "2026-02-01") should include("before the first")
    refused("--from", "2026-02-02") should include("--to")
    refused() should include("--year")
  }

  it should "tell a request for help from an error" in {
    val stop = parse("--help").left.toOption.get
    stop.helpWanted shouldBe true
    stop.text should include("--min-views")
  }

  it should "refuse other wrong values" in {
    refused("--year", "2000000000") should include("four digits")
    refused("--year", "2025", "--top", "0") should include("at least 1")
    refused("--year", "2025", "--wiki", "https://x") should include("uk.wikipedia")
    refused("--year", "2025", "--format", "pdf") should include("text, wiki or tsv")
    refused("--from", "soon", "--to", "2026-02-01") should include("--from is a date")
  }
