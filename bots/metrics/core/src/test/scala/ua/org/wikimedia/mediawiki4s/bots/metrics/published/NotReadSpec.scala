package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class NotReadSpec extends AnyFlatSpec with Matchers:

  "A reason" should "be known by an id of its own, in words that a file can keep" in {
    val ids = Reason.values.toVector.map(_.id)
    ids.distinct shouldBe ids
    ids.filterNot(_.matches("[a-z]+(-[a-z]+)*")) shouldBe empty
    Reason.values.foreach(reason => Reason.of(reason.id) shouldBe Some(reason))
    Reason.of("example") shouldBe None
  }

  it should "say in English what a note tells, with the values of the note" in {
    NotRead("2025 Results!B4", Reason.NotWhole).why shouldBe "not a whole number"
    NotRead("Headings", Reason.OtherYears, Vector("$2024", "2025")).why shouldBe
      "they name $2024; read as 2025"
    NotRead("Headings", Reason.OtherYears).why shouldBe "they name ; read as "
  }
