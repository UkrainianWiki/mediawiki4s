package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.time.{Instant, LocalDate}
import javax.xml.parsers.DocumentBuilderFactory

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.w3c.dom.Element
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

  /** The SHA-256 of the folder's cards of three rows, in [[Look.All]] and [[Shape]] order. */
  private val FolderCards = Vector(
    "183bdb2778e44b1e8ce3bd3e0e11bd185585009fd1e7b36428f4f0529f3385cb",
    "563ed206ec4c7daa8d6677584431740636283ffc2f97e4080e70a6c3f0367676",
    "e25680f132b77a2f929ac3144513d84e5b98ed59bde88b86388d06d0949d0c90",
    "203de82561e9f668979a0fcd413462f407872f94d01052da1ed9d3c657b642e7"
  )

  private def sha256(content: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(content.getBytes(UTF_8))
      .map(byte => f"$byte%02x")
      .mkString

  private def elements(svg: String, name: String): Vector[Element] =
    val found = DocumentBuilderFactory.newInstance
      .newDocumentBuilder()
      .parse(ByteArrayInputStream(svg.getBytes(UTF_8)))
      .getElementsByTagName(name)
    (0 until found.getLength).map(found.item(_).asInstanceOf[Element]).toVector

  /** A layer's fill opacity; 1, SVG's default, when it has none. */
  private def opacity(element: Element): Double =
    Some(element.getAttribute("fill-opacity")).filter(_.nonEmpty).fold(1.0)(_.toDouble)

  private def fonts = TestFonts.require()

  private def names(rows: Int) =
    Vector.tabulate(math.min(rows, CardSvg.DefaultRows))(i => s"Назва ${i + 1}")

  /** The cards rendered, then written to `folder`. */
  private def written(
      folder: Path,
      list: Vector[Ranked],
      names: Vector[String],
      barWidth: Option[Int],
      slots: Int
  ): Written =
    Cards.write(folder, Cards.render(list, names, text, Map.empty, fonts, barWidth, slots))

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
    val files = written(folder, rows(12), names(12), None, CardSvg.DefaultRows).files
    files shouldBe Cards.files(folder)
    files.map(_.getFileName.toString).toSet shouldBe
      Set("blue-square.svg", "blue-story.svg", "codex-square.svg", "codex-story.svg", "cards.csv")
    files.filter(_.toString.endsWith(".svg")).foreach { file =>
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
    written(folder, rows(12), names(12).take(5), None, 5)
    String(Files.readAllBytes(folder.resolve("cards.csv")), UTF_8).split("\r\n").length shouldBe 6
  }

  it should "write the rows there are" in {
    val folder = Files.createTempDirectory("cards")
    written(folder, rows(3), names(3), Some(500), CardSvg.DefaultRows)
    String(Files.readAllBytes(folder.resolve("cards.csv")), UTF_8)
      .split("\r\n")
      .toVector
      .lift(1) shouldBe Some("1,Назва 1,3\u00a0000,500w")
  }

  it should "name the names a card had to cut" in {
    val folder = Files.createTempDirectory("cards")
    val long = "Дуже довга назва " * 10
    written(folder, rows(3), Vector(long, "Б", "В"), None, CardSvg.DefaultRows).cut shouldBe
      Vector(long)
  }

  "skipped" should "say why an empty list has no cards" in {
    Cards.skipped(rows(0)) shouldBe Some("no articles: no cards written")
    Cards.skipped(rows(1)) shouldBe None
  }

  "render" should "draw the four cards and the sheet" in {
    val rendered =
      Cards.render(rows(3), names(3), text, Map.empty, fonts, None, CardSvg.DefaultRows)
    rendered.svgs.map(svg => (svg.look, svg.shape)) shouldBe
      (for
        look <- Look.All
        shape <- Shape.values.toVector
      yield (look, shape))
    rendered.svgs.foreach(svg => svg.svg should startWith("<svg"))
    rendered.sheet should include("Назва 1")
    rendered.cut shouldBe empty
  }

  it should "keep the folder's cards byte for byte" in {
    val plain =
      Cards.render(rows(3), names(3), text, Map.empty, fonts, None, CardSvg.DefaultRows)
    val asText = Cards.render(
      rows(3),
      names(3),
      text,
      Map.empty,
      fonts,
      None,
      CardSvg.DefaultRows,
      TextForm.Text
    )
    asText shouldBe plain
    plain.svgs.map(svg => sha256(svg.svg)) shouldBe FolderCards
  }

  it should "outline every text" in {
    def drawn(form: TextForm) =
      Cards.render(rows(3), names(3), text, Map.empty, fonts, None, CardSvg.DefaultRows, form)
    val asText = drawn(TextForm.Text)
    val outlined = drawn(TextForm.Outlines(FontGlyphs(fonts)))
    outlined.svgs should have size 4
    outlined.sheet shouldBe asText.sheet
    outlined.cut shouldBe asText.cut
    asText.svgs.zip(outlined.svgs).foreach { (before, after) =>
      after.svg should (not include "<text" and not include "<tspan")
      val layers = elements(before.svg, "text")
      layers should not be empty
      val paths = elements(after.svg, "path").map(path => path.getAttribute("id") -> path).toMap
      paths.keySet shouldBe layers.map(_.getAttribute("id")).toSet
      for layer <- layers do
        val path = paths(layer.getAttribute("id"))
        path.getAttribute("fill") shouldBe layer.getAttribute("fill")
        opacity(path) shouldBe opacity(layer)
        path.getAttribute("d") should startWith("M")
    }
  }

  it should "render nothing for an empty list, and write nothing of it" in {
    val folder = Files.createTempDirectory("cards")
    val rendered =
      Cards.render(rows(0), Vector.empty, text, Map.empty, fonts, None, CardSvg.DefaultRows)
    rendered shouldBe Rendered(Vector.empty, "", Vector.empty)
    Cards.write(folder, rendered).files shouldBe empty
    Files.list(folder).count shouldBe 0
  }
