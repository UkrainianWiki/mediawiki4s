package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Measured, TrialNumbers}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class TrialsTextSpec extends AnyFlatSpec with Matchers:

  private val numbers =
    TrialNumbers(Some(Measured(0.86698, 0.8671, 0.00012)), None, Some(Measured(0.7, 0.7, 0.0)))
  private val tried = TriedRow(
    "rules/light-stop.rq",
    "accepted",
    "possible overlap falls",
    Some(numbers),
    Some(1200),
    Some(0),
    Some("Physics > Light -1,200"),
    Vector.empty
  )

  private def cells(row: TriedRow): Vector[String] =
    TrialsText(Vector(row), Vector.empty).last.split(" {2,}").toVector

  "The table of several entries" should "give each a line with its numbers and changes" in {
    cells(tried) shouldBe Vector(
      "rules/light-stop.rq",
      "accepted",
      "possible overlap falls",
      "0.867 (+0.0001)",
      "0.700 (0.0000)",
      "+1,200",
      "0",
      "Physics > Light -1,200"
    )
  }

  it should "leave the numbers of one that is not tried empty" in {
    val lock = Entry.OfMark(Mark.Lock(CategoryName("Gone"), "made up"))
    val row = TriedRow.untried(lock, "not tried", "no category Gone in the run")
    cells(row) shouldBe Vector("lock Gone", "not tried", "no category Gone in the run")
  }

  it should "cut a long reason between two characters, and say so" in {
    // Each of these is two UTF-16 units long.
    val sign = "\ud83c\udf0a"
    val by = cells(tried.copy(by = sign * 91))(2)
    by shouldBe sign * 89 + "…"
    cells(tried.copy(by = sign * 90))(2) shouldBe sign * 90
    TrialsText(Vector(tried), Vector.empty)(1) should include("test the one entry")
  }

  it should "give the notes of those that have some, below" in {
    val notes = Vector("a" -> Vector("warning: one", "two"), "b" -> Vector.empty)
    TrialsText(Vector(tried), notes).takeRight(4) shouldBe
      Vector("", "notes:", "  a: warning: one", "  a: two")
    TrialsText(Vector(tried), notes).head should startWith("1 entry, ")
  }
