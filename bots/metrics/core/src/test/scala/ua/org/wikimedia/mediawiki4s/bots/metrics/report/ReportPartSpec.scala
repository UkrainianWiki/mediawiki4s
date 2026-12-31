package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Direction, Programme}

class ReportPartSpec extends AnyFlatSpec with Matchers:

  private val First = Direction("first", "First", 1, 1, 1, 10)
  private val Second = Direction("second", "Second", 1, 1, 1, 10)

  private def programme(id: String, direction: Direction, section: Option[String]): Programme =
    Programme(id, s"$id name", direction.id, 1, section)

  private def parts(programmes: Programme*): Vector[(String, String, Vector[String])] =
    ReportPart
      .of(programmes.toVector, Vector(First, Second))
      .map(part => (part.direction.name, part.name, part.programmes))

  "The parts of the report" should "be the programmes where no programme of the direction has a section" in {
    parts(programme("b", First, None), programme("a", First, None)) shouldBe
      Vector(("First", "b name", Vector("b")), ("First", "a name", Vector("a")))
  }

  it should "be the sections by their first rows, and then the programmes without one" in {
    parts(
      programme("alone", First, None),
      programme("late", First, Some("Late")),
      programme("early", First, Some("Early")),
      programme("late-too", First, Some("Late"))
    ) shouldBe Vector(
      ("First", "Late", Vector("late", "late-too")),
      ("First", "Early", Vector("early")),
      ("First", "alone name", Vector("alone"))
    )
  }

  it should "follow the order of the directions, each with sections of its own" in {
    parts(
      programme("b", Second, Some("Meetings")),
      programme("c", Second, None),
      programme("a", First, Some("Meetings"))
    ) shouldBe Vector(
      ("First", "Meetings", Vector("a")),
      ("Second", "Meetings", Vector("b")),
      ("Second", "c name", Vector("c"))
    )
  }
