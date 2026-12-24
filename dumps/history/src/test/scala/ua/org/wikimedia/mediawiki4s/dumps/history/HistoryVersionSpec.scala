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

  private def overlaps(span: PartSpan, from: String, until: String): Boolean =
    span.overlaps(Instant.parse(from), Instant.parse(until))

  it should "overlap a time that shares an instant with it, in UTC" in {
    val year = PartSpan.OfYear(2025)
    overlaps(year, "2024-06-01T00:00:00Z", "2025-01-01T00:00:00Z") shouldBe false
    overlaps(year, "2024-06-01T00:00:00Z", "2025-01-01T00:00:00.001Z") shouldBe true
    overlaps(year, "2025-12-31T23:59:59.999Z", "2026-02-01T00:00:00Z") shouldBe true
    overlaps(year, "2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z") shouldBe false
    overlaps(year, "2025-03-01T00:00:00Z", "2025-03-02T00:00:00Z") shouldBe true
    overlaps(year, "2024-03-01T00:00:00Z", "2026-03-02T00:00:00Z") shouldBe true
    val (from, until) = ("2024-12-31T22:00:00Z", "2026-01-01T00:00:00Z")
    overlaps(PartSpan.OfYear(2024), from, until) shouldBe true
    overlaps(PartSpan.OfYear(2026), from, until) shouldBe false
  }

  it should "overlap by its edges when it is a month, and always when it is all time" in {
    val december = PartSpan.OfMonth(YearMonth.of(2025, 12))
    overlaps(december, "2025-11-01T00:00:00Z", "2025-12-01T00:00:00Z") shouldBe false
    overlaps(december, "2025-11-01T00:00:00Z", "2025-12-01T00:00:01Z") shouldBe true
    overlaps(december, "2025-12-31T23:59:59Z", "2026-02-01T00:00:00Z") shouldBe true
    overlaps(december, "2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z") shouldBe false
    overlaps(PartSpan.AllTime, "1999-01-01T00:00:00Z", "1999-01-02T00:00:00Z") shouldBe true
  }

  it should "overlap no time that is empty or ends before it starts" in {
    val spans =
      Seq(PartSpan.AllTime, PartSpan.OfYear(2025), PartSpan.OfMonth(YearMonth.of(2025, 3)))
    for span <- spans do
      withClue(span.text) {
        overlaps(span, "2025-03-05T00:00:00Z", "2025-03-05T00:00:00Z") shouldBe false
        overlaps(span, "2025-03-06T00:00:00Z", "2025-03-05T00:00:00Z") shouldBe false
      }
  }

  "A part's name" should "give its file's name" in {
    def file(span: PartSpan) = PartName(November, "ukwiki", span).fileName
    file(PartSpan.OfYear(2025)) shouldBe "2026-11.ukwiki.2025.tsv.bz2"
    file(PartSpan.AllTime) shouldBe "2026-11.ukwiki.all-time.tsv.bz2"
    file(PartSpan.OfMonth(YearMonth.of(2025, 3))) shouldBe "2026-11.ukwiki.2025-03.tsv.bz2"
  }
