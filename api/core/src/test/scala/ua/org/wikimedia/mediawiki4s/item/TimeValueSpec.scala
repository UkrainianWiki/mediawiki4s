package ua.org.wikimedia.mediawiki4s.item

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Calendar.{Gregorian, Julian}

class TimeValueSpec extends AnyFlatSpec with Matchers:

  private def parsed(
      time: String,
      precision: Int = TimePrecision.Day,
      calendar: Calendar = Gregorian
  ): Option[TimeValue] = TimeValue.parse(time, precision, calendar.model)

  "TimeValue.parse" should "read every precision from 0 to 11" in {
    for precision <- 0 to 11 do
      parsed("+1956-11-25T00:00:00Z", precision).map(_.precision) shouldBe Some(precision)
    for precision <- Vector(-1, 12) do parsed("+1956-11-25T00:00:00Z", precision) shouldBe None
  }

  it should "read years before the era as Wikibase writes them" in {
    parsed("-0001-00-00T00:00:00Z", TimePrecision.Year).map(_.year) shouldBe Some(-1L)
    parsed("-13798000000-00-00T00:00:00Z", TimePrecision.BillionYears).map(_.year) shouldBe
      Some(-13798000000L)
    parsed("+0000-00-00T00:00:00Z", TimePrecision.Century).map(_.year) shouldBe Some(0L)
    parsed(s"+${TimeValue.LongestYear}-00-00T00:00:00Z", 0).map(_.year) shouldBe
      Some(TimeValue.LongestYear)
    parsed(s"+1${"0" * 16}-00-00T00:00:00Z", 0) shouldBe None
  }

  it should "keep month and day as written, known only to the precision" in {
    val bare = TimeValue(1956, 0, 0, TimePrecision.Year, Gregorian)
    parsed("+1956-00-00T00:00:00Z", TimePrecision.Year) shouldBe Some(bare)
    val first = parsed("+1956-01-01T00:00:00Z", TimePrecision.Year).get
    first shouldBe TimeValue(1956, 1, 1, TimePrecision.Year, Gregorian)
    (first.yearKnown, first.monthKnown, first.dayKnown) shouldBe (true, false, false)
    first.sameDate(bare) shouldBe true
    val month = parsed("+1956-11-00T00:00:00Z", TimePrecision.Month).get
    (month.monthKnown, month.dayKnown) shouldBe (true, false)
    parsed("+1956-11-25T00:00:00Z").map(_.dayKnown) shouldBe Some(true)
    parsed("+1900-00-00T00:00:00Z", TimePrecision.Century).map(_.yearKnown) shouldBe Some(false)
  }

  it should "take a 30 February" in {
    parsed("+2001-02-30T00:00:00Z").map(_.day) shouldBe Some(30)
  }

  it should "keep a Julian date in its own year" in {
    parsed("+1700-12-31T00:00:00Z", calendar = Julian) shouldBe
      Some(TimeValue(1700, 12, 31, TimePrecision.Day, Julian))
  }

  it should "give nothing for another calendar or a text that is no time" in {
    val other = "http://www.wikidata.org/entity/Q12138"
    Calendar.of(other) shouldBe None
    TimeValue.parse("+1956-11-25T00:00:00Z", TimePrecision.Day, other) shouldBe None
    val texts = Vector(
      "",
      "soon",
      "1956-11-25T00:00:00Z",
      "+1956-13-01T00:00:00Z",
      "+1956-01-32T00:00:00Z",
      "+1956-00-05T00:00:00Z",
      "+1956-11-25",
      "+1956-11-25T00:00:00",
      "+1956-11-25T0:00:00Z",
      "+1956-11-25T00:00:00Z ",
      "+-11-25T00:00:00Z"
    )
    for text <- texts do withClue(s"$text: ")(parsed(text) shouldBe None)
  }

  it should "know no month or day that is written as none, whatever the precision" in {
    val bare = parsed("+1956-00-00T00:00:00Z").get
    (bare.yearKnown, bare.monthKnown, bare.dayKnown) shouldBe (true, false, false)
    val month = parsed("+1956-11-00T00:00:00Z").get
    (month.monthKnown, month.dayKnown) shouldBe (true, false)
    // They are written differently within their precision, so they are two dates
    bare.sameDate(month) shouldBe false
    month.sameDate(bare) shouldBe false
  }

  "sameDate" should "tell two calendars and two precisions apart" in {
    val day = parsed("+1956-11-25T00:00:00Z").get
    day.sameDate(day) shouldBe true
    day.sameDate(day.copy(calendar = Julian)) shouldBe false
    day.sameDate(day.copy(day = 24)) shouldBe false
    day.sameDate(day.copy(month = 10)) shouldBe false
    day.sameDate(day.copy(year = 1955)) shouldBe false
    val year = parsed("+1956-00-00T00:00:00Z", TimePrecision.Year).get
    year.sameDate(year.copy(precision = TimePrecision.Decade)) shouldBe false
  }
