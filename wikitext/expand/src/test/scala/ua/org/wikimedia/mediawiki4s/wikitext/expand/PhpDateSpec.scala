package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.{LocalDateTime, ZoneOffset}

import org.scalatest.concurrent.{Signaler, ThreadSignaler, TimeLimits}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}

class PhpDateSpec extends AnyFlatSpec with Matchers with TimeLimits:

  private given Signaler = ThreadSignaler

  private def read(text: String): Option[String] =
    PhpDate
      .read(text, ReadDate.Now)
      .map(seconds => LocalDateTime.ofEpochSecond(seconds, 0, ZoneOffset.UTC).toString)

  "PhpDate" should "read what pages give" in {
    read("now - 9 days") shouldBe Some("2025-12-24T03:04:05")
    read("last year") shouldBe Some("2025-01-02T03:04:05")
    read("2025-01-01+90000 second") shouldBe Some("2025-01-02T01:00")
    read("12.3.2020") shouldBe Some("2020-03-12T00:00")
    read("1.5.20") shouldBe Some("2026-01-02T01:05:20")
    read("31.02.2020") shouldBe Some("2020-03-02T00:00")
    read("first day of next month") shouldBe Some("2026-02-01T03:04:05")
  }

  it should "refuse what PHP refuses" in {
    Vector("1 січня 2020", "2020-13-45", "20200", "5", "foo", "2020-01-01 25:00").foreach: text =>
      withClue(text)(read(text) shouldBe None)
  }

  it should "read the saved dates as PHP does" in {
    ReadDate.saved.map(_.text).take(ReadDate.cases.size) shouldBe ReadDate.cases
    ReadDate.saved should have size (ReadDate.cases.size + ReadDate.Random)
    val different = ReadDate.saved.flatMap(_.difference)
    withClue(different.take(20).mkString("\n", "\n", "\n"))(different.size shouldBe 0)
  }

  it should "end soon with long texts" in {
    val many = 300_000
    val texts = Vector(
      " ",
      "\t",
      "+",
      "-",
      ".",
      ",",
      "(",
      "1",
      "a",
      "@",
      "now ",
      "1 day ",
      "may ",
      "- ",
      " 1",
      ". "
    )
      .flatMap(piece => Vector(piece * many, s"2020${piece * many}x", s"may${piece * many}1 day"))
    failAfter(Span(30, Seconds))(texts.foreach(read)): Unit
  }
