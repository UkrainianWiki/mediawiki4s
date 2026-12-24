package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.CardText
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.{CardDescription, CardFiles, ListPage}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.Views
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Every text the bot writes for a wiki in Ukrainian, one in English and one in a language without
  * a file, whole: what is on the wikis already must not change with where the texts are kept.
  */
class TextsSpec extends AnyFlatSpec with Matchers:

  private val from = LocalDate.of(2025, 1, 1)
  private val to = LocalDate.of(2025, 12, 31)
  private val november = LocalDate.of(2025, 11, 30)

  private def table(wiki: String): String =
    val row = Ranked(Article(PageId(1), PageTitle("One")), Views(30, 70), Some(157))
    Render.list(Vector(row), Format.Wiki, Labels.forWiki(wiki), MobileFlag.Default)

  private def headers(wiki: String): Option[String] =
    table(wiki).linesIterator.find(_.startsWith("!"))

  private def described(wiki: String): Option[String] =
    CardFiles
      .description(
        CardDescription(
          wiki,
          from,
          november,
          to,
          "ExampleUser",
          None,
          "Cc-zero",
          Vector(),
          Vector()
        )
      )
      .linesIterator
      .find(_.startsWith("|description="))

  "A wiki in Ukrainian" should "have its texts in Ukrainian" in {
    val wiki = "uk.wikipedia"
    headers(wiki) shouldBe Some("! № !! Стаття !! Перегляди читачів !! Усі перегляди, з ботами")
    ListPage.summary(wiki, from, november) shouldBe
      "Найпопулярніші статті з 2025-01-01 до 2025-11-30 (бот popular, mediawiki4s)"
    described(wiki) shouldBe Some(
      "|description={{en|1=Most read articles of uk.wikipedia from 2025-01-01 to 2025-11-30, " +
        "by readers' views.}}{{uk|1=Найпопулярніші статті uk.wikipedia за переглядами читачів " +
        "з 2025-01-01 до 2025-11-30.}}"
    )
    CardFiles.defaultPrefix(wiki) shouldBe "Найпопулярніші статті uk.wikipedia"
  }

  it should "have its cards in Ukrainian" in {
    val text = CardText.forWiki("uk.wikipedia", from, november)
    text.title shouldBe "Найпопулярніші статті української Вікіпедії"
    text.period shouldBe "1 січня 2025 — 30 листопада 2025"
    text.footer shouldBe
      "Перегляди читачів з 1 січня 2025 до 30 листопада 2025, разом із перенаправленнями, " +
      "без ботів і краулерів. Джерело: дампи переглядів Вікімедіа (dumps.wikimedia.org)."
    text.views(1765011) shouldBe "1\u00a0765\u00a0011"
    CardText.forWiki("uk.wikipedia", from, to).period shouldBe "2025"
  }

  it should "have an English title on the cards of a project without its own" in {
    val text = CardText.forWiki("uk.wikisource", from, november)
    text.title shouldBe "Most read articles of uk.wikisource"
    text.period shouldBe "1 січня 2025 — 30 листопада 2025"
    CardFiles.defaultPrefix("uk.wikisource") shouldBe
      "Найпопулярніші статті uk.wikisource"
  }

  "A wiki in English" should "have its texts in English, described once" in {
    inEnglish("en.wikipedia")
  }

  "A wiki in a language without texts" should "have them in English" in {
    inEnglish("xx.wikipedia")
  }

  private def inEnglish(wiki: String) =
    headers(wiki) shouldBe
      Some("! # !! Article !! Readers' views !! All views, bots included")
    ListPage.summary(wiki, from, november) shouldBe
      "Most read articles, 2025-01-01 to 2025-11-30 (mediawiki4s popular bot)"
    described(wiki) shouldBe Some(
      s"|description={{en|1=Most read articles of $wiki from 2025-01-01 to 2025-11-30, " +
        "by readers' views.}}"
    )
    CardFiles.defaultPrefix(wiki) shouldBe s"Most read articles of $wiki"
    val text = CardText.forWiki(wiki, from, november)
    text.title shouldBe s"Most read articles of $wiki"
    text.period shouldBe "January 1, 2025 — November 30, 2025"
    text.footer shouldBe
      "Readers' views from January 1, 2025 to November 30, 2025, redirects included, bots and " +
      "crawlers left out. Source: Wikimedia page view dumps (dumps.wikimedia.org)."
    text.views(1765011) shouldBe "1,765,011"
    CardText.forWiki(wiki, from, to).period shouldBe "2025"
