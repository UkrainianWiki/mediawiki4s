package ua.org.wikimedia.mediawiki4s.pageviews

import java.time.{LocalDate, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DumpFileSpec extends AnyFlatSpec with Matchers:
  import DumpSpan.{Day, Month}

  private def date(text: String) = LocalDate.parse(text)

  "covering" should "take whole months where they fit and days elsewhere" in {
    DumpSpan.covering(date("2026-01-30"), date("2026-04-02")) shouldBe Vector(
      Day(date("2026-01-30")),
      Day(date("2026-01-31")),
      Month(YearMonth.of(2026, 2)),
      Month(YearMonth.of(2026, 3)),
      Day(date("2026-04-01")),
      Day(date("2026-04-02"))
    )
  }

  it should "take a year as twelve months, and nothing for an empty period" in {
    DumpSpan.covering(date("2025-01-01"), date("2025-12-31")) shouldBe
      (1 to 12).map(m => Month(YearMonth.of(2025, m))).toVector
    DumpSpan.covering(date("2026-01-02"), date("2026-01-01")) shouldBe empty
  }

  "name" should "be the stem and the extension" in {
    val file = DumpFile(Month(YearMonth.of(2025, 12)), Agent.User)
    (file.stem, file.name) shouldBe ("pageviews-202512-user", "pageviews-202512-user.bz2")
  }

  "path" should "be where the dumps keep the file" in {
    DumpFile(Month(YearMonth.of(2025, 12)), Agent.User).path shouldBe
      "monthly/2025/2025-12/pageviews-202512-user.bz2"
    DumpFile(Day(date("2026-12-09")), Agent.Automated).path shouldBe
      "2026/2026-12/pageviews-20261209-automated.bz2"
    an[IllegalArgumentException] should be thrownBy
      DumpFile(Day(date("2026-12-09")), Agent.Spider)
  }
