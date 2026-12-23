package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class CardTextSpec extends AnyFlatSpec with Matchers:

  private val first = LocalDate.of(2025, 1, 1)
  private val last = LocalDate.of(2025, 12, 31)

  "forWiki" should "give the Ukrainian texts of a whole year" in {
    val text = CardText.forWiki("uk.wikipedia", first, last)
    text.title shouldBe "Найпопулярніші статті української Вікіпедії"
    text.period shouldBe "2025"
    text.footer should include("1 січня 2025")
    text.footer should include("31 грудня 2025")
    text.views(765011) shouldBe "765\u00a0011"
  }

  it should "name both days of a period that is not a calendar year" in {
    CardText.forWiki("uk.wikipedia", first, LocalDate.of(2025, 3, 31)).period shouldBe
      "1 січня 2025 — 31 березня 2025"
  }

  it should "fall back to English for a language without texts" in {
    val text = CardText.forWiki("de.wikipedia", first, last)
    text.title shouldBe "Most read articles of de.wikipedia"
    text.footer should include("January 1, 2025")
    text.footer should include("December 31, 2025")
    text.views(765011) shouldBe "765,011"
  }

  "apply" should "take a footer without the days' places as it is" in {
    CardText("uk.wikipedia", first, last, Map("card.footer" -> "Plain")).footer shouldBe "Plain"
  }

  it should "take the title of the wiki's project only" in {
    CardText("uk.wikisource", first, last, Map("card.title.wikipedia" -> "W")).title shouldBe
      "Most read articles of uk.wikisource"
  }
