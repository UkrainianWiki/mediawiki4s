package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.PaymentTables

class ReplacingSpec extends AnyFlatSpec with Matchers with PaymentTables:

  private def again(tables: (String, Set[String])*)(name: String): Vector[String] =
    Replacing
      .of(tables.toVector.map((of, replaces) => named(of).copy(replaces = replaces)))
      .countAgain(name)

  "A table that is taken away" should "tell those that are counted again, by a chain too" in {
    val chain = again("a" -> Set.empty, "b" -> Set("a"), "c" -> Set("b"))
    chain("c") shouldBe Vector("b")
    // Then nothing says of the first that another stands in its place.
    chain("b") shouldBe Vector("a")
    chain("a") shouldBe empty
    val both = again("a" -> Set.empty, "b" -> Set("a"), "c" -> Set("a", "b"))
    both("c") shouldBe Vector("b")
    both("b") shouldBe empty
    val two = again("a" -> Set.empty, "b" -> Set("a"), "c" -> Set("a"))
    two("b") shouldBe empty
    again("a" -> Set.empty, "b" -> Set.empty)("b") shouldBe empty
  }
