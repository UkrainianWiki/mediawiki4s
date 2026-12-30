package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import PluralRules.Count

class PluralRulesSpec extends AnyFlatSpec with Matchers:

  private def forms(rules: String, numbers: String*): Vector[Int] =
    val read = PluralRules.parse(rules, isOfWhole = false)
    numbers.toVector.map(number => read.form(Count(number, isWhole = true)))

  "The rules of plurals" should "give the first form whose rule holds, and the last for none" in {
    forms("n = 1|n = 2", "1", "2", "3") shouldBe Vector(0, 1, 2)
    forms("", "1") shouldBe Vector(0)
    forms("i = 0,1", "0", "1", "2", "1.5") shouldBe Vector(0, 0, 1, 0)
    forms("n = 0,1 or i = 0 and f = 1", "0.1", "0.2", "1") shouldBe Vector(0, 1, 0)
  }

  they should "take a range for whole numbers only" in {
    forms("n = 2..4", "2", "3", "4", "5", "2.5", "3.0") shouldBe Vector(0, 0, 0, 1, 1, 0)
    forms("n != 2..4", "2", "2.5", "5") shouldBe Vector(1, 0, 0)
    forms("n % 10 = 3..4,9 and n % 100 != 10..19,70..79", "3", "9", "13", "79", "103") shouldBe
      Vector(0, 0, 1, 1, 0)
  }

  they should "go by the text of a number, whose zeros count" in {
    forms("i = 1 and v = 0", "1", "1.0", "-1") shouldBe Vector(0, 1, 0)
    forms("t != 0", "1.0", "1.50") shouldBe Vector(1, 0)
    forms("v = 2 and f = 50", "1.50", "1.5") shouldBe Vector(0, 1)
  }

  they should "give the last form for what is no plain number" in {
    forms("n != 5", "INF", "NAN", "", "1.0E+25") shouldBe Vector(1, 1, 1, 1)
    forms("n != 5", "99999999999999999999999") shouldBe Vector(0)
  }

  they should "give the form of many for a fraction and a negative number where they are PHP code" in {
    val rules = PluralRules.parse("n = 1|n != 0", isOfWhole = true)
    Vector("1", "2", "0")
      .map(text => rules.form(Count(text, isWhole = true))) shouldBe Vector(0, 1, 2)
    rules.form(Count("-1", isWhole = true)) shouldBe 1
    Vector("1", "0", "INF")
      .map(text => rules.form(Count(text, isWhole = false))) shouldBe Vector(1, 1, 1)
  }

  they should "be refused when they do not read" in {
    for rules <- Vector("n", "n = ", "n = 1 and", "x = 1", "n = 1 n = 2", "n ~ 1", "n % 0 = 1") do
      withClue(rules):
        an[IllegalArgumentException] should be thrownBy PluralRules.parse(rules, isOfWhole = false)
  }
