package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Made-up names. */
class NameMatchSpec extends AnyFlatSpec with Matchers:

  private val Name = Vector("Example Ivanenko")
  private val Cyrillic = Vector("Приклад Іваненко")

  "matches" should "match a whole name" in {
    NameMatch.matches("A statue by Example Ivanenko, 1960.", Name) shouldBe true
    NameMatch.matches("Скульптор ПРИКЛАД ІВАНЕНКО.", Cyrillic) shouldBe true
    NameMatch.matches("[[File:Monument_Example__Ivanenko.jpg]]", Name) shouldBe true
    NameMatch.matches("Example\nIvanenko's statue", Name) shouldBe true
    NameMatch.matches("by Example Ivanenko", Vector("Other Name", "Example Ivanenko")) shouldBe true
    NameMatch.matches("Example Dem’yanenko", Vector("Example Dem'yanenko")) shouldBe true
  }

  it should "match whole words only" in {
    NameMatch.matches("Example Ivanenkova", Name) shouldBe false
    NameMatch.matches("AnExample Ivanenko", Name) shouldBe false
    NameMatch.matches("Приклад Іваненкова", Cyrillic) shouldBe false
    NameMatch.matches("Example, Ivanenko", Name) shouldBe false
  }

  it should "ignore a one-word name" in {
    NameMatch.matches("Ivanenko made it.", Vector("Ivanenko", " Ivanenko ", "")) shouldBe false
  }
