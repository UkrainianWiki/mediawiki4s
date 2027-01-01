package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Dates, quantities and coordinates as Wikibase writes them, each by itself. */
class ValueTextsSpec extends AnyFlatSpec with Matchers:

  private object Words extends TimeText.Words:
    def message(key: String, year: String): String = s"$key($year)"
    def month(number: Int): String = s"M$number"
    def day(number: Int, month: Int): String = s"$number of M$month"

  private def time(value: String, precision: Int): String = TimeText.of(value, precision, Words)

  "A date" should "be written as far as it is known" in {
    time("+2001-02-03T00:00:00Z", 11) shouldBe "3 of M2 2001"
    time("+2001-02-03T00:00:00Z", 10) shouldBe "M2 2001"
    time("+2001-02-03T00:00:00Z", 9) shouldBe "2001"
    time("+1957-00-00T00:00:00Z", 8) shouldBe "10annum(1950)"
    time("+1901-00-00T00:00:00Z", 7) shouldBe "century(20)"
    time("+1900-00-00T00:00:00Z", 7) shouldBe "century(19)"
    time("+0988-00-00T00:00:00Z", 6) shouldBe "millennium(1)"
    time("+25000-00-00T00:00:00Z", 5) shouldBe "annum(30000)"
    time("+13798000000-00-00T00:00:00Z", 0) shouldBe "Gannum(14)"
  }

  it should "tell the era before ours, and that of a short year" in {
    time("-0044-03-15T00:00:00Z", 11) shouldBe "15 of M3 BCE(44)"
    time("-0044-00-00T00:00:00Z", 7) shouldBe "BCE-century(1)"
    time("+0079-08-24T00:00:00Z", 11) shouldBe "24 of M8 CE(79)"
    time("+0100-08-24T00:00:00Z", 9) shouldBe "100"
    time("+0000-00-00T00:00:00Z", 9) shouldBe "CE(0)"
  }

  it should "fall back to the year when that is too small for its precision" in {
    time("+0005-00-00T00:00:00Z", 8) shouldBe "CE(5)"
    time("-2001-00-00T00:00:00Z", 3) shouldBe "BCE(2001)"
  }

  it should "stay as it is kept when a part is missing or it is known to the hour" in {
    time("+2001-00-00T00:00:00Z", 11) shouldBe "+2001-00-00T00:00:00Z"
    time("+2001-02-00T00:00:00Z", 11) shouldBe "+2001-02-00T00:00:00Z"
    time("+2001-00-00T00:00:00Z", 10) shouldBe "+2001-00-00T00:00:00Z"
    time("+2001-02-03T04:05:06Z", 14) shouldBe "+2001-02-03T04:05:06Z"
  }

  private def quantity(amount: String, bounds: (String, String)*): String =
    QuantityText.of(
      BigDecimal(amount),
      amount,
      bounds.headOption.map(bound),
      number => s"<$number>"
    )

  private def bound(one: (String, String)): QuantityText.Bounds =
    val (lower, upper) = one
    QuantityText.Bounds(BigDecimal(lower), BigDecimal(upper))

  "A quantity" should "keep its digits when nothing is known of its margin" in {
    quantity("1.50") shouldBe "<1.50>"
    quantity("-12345.6789") shouldBe "<-12345.6789>"
    quantity("0") shouldBe "<0>"
  }

  it should "have an exact margin, the larger of the two, without zeros at its end" in {
    quantity("1234.50", "1234.4" -> "1234.60") shouldBe "<1234.5>±<0.1>"
    quantity("5", "3" -> "6") shouldBe "<5>±<2>"
    quantity("5", "5" -> "5") shouldBe "<5>±<0>"
    quantity("1000", "900" -> "1100") shouldBe "<1000>±<100>"
  }

  private def place(latitude: Double, longitude: Double, precision: Double): String =
    CoordinateText.of(latitude, longitude, Some(precision))

  "Coordinates" should "be as exact as their precision" in {
    place(50.45, 30.5233, 1.0 / 3600) shouldBe """50°27'0"N, 30°31'24"E"""
    place(50.45, 30.5233, 0.0001) shouldBe """50°27'0.0"N, 30°31'23.9"E"""
    place(50.45, 30.5233, 1) shouldBe "50°N, 31°E"
    place(50.45, 30.5233, 0.1) shouldBe "50°30'N, 30°30'E"
    place(50.45, 30.5233, 1e-9) shouldBe """50°27'0.000000"N, 30°31'23.880000"E"""
  }

  it should "be to the second when their precision tells nothing" in {
    CoordinateText.of(-33.8688, 151.2093, None) shouldBe """33°52'8"S, 151°12'33"E"""
    place(-33.8688, 151.2093, 0) shouldBe """33°52'8"S, 151°12'33"E"""
    place(-33.8688, 151.2093, -0.1) shouldBe """33°52'8"S, 151°12'33"E"""
  }

  it should "have no direction below zero for what is rounded to it" in {
    place(-0.00001, -0.00001, 1.0 / 3600) shouldBe """0°0'0"N, 0°0'0"E"""
    place(-0.5, 0.5, 1) shouldBe "1°S, 1°E"
  }
