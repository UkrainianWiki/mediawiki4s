package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.w3c.dom.{Document, Element}

class CardSvgSpec extends AnyFlatSpec with Matchers:

  private val text =
    CardText.forWiki("uk.wikipedia", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))
  private val logo = Logo(Array[Byte](1, 2, 3), 200, 100)

  private def card(rows: Int, first: String = "Україна") =
    Card(
      text,
      Vector.tabulate(rows)(i =>
        CardRow(i + 1, if i == 0 then first else s"Стаття ${i + 1}", 1000000L - i * 90000L)
      ),
      Look.All.flatMap(_.logoFiles).map(_ -> logo).toMap
    )

  private def parsed(svg: String): Document =
    DocumentBuilderFactory.newInstance
      .newDocumentBuilder()
      .parse(ByteArrayInputStream(svg.getBytes(UTF_8)))

  private def byId(document: Document, id: String): Option[Element] =
    val all = document.getElementsByTagName("*")
    (0 until all.getLength).map(all.item(_).asInstanceOf[Element]).find(_.getAttribute("id") == id)

  private def number(element: Element, name: String) = element.getAttribute(name).toDouble

  "barWidths" should "follow the views but never fall short of the text" in {
    CardSvg.barWidths(
      Vector(CardRow(1, "a", 1000), CardRow(2, "b", 500), CardRow(3, "c", 10)),
      700,
      Vector(0, 0, 200)
    ) shouldBe Vector(700.0, 350.0, 200.0)
  }

  "render" should "name every layer of a full card" in {
    for look <- Look.All; shape <- Shape.values do
      val document = parsed(CardSvg.render(card(10), look, shape, FixedMeasure))
      val ids = Vector("#title", "#period", "#footer") ++
        (1 to 10).flatMap(n => Vector(s"#rank.$n", s"#name.$n", s"#views.$n", s"#bar.$n"))
      ids.filter(byId(document, _).isEmpty) shouldBe empty
  }

  it should "draw only the rows there are" in {
    val document = parsed(CardSvg.render(card(3), Look.Blue, Shape.Square, FixedMeasure))
    byId(document, "#bar.3") shouldBe defined
    byId(document, "#bar.4") shouldBe empty
  }

  it should "escape a name" in {
    val document =
      parsed(CardSvg.render(card(2, "AT&T <x>"), Look.Blue, Shape.Square, FixedMeasure))
    byId(document, "#name.1").map(_.getTextContent) shouldBe Some("AT&T <x>")
  }

  it should "shrink and then cut a name too long for the widest bar" in {
    for shape <- Shape.values do
      val document =
        parsed(CardSvg.render(card(10, "Довга назва " * 20), Look.Codex, shape, FixedMeasure))
      val name = byId(document, "#name.1").get
      val bar = byId(document, "#bar.1").get
      val views = byId(document, "#views.1").get
      name.getTextContent should endWith("…")
      val nameEnd =
        number(name, "x") + FixedMeasure.width(
          name.getTextContent,
          Look.Codex.regular,
          number(name, "font-size")
        )
      val viewsStart = number(views, "x") -
        FixedMeasure.width(views.getTextContent, Look.Codex.regular, number(views, "font-size"))
      nameEnd should be < viewsStart
      number(views, "x") should be <= number(bar, "x") + number(bar, "width")
  }

  it should "draw each look's colours and corners" in {
    val blue = CardSvg.render(card(3), Look.Blue, Shape.Square, FixedMeasure)
    blue should (include("#004aad") and include("<line"))
    val codex = CardSvg.render(card(3), Look.Codex, Shape.Square, FixedMeasure)
    codex should (include("#36c") and include("rx=\"2\"") and not include "<line")
  }

  it should "write the title in capitals in the blue look only" in {
    def title(look: Look) =
      val document = parsed(CardSvg.render(card(3), look, Shape.Square, FixedMeasure))
      byId(document, "#title").get.getTextContent.trim.split("\\s+").mkString(" ")
    title(Look.Blue) shouldBe text.title.toUpperCase(text.locale)
    title(Look.Codex) shouldBe text.title
  }

  it should "put the logos beside the bars on a square and under them on a story" in {
    val square = parsed(CardSvg.render(card(10), Look.Blue, Shape.Square, FixedMeasure))
    number(byId(square, "#logo.1").get, "x") should be > CardSvg.barArea(Shape.Square)
    val story = parsed(CardSvg.render(card(10), Look.Blue, Shape.Story, FixedMeasure))
    val lastBar = byId(story, "#bar.10").get
    number(byId(story, "#logo.1").get, "y") should be >
      number(lastBar, "y") + number(lastBar, "height")
  }
