package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.{LocalDate, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.pageviews.DumpSpan

class ProgressSpec extends AnyFlatSpec with Matchers:

  private val November = DumpSpan.Month(YearMonth.of(2026, 11))
  private val Day = DumpSpan.Day(LocalDate.of(2026, 12, 7))

  "Event" should "have a line for what is told and none for a step on the way" in {
    Event.Line("reading 2 files").line shouldBe Some("reading 2 files")
    Event.Counted(November, 11, 12).line shouldBe
      Some("page views of November 2026 (11 of 12)")
    Event.Counted(Day, 12, 12).line shouldBe Some("page views of 7 December 2026 (12 of 12)")
    Event.Advanced(Progress(Phase.Changes, 3, Some(9))).line shouldBe None
  }

  "Spans.fetching" should "say how many months and days are fetched" in {
    Spans.fetching(Vector(November)) shouldBe "fetching the page views of 1 month"
    Spans.fetching(Vector(November, November, Day)) shouldBe
      "fetching the page views of 2 months and 1 day"
    Spans.fetching(Vector(Day, Day)) shouldBe "fetching the page views of 2 days"
  }

  "Progress.percent" should "be the whole part done, none without a total" in {
    Progress(Phase.Views, 1, Some(3)).percent shouldBe Some(33)
    Progress(Phase.Views, 3, Some(3)).percent shouldBe Some(100)
    // The last id is a guess of the end: what goes past it is no more than all.
    Progress(Phase.Redirects, 12, Some(10)).percent shouldBe Some(100)
    Progress(Phase.Articles, 500, None).percent shouldBe None
    Progress(Phase.Targets, 0, Some(0)).percent shouldBe None
  }

  "Progress.meter" should "tell a step only when the whole percent has changed" in {
    val told = Vector.newBuilder[Long]
    val meter = Progress.meter(Phase.Redirects, 1000, progress => (told += progress.done): Unit)
    (1L to 30L).foreach(meter)
    told.result() shouldBe Vector(1L, 10L, 20L, 30L)
  }
