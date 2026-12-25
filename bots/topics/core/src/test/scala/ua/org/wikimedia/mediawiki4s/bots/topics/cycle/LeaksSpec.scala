package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{ForeignPair, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.MadeGraph
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

class LeaksSpec extends AnyFlatSpec with Matchers:

  private val Many = 20

  // Three subjects come to Ranks by Notions, a vague category that a loop leads back to.
  private val titles =
    Vector("Physics", "Optics", "Biology", "Music", "Songs", "Notions", "Order", "Ranks")
  private val links = Vector(
    "Physics" -> "Optics",
    "Optics" -> "Notions",
    "Biology" -> "Notions",
    "Music" -> "Songs",
    "Songs" -> "Notions",
    "Notions" -> "Order",
    "Order" -> "Notions",
    "Order" -> "Ranks"
  )
  private val made = MadeGraph(titles, links, Vector.empty)
  private val subjects = Vector("Physics", "Biology", "Music")
  private val foreign = subjects.map(ForeignPair(_, "Ranks"))

  private def found(of: MadeGraph, marks: Mark*): Leaks =
    Leaks.of(MadeBook.of(subjects, marks.toVector).copy(foreign = foreign).decider(of), Many)

  private def titlesOf(of: MadeGraph, leaks: Leaks): Vector[(String, Int, Int)] =
    leaks.findings.map(leak => (of.graph.title(leak.category), leak.ways, leak.subjects))

  private def names(of: MadeGraph, way: Vector[LinkId]): Vector[String] =
    way.map(MadeTopic.name(of, _))

  "The first leak" should "be the category that the ways of all subjects come together in" in {
    titlesOf(made, found(made)) shouldBe
      Vector(("Notions", 3, 3), ("Order", 3, 3), ("Optics", 1, 1), ("Songs", 1, 1))
    found(made).ways shouldBe 3
  }

  it should "come with the longest way as its example" in {
    names(made, found(made).findings.head.example) shouldBe
      Vector("Physics > Optics", "Optics > Notions", "Notions > Order", "Order > Ranks")
  }

  it should "be gone after the lock that it offers" in {
    val lock = found(made).findings.head.lock
    lock.line shouldBe
      "lock\tCategory:Notions\t3 ways lead through it to categories foreign to 3 subjects"
    found(made, lock) shouldBe Leaks(Vector.empty, 0, 0, Vector.empty)
  }

  "Ways" should "not be taken over a stopped link" in {
    val stop = MadeTopic.marks(Direction.Stop, Vector("Biology" -> "Notions"))
    titlesOf(made, found(made, stop*)).head shouldBe (("Notions", 2, 2))
  }

  they should "count more than subjects" in {
    val pairs = Vector("Ranks", "Order").map(ForeignPair("Physics", _)) :+
      ForeignPair("Biology", "Notions")
    val leaks =
      Leaks.of(MadeBook.of(subjects, Vector.empty).copy(foreign = pairs).decider(made), Many)
    titlesOf(made, leaks) shouldBe Vector(("Optics", 2, 1), ("Notions", 2, 1), ("Order", 1, 1))
    // A foreign category right below its subject has no place between.
    names(made, leaks.direct) shouldBe Vector("Biology > Notions")
    leaks.ways shouldBe 3
  }

  "The leaks" should "be as many as asked for, the others counted" in {
    val book = MadeBook.of(subjects, Vector.empty).copy(foreign = foreign)
    val leaks = Leaks.of(book.decider(made), 1)
    titlesOf(made, leaks) shouldBe Vector(("Notions", 3, 3))
    leaks.leftOut shouldBe 3
  }

  they should "not depend on the order of the input" in {
    val turned = MadeGraph(titles.reverse, links.reverse, Vector.empty)
    val other = MadeBook.of(subjects.reverse, Vector.empty).copy(foreign = foreign.reverse)
    val leaks = Leaks.of(other.decider(turned), Many)
    titlesOf(turned, leaks).take(2) shouldBe titlesOf(made, found(made)).take(2)
    titlesOf(turned, leaks).toSet shouldBe titlesOf(made, found(made)).toSet
  }
