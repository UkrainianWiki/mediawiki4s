package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.{Instant, LocalDate}
import javax.xml.parsers.DocumentBuilderFactory

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.Views

class CardsSpec extends AnyFlatSpec with Matchers:

  private val from = LocalDate.of(2025, 1, 1)
  private val to = LocalDate.of(2025, 12, 31)
  private val text = CardText.forWiki("uk.wikipedia", from, to)

  private def report(rows: Int) =
    Report(
      "uk.wikipedia",
      from,
      to,
      Ranking(
        Vector.tabulate(rows)(i =>
          Ranked(Article(PageId(i + 1L), s"Стаття ${i + 1}"), Views(1000L - i, 2000L - i), None)
        ),
        Vector.empty,
        Map.empty,
        Instant.EPOCH,
        RedirectSource.Api
      ),
      1,
      1
    )

  private def rows(count: Int) = report(count).ranking.rows

  private def fonts = TestFonts.require()

  private def names(rows: Int) =
    Vector.tabulate(math.min(rows, CardSvg.DefaultRows))(i => s"Назва ${i + 1}")

  "the cards" should "be drawn as the JDK's layout measures them" in {
    val fonts = TestFonts.require()
    val titles = Vector(
      "Ігор Поклад",
      "AVATAR Tyrone",
      "Taylor Swift",
      "Тарас Шевченко",
      "Дуже довга назва статті, що не вміщується в один рядок картки",
      "Георгій Т. «Ястреб»",
      "Україна",
      "Volodymyr Zelenskyy",
      "Список країн за населенням",
      "Київ"
    )
    val card = Card(
      text,
      titles.zipWithIndex.map((title, i) => CardRow(i + 1, title, 1512000L - i * 97000L)),
      Map.empty,
      CardSvg.DefaultRows
    )
    for
      look <- Look.All
      shape <- Shape.values
    do
      CardSvg.render(card, look, shape, FontMeasure(fonts)) shouldBe
        CardSvg.render(card, look, shape, AwtMeasure(fonts))
  }

  "write" should "write the four cards and the sheet" in {
    val folder = Files.createTempDirectory("cards")
    val written = Cards
      .write(folder, rows(12), names(12), text, Map.empty, fonts, None, CardSvg.DefaultRows)
      .files
    written.map(_.getFileName.toString).toSet shouldBe
      Set("blue-square.svg", "blue-story.svg", "codex-square.svg", "codex-story.svg", "cards.csv")
    written.filter(_.toString.endsWith(".svg")).foreach { file =>
      DocumentBuilderFactory.newInstance
        .newDocumentBuilder()
        .parse(ByteArrayInputStream(Files.readAllBytes(file)))
    }
    val sheet = String(Files.readAllBytes(folder.resolve("cards.csv")), UTF_8)
    sheet.split("\r\n").length shouldBe 1 + CardSvg.DefaultRows
    sheet should include("Назва 1")
  }

  it should "write as many rows as the card holds" in {
    val folder = Files.createTempDirectory("cards")
    Cards.write(folder, rows(12), names(12).take(5), text, Map.empty, fonts, None, 5)
    String(Files.readAllBytes(folder.resolve("cards.csv")), UTF_8).split("\r\n").length shouldBe 6
  }

  it should "write the rows there are" in {
    val folder = Files.createTempDirectory("cards")
    Cards.write(folder, rows(3), names(3), text, Map.empty, fonts, Some(500), CardSvg.DefaultRows)
    String(Files.readAllBytes(folder.resolve("cards.csv")), UTF_8)
      .split("\r\n")
      .toVector
      .lift(1) shouldBe Some("1,Назва 1,3\u00a0000,500w")
  }

  it should "name the names a card had to cut" in {
    val folder = Files.createTempDirectory("cards")
    val long = "Дуже довга назва " * 10
    Cards
      .write(
        folder,
        rows(3),
        Vector(long, "Б", "В"),
        text,
        Map.empty,
        fonts,
        None,
        CardSvg.DefaultRows
      )
      .cut shouldBe
      Vector(long)
  }

  "skipped" should "say why an empty list has no cards" in {
    Cards.skipped(rows(0)) shouldBe Some("no articles: no cards written")
    Cards.skipped(rows(1)) shouldBe None
  }

  "write" should "write nothing for an empty list" in {
    val folder = Files.createTempDirectory("cards")
    Cards
      .write(folder, rows(0), Vector.empty, text, Map.empty, fonts, None, CardSvg.DefaultRows)
      .files shouldBe empty
    Files.list(folder).count shouldBe 0
  }
