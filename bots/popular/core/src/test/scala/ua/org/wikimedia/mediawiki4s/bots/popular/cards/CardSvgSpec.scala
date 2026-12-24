package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory
import scala.util.Using

import org.apache.fontbox.ttf.TTFParser
import org.apache.pdfbox.io.RandomAccessReadBuffer
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.w3c.dom.{Document, Element}

class CardSvgSpec extends AnyFlatSpec with Matchers:

  private val text =
    CardText.forWiki("uk.wikipedia", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))
  private val logo = Logo(Array[Byte](1, 2, 3), 200, 100)

  /** `Svg.number` keeps two decimals. */
  private val Rounding = 0.01

  /** How far a place worked out from a text SVG's numbers may be from the exact one: `x` and the
    * outline are each rounded, and so is the font size a width of `width` is taken at.
    */
  private def recomputed(width: Double, size: Double) = Rounding + width / size * Rounding / 2

  /** A line as [[Placed]] draws it. */
  private final case class PlacedLine(text: String, x: Double, baseline: Double)

  /** Draws a text as where it was put, so a spec reads it back. */
  private object Placed extends Glyphs:
    def width(text: String, face: Face, size: Double): Double =
      FixedMeasure.width(text, face, size)
    def outline(text: String, face: Face, size: Double, x: Double, baseline: Double): String =
      s"[$text|${x.toString}|${baseline.toString}]"

  private def placed(path: String): Vector[PlacedLine] =
    "\\[([^|]*)\\|([^|]*)\\|([^\\]]*)\\]".r
      .findAllMatchIn(path)
      .map(found => PlacedLine(found.group(1), found.group(2).toDouble, found.group(3).toDouble))
      .toVector

  private def card(rows: Int, first: String = "Україна") =
    Card(
      text,
      Vector.tabulate(rows)(i =>
        CardRow(i + 1, if i == 0 then first else s"Стаття ${i + 1}", 1000000L - i * 90000L)
      ),
      Look.All.flatMap(_.logoFiles).map(_ -> logo).toMap,
      CardSvg.DefaultRows
    )

  private def parsed(svg: String): Document =
    DocumentBuilderFactory.newInstance
      .newDocumentBuilder()
      .parse(ByteArrayInputStream(svg.getBytes(UTF_8)))

  private def byId(document: Document, id: String): Option[Element] =
    val all = document.getElementsByTagName("*")
    (0 until all.getLength).map(all.item(_).asInstanceOf[Element]).find(_.getAttribute("id") == id)

  private def number(element: Element, name: String) = element.getAttribute(name).toDouble

  /** A text's lines: its `tspan`s, or the text itself. */
  private def lines(element: Element): Vector[String] =
    val spans = element.getElementsByTagName("tspan")
    if spans.getLength == 0 then Vector(element.getTextContent)
    else (0 until spans.getLength).map(spans.item(_).getTextContent).toVector

  /** Where the widest line of a text that starts at its `x` ends. */
  private def end(element: Element, face: Face) =
    val spans = element.getElementsByTagName("tspan")
    val start =
      if spans.getLength == 0 then element else spans.item(0).asInstanceOf[Element]
    number(start, "x") +
      lines(element).map(FixedMeasure.width(_, face, number(element, "font-size"))).max

  "barWidths" should "follow the views but never fall short of the text" in {
    CardSvg.barWidths(
      Vector(CardRow(1, "a", 1000), CardRow(2, "b", 500), CardRow(3, "c", 10)),
      700,
      Vector(0, 0, 200)
    ) shouldBe Vector(700.0, 350.0, 200.0)
  }

  it should "keep the bars in order by lengthening a bar above a longer one" in {
    CardSvg.barWidths(
      Vector(CardRow(1, "a", 1000), CardRow(2, "b", 500), CardRow(3, "c", 400)),
      700,
      Vector(0, 0, 600)
    ) shouldBe Vector(700.0, 600.0, 600.0)
  }

  it should "never make a bar longer than the area" in {
    CardSvg.barWidths(Vector(CardRow(1, "a", 1000)), 700, Vector(900)) shouldBe Vector(700.0)
  }

  "render" should "wrap a long name onto two lines in its bar on a square" in {
    val name = ("Довга назва " * 6).trim
    for look <- Look.All do
      val document = parsed(CardSvg.render(card(10, name), look, Shape.Square, FixedMeasure))
      val element = byId(document, "#name.1").get
      lines(element) should have size 2
      lines(element).mkString(" ") shouldBe name
      end(element, look.regular) should be <
        number(byId(document, "#views.1").get, "x") - FixedMeasure.width(
          lines(byId(document, "#views.1").get).head,
          look.regular,
          number(byId(document, "#views.1").get, "font-size")
        )
  }

  it should "name every layer of a full card" in {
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
      lines(name).last should endWith("…")
      val nameEnd = end(name, Look.Codex.regular)
      val viewsStart = number(views, "x") -
        FixedMeasure.width(views.getTextContent, Look.Codex.regular, number(views, "font-size"))
      shape match
        case Shape.Square => nameEnd should be < viewsStart
        case Shape.Story  => nameEnd should be <= shape.width - number(bar, "x")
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

  it should "leave a missing logo's place empty" in {
    val both = parsed(CardSvg.render(card(10), Look.Blue, Shape.Square, FixedMeasure))
    val second = Look.Blue.logoFiles.last
    val only = parsed(
      CardSvg.render(
        card(10).copy(logos = Map(second -> logo)),
        Look.Blue,
        Shape.Square,
        FixedMeasure
      )
    )
    byId(only, "#logo.1") shouldBe None
    number(byId(only, "#logo.2").get, "x") shouldBe number(byId(both, "#logo.2").get, "x")
  }

  it should "fit a period that is not a calendar year to the card's width" in {
    val autumn =
      CardText.forWiki("uk.wikipedia", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 11, 30))
    for look <- Look.All; shape <- Shape.values do
      val document = parsed(
        CardSvg.render(card(10).copy(text = autumn), look, shape, FixedMeasure)
      )
      val period = byId(document, "#period").get
      withClue(s"${look.name} ${shape.toString}: ") {
        end(period, look.bold) should be <= shape.width - number(period, "x")
      }
  }

  it should "put the logos under the bars" in {
    for shape <- Shape.values do
      val document = parsed(CardSvg.render(card(10), Look.Blue, shape, FixedMeasure))
      val lastBar = byId(document, "#bar.10").get
      for logo <- Vector("#logo.1", "#logo.2") do
        number(byId(document, logo).get, "y") should be >
          number(lastBar, "y") + number(lastBar, "height")
  }

  it should "keep every name and number inside its bar" in {
    val long = Card(
      text,
      Vector.tabulate(10)(i =>
        CardRow(i + 1, s"Дуже довга назва статті номер ${i + 1}", 1000L - i)
      ),
      Map.empty,
      CardSvg.DefaultRows
    )
    for look <- Look.All; shape <- Shape.values do
      val document = parsed(CardSvg.render(long, look, shape, FixedMeasure))
      for n <- 1 to 10 do
        val bar = byId(document, s"#bar.$n").get
        val name = byId(document, s"#name.$n").get
        val views = byId(document, s"#views.$n").get
        val nameEnd = end(name, look.regular)
        val viewsStart = number(views, "x") -
          FixedMeasure.width(views.getTextContent, look.regular, number(views, "font-size"))
        withClue(s"${look.name} ${shape.toString} row $n: ") {
          shape match
            case Shape.Square => nameEnd should be < viewsStart
            case Shape.Story  =>
              number(name, "y") should be < number(bar, "y")
              nameEnd should be <= shape.width - number(bar, "x")
        }
        number(views, "x") should be <= number(bar, "x") + number(bar, "width")
  }

  it should "set the names above the bars on a story, so a long name keeps its words" in {
    val long = Card(
      text,
      Vector.tabulate(10)(i => CardRow(i + 1, "Назва" + " довга" * (i / 2 + 1), 1000L - i * 90)),
      Map.empty,
      CardSvg.DefaultRows
    )
    for look <- Look.All do CardSvg.cut(long, look, Shape.Story, FixedMeasure) shouldBe empty
  }

  "a card of fewer rows" should "keep the sizes of the default, so its texts stay inside" in {
    for n <- 1 until CardSvg.DefaultRows; shape <- Shape.values do
      withClue(s"$shape, ${n.toString} rows: ") {
        CardSvg.smallestText(shape, n) shouldBe CardSvg.smallestText(shape, CardSvg.DefaultRows)
      }
  }

  "RowRange" should "keep every text of a row legible on both shapes, and end where it stops" in {
    CardSvg.RowRange.start shouldBe 1
    CardSvg.RowRange.contains(CardSvg.DefaultRows) shouldBe true
    for n <- CardSvg.RowRange; shape <- Shape.values do
      withClue(s"${shape.toString} with ${n.toString} rows: ") {
        CardSvg.smallestText(shape, n) should be >= CardSvg.MinTextSize
      }
    Shape.values.map(CardSvg.smallestText(_, CardSvg.RowRange.end + 1)).min should be <
      CardSvg.MinTextSize
  }

  "render" should "draw the rows there are at the pitch of the card's rows" in {
    val most = CardSvg.RowRange.end
    def rows(n: Int) = Card(text, card(n).rows, Map.empty, most)
    for look <- Look.All; shape <- Shape.values do
      val few = parsed(CardSvg.render(rows(3), look, shape, FixedMeasure))
      val full = parsed(CardSvg.render(rows(most), look, shape, FixedMeasure))
      byId(few, "#bar.3") shouldBe defined
      byId(few, "#bar.4") shouldBe None
      byId(full, s"#bar.${most.toString}") shouldBe defined
      number(byId(few, "#bar.1").get, "height") shouldBe number(byId(full, "#bar.1").get, "height")
      number(byId(few, "#bar.2").get, "y") shouldBe number(byId(full, "#bar.2").get, "y")
  }

  "outlined cards" should "draw each line at its own start and baseline, joined in one path" in {
    val name = ("Довга назва " * 6).trim
    for look <- Look.All; shape <- Shape.values do
      val asText = parsed(CardSvg.render(card(10, name), look, shape, FixedMeasure))
      val outlined = parsed(
        CardSvg.render(card(10, name), look, shape, FixedMeasure, TextForm.Outlines(Placed))
      )
      val layers = Vector("#title", "#period", "#footer") ++
        (1 to 10).flatMap(n => Vector(s"#rank.$n", s"#name.$n", s"#views.$n"))
      for id <- layers do
        val layer = byId(asText, id).get
        val spans = layer.getElementsByTagName("tspan")
        val starts =
          if spans.getLength == 0 then Vector(layer)
          else (0 until spans.getLength).map(spans.item(_).asInstanceOf[Element]).toVector
        val size = number(layer, "font-size")
        val drawn = placed(byId(outlined, id).get.getAttribute("d"))
        withClue(s"${look.name} ${shape.toString} $id: ") {
          drawn.map(_.text) shouldBe lines(layer)
          drawn.zip(starts).foreach { (line, start) =>
            val width =
              if layer.getAttribute("text-anchor") == "end" then
                line.text.length * size * FixedMeasure.Advance
              else 0.0
            line.x shouldBe (number(start, "x") - width +- recomputed(width, size))
            line.baseline shouldBe (number(start, "y") +- Rounding)
          }
        }
  }

  it should "outline a text without the characters XML forbids" in {
    val outlined = parsed(
      CardSvg.render(
        card(2, "a\u0001b\ud800c"),
        Look.Blue,
        Shape.Square,
        FixedMeasure,
        TextForm.Outlines(Placed)
      )
    )
    placed(byId(outlined, "#name.1").get.getAttribute("d")).map(_.text) shouldBe Vector("abc")
  }

  it should "collapse the white space of a text as SVG's text does" in {
    val spaced = " Довга \t  назва \n "
    val outlined = parsed(
      CardSvg.render(
        card(2, spaced),
        Look.Blue,
        Shape.Square,
        FixedMeasure,
        TextForm.Outlines(Placed)
      )
    )
    val name = byId(outlined, "#name.1").get
    placed(name.getAttribute("d")).map(_.text) shouldBe Vector("Довга назва")
    name.getAttribute("aria-label") shouldBe "Довга назва"
  }

  it should "keep an all-space line out of the label's spaces" in {
    def label(content: String*) = TextForm
      .Outlines(Placed)
      .lines("#note", 0, 0, 1, content.toVector, Look.Codex.regular, 1, "#000", 1)
      .attributes
      .find(_.name == "aria-label")
      .map(_.value)
    label("one", " \t ", "two") shouldBe Some("one two")
    label("one", " ") shouldBe Some("one")
    label(" ", "two") shouldBe Some("two")
  }

  it should "anchor an end-aligned text at its right edge" in {
    val fonts = TestFonts.require()
    val measure = FontMeasure(fonts)
    val look = Look.Blue
    val asText = parsed(CardSvg.render(card(3), look, Shape.Square, measure))
    val outlined = parsed(
      CardSvg.render(
        card(3),
        look,
        Shape.Square,
        measure,
        TextForm.Outlines(FontGlyphs(fonts))
      )
    )
    val views = byId(asText, "#views.1").get
    val content = views.getTextContent
    val size = number(views, "font-size")
    val path = byId(outlined, "#views.1").get.getAttribute("d")
    val smallest = "[MLQ ](-?[0-9.]+) -?[0-9.]+".r
      .findAllMatchIn(path)
      .map(_.group(1).toDouble)
      .min
    val bearing = Using.resource(TTFParser().parse(RandomAccessReadBuffer(fonts(look.regular)))) {
      font =>
        val first = font.getUnicodeCmapLookup.getGlyphId(content.codePointAt(0))
        font.getGlyph.getGlyph(first).getBoundingBox.getLowerLeftX * size /
          font.getHeader.getUnitsPerEm
    }
    val start = number(views, "x") - measure.width(content, look.regular, size)
    smallest shouldBe
      (start + bearing +- recomputed(measure.width(content, look.regular, size), size))
  }

  "cut" should "name the names a card had to cut" in {
    CardSvg.cut(card(10, "Довга назва " * 20), Look.Blue, Shape.Square, FixedMeasure) shouldBe
      Vector("Довга назва " * 20)
    CardSvg.cut(card(10), Look.Blue, Shape.Square, FixedMeasure) shouldBe empty
  }

  it should "not name a name that wrapped whole, its spaces however many" in {
    val spaced = "A" * 30 + "  " + "B" * 30
    CardSvg.cut(card(10, spaced), Look.Blue, Shape.Square, FixedMeasure) shouldBe empty
  }
