package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.time.{DateTimeException, Instant}

class TimesSpec extends AnyFlatSpec with Matchers:

  "a time" should "be 14 digits in UTC" in:
    val at = Instant.parse("2026-01-02T03:04:05Z")

    Times.read("20260102030405") shouldBe at
    Times.write(at) shouldBe "20260102030405"
    Times.write(at.plusMillis(999)) shouldBe "20260102030405"

  it should "be rounded up to a whole second when asked to" in:
    val at = Instant.parse("2026-01-02T03:04:59Z")

    Times.writeUp(at) shouldBe "20260102030459"
    Times.writeUp(at.plusNanos(1)) shouldBe "20260102030500"
    Times.writeUp(at.plusMillis(999)) shouldBe "20260102030500"
    Times.writeUp(Instant.parse("1969-12-31T23:59:58.5Z")) shouldBe "19691231235959"

  it should "not read from another text, nor from a day that no calendar has" in:
    val unread =
      Vector("", "secret", "2026010203040", "202601020304055", "20260230000000", "infinity")
    for text <- unread do a[DateTimeException] should be thrownBy Times.read(text)

  it should "be refused when its year has no four digits" in:
    for at <- Vector(Instant.MIN, Instant.MAX, Instant.parse("+10000-01-01T00:00:00Z")) do
      an[IllegalArgumentException] should be thrownBy Times.write(at)
      an[IllegalArgumentException] should be thrownBy Times.writeUp(at)
    an[IllegalArgumentException] should be thrownBy
      Times.writeUp(Instant.parse("9999-12-31T23:59:59.5Z"))
    Times.write(Instant.parse("9999-12-31T23:59:59Z")) shouldBe "99991231235959"
