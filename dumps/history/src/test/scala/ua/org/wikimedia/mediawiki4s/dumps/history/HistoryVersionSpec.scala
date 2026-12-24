package ua.org.wikimedia.mediawiki4s.dumps.history

import java.time.{Instant, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HistoryVersionSpec extends AnyFlatSpec with Matchers:

  private val November = HistoryVersion(YearMonth.of(2026, 11))

  "A version" should "be read from its month and cover it to its end" in {
    HistoryVersion.parse("2026-11") shouldBe Some(November)
    HistoryVersion.parse("2026-11").map(_.until) shouldBe Some(
      Instant.parse("2026-12-01T00:00:00Z")
    )
    HistoryVersion(YearMonth.of(2026, 12)).until shouldBe Instant.parse("2027-01-01T00:00:00Z")
    November.text shouldBe "2026-11"
  }

  it should "not be read from anything else" in {
    for text <- Seq("2026-13", "2026-00", "readme", "", "2026", "2026-1", "-2026-11", "2026-11/") do
      withClue(text)(HistoryVersion.parse(text) shouldBe None)
  }

  "A part's span" should "be read as all time, a year or a month, and written the same" in {
    val spans = Seq(
      "all-time" -> PartSpan.AllTime,
      "2025" -> PartSpan.OfYear(2025),
      "2025-03" -> PartSpan.OfMonth(YearMonth.of(2025, 3))
    )
    for (text, span) <- spans do
      PartSpan.parse(text) shouldBe Some(span)
      span.text shouldBe text
  }

  it should "not be read from anything else" in {
    for text <- Seq("2025-13", "25", "20250", "alltime", "") do
      withClue(text)(PartSpan.parse(text) shouldBe None)
  }

  "A part's name" should "give its file's name" in {
    def file(span: PartSpan) = PartName(November, "ukwiki", span).fileName
    file(PartSpan.OfYear(2025)) shouldBe "2026-11.ukwiki.2025.tsv.bz2"
    file(PartSpan.AllTime) shouldBe "2026-11.ukwiki.all-time.tsv.bz2"
    file(PartSpan.OfMonth(YearMonth.of(2025, 3))) shouldBe "2026-11.ukwiki.2025-03.tsv.bz2"
  }
