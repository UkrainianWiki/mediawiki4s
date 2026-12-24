package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import scala.util.Using

import org.apache.fontbox.ttf.{GlyphData, TTFParser, TrueTypeFont}
import org.apache.pdfbox.io.RandomAccessReadBuffer
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class OutlineSpec extends AnyFlatSpec with Matchers:

  private val Sizes = Vector(12.0, 37.5, 64.0)
  private val LetterSize = 100.0
  private val Shown = 20
  private val Exact = 1e-9

  /** `Svg.number` keeps two decimals: a coordinate is within half of 0.01 of its exact value, and
    * the difference of two within 0.01.
    */
  private val Rounding = 0.01
  private val HalfRounding = Rounding / 2

  private val Emoji = "\uD83D\uDE42"
  private val ShortI = 'й'
  private val ClosedContours = "^M[^M]*Z(M[^M]*Z)*$"
  private val Number = "-?[0-9]+(?:\\.[0-9]+)?".r

  private val bold = Look.Blue.bold

  private final case class Point(x: Double, y: Double)

  private def points(path: String): Vector[Point] =
    Number
      .findAllIn(path)
      .map(_.toDouble)
      .grouped(2)
      .map(pair => Point(pair.head, pair.last))
      .toVector

  private def contours(path: String): Vector[String] = path.split("(?<=Z)").toVector

  private def withFont[A](bytes: Array[Byte])(read: TrueTypeFont => A): A =
    Using.resource(TTFParser().parse(RandomAccessReadBuffer(bytes)))(read)

  private def glyphOf(font: TrueTypeFont, codePoint: Int): GlyphData =
    font.getGlyph.getGlyph(font.getUnicodeCmapLookup.getGlyphId(codePoint))

  private def at(x: Double, y: Double) = Outline.Point(x, y)
  private def on(x: Double, y: Double) = Outline.Node(at(x, y), onCurve = true)
  private def off(x: Double, y: Double) = Outline.Node(at(x, y), onCurve = false)
  private def curve(control: Outline.Point, to: Outline.Point) = Outline.Segment.Curve(control, to)
  private def contour(nodes: Outline.Node*) = Outline.contour(nodes.toVector)

  /** The path's points that lie outside the glyph's box, at `size`, from the origin. */
  private def outside(path: String, glyph: GlyphData, scale: Double): Vector[Point] =
    val box = glyph.getBoundingBox
    points(path).filterNot(point =>
      point.x >= box.getLowerLeftX * scale - HalfRounding &&
        point.x <= box.getUpperRightX * scale + HalfRounding &&
        point.y >= -box.getUpperRightY * scale - HalfRounding &&
        point.y <= -box.getLowerLeftY * scale + HalfRounding
    )

  "contour" should "put the implied point midway between two control points" in {
    contour(on(0, 0), off(10, 0), off(10, 10), on(0, 10)) shouldBe Outline.Contour(
      at(0, 0),
      Vector(curve(at(10, 0), at(10, 5)), curve(at(10, 10), at(0, 10)))
    )
  }

  it should "start at the last point of a contour that starts off the curve" in {
    contour(off(10, 0), on(10, 10), off(0, 10), on(0, 0)) shouldBe Outline.Contour(
      at(0, 0),
      Vector(curve(at(10, 0), at(10, 10)), curve(at(0, 10), at(0, 0)))
    )
  }

  it should "start midway in a contour of control points only" in {
    contour(off(0, 0), off(10, 0), off(10, 10), off(0, 10)) shouldBe Outline.Contour(
      at(0, 5),
      Vector(
        curve(at(0, 0), at(5, 0)),
        curve(at(10, 0), at(10, 5)),
        curve(at(10, 10), at(5, 10)),
        curve(at(0, 10), at(0, 5))
      )
    )
  }

  "layout" should "lay glyphs out where the width ends" in {
    val fonts = TestFonts.require()
    val measure = FontMeasure(fonts)
    def prefix(codePoints: Vector[Int], count: Int) = String(codePoints.toArray, 0, count)
    for (face, bytes) <- fonts do
      val metrics = FontMetrics(bytes)
      val wrong = for
        size <- Sizes
        text <- KerningCorpus.lines
        codePoints = text.codePoints.toArray.toVector
        laidOut = metrics.laidOut(text, size)
        if laidOut.glyphs.size != codePoints.size ||
          laidOut.end != measure.width(text, face, size) ||
          ScriptRuns
            .runs(codePoints)
            .exists(run =>
              laidOut.glyphs(run.start).x != measure
                .width(prefix(codePoints, run.start), face, size)
            )
      yield s"$text at $size"
      withClue(s"${face.family} ${face.weight.toString}, ${wrong.size} lines: ")(
        wrong.take(Shown) shouldBe empty
      )
  }

  it should "give the layout's end as the width" in {
    val fonts = TestFonts.require()
    val measure = FontMeasure(fonts)
    val glyphs = FontGlyphs(fonts)
    for
      face <- fonts.keys
      text <- KerningCorpus.lines.take(Shown) ++ Vector("Найпопулярніші статті 2026 року")
    do glyphs.width(text, face, LetterSize) shouldBe measure.width(text, face, LetterSize)
  }

  "outline" should "draw a letter as closed contours" in {
    val fonts = TestFonts.require()
    val path = FontGlyphs(fonts).outline("I", bold, LetterSize, 0, 0)
    path should fullyMatch regex ClosedContours
    points(path) should not be empty
    withFont(fonts(bold))(font =>
      outside(path, glyphOf(font, 'I'), LetterSize / font.getHeader.getUnitsPerEm)
    ) shouldBe empty
  }

  it should "place the second glyph at its layout x" in {
    val fonts = TestFonts.require()
    val glyphs = FontGlyphs(fonts)
    val layout = FontMetrics(fonts(bold)).layout("II", LetterSize)
    val second = layout(1).x
    val drawn = contours(glyphs.outline("II", bold, LetterSize, 0, 0))
    val one = contours(glyphs.outline("I", bold, LetterSize, 0, 0))
    drawn should have size (2L * one.size)
    val (first, moved) = drawn.splitAt(one.size)
    first shouldBe one
    first.zip(moved).foreach { (original, shifted) =>
      val from = points(original)
      val to = points(shifted)
      to should have size from.size.toLong
      from.zip(to).foreach { (point, placed) =>
        placed.x shouldBe (point.x + second +- Rounding)
        placed.y shouldBe (point.y +- Exact)
      }
    }
    glyphs.outline("II", bold, LetterSize, 0, 0) shouldBe
      glyphs.glyphOutline(bold, layout.head.glyph, LetterSize, 0, 0) +
      glyphs.glyphOutline(bold, layout(1).glyph, LetterSize, second, 0)
  }

  it should "place the text at its x and baseline" in {
    val fonts = TestFonts.require()
    val glyphs = FontGlyphs(fonts)
    val atOrigin = points(glyphs.outline("Ab", bold, LetterSize, 0, 0))
    val placed = points(glyphs.outline("Ab", bold, LetterSize, 40, 300))
    placed should have size atOrigin.size.toLong
    atOrigin.zip(placed).foreach { (point, moved) =>
      moved.x shouldBe (point.x + 40 +- Rounding)
      moved.y shouldBe (point.y + 300 +- Rounding)
    }
  }

  it should "draw a missing character as the glyph it was measured with" in {
    val fonts = TestFonts.require()
    val glyphs = FontGlyphs(fonts)
    val measure = FontMeasure(fonts)
    for (face, bytes) <- fonts do
      val metrics = FontMetrics(bytes)
      val emoji = metrics.layout(s"A$Emoji", LetterSize)
      emoji(1).glyph shouldBe FontMetrics.MissingGlyph
      glyphs.outline(s"A$Emoji", face, LetterSize, 0, 0) shouldBe
        glyphs.outline("A", face, LetterSize, 0, 0) +
        glyphs.glyphOutline(face, FontMetrics.MissingGlyph, LetterSize, emoji(1).x, 0)
    // No pinned font lacks U+2009 (THIN SPACE); some lack other spaces measured as the space.
    val lacking = for
      (face, bytes) <- fonts.toVector
      space <- Shaping.SpaceFallbacks.keys.toVector.sorted
      if withFont(bytes)(_.getUnicodeCmapLookup.getGlyphId(space)) == FontMetrics.MissingGlyph
    yield (face, bytes, String(Character.toChars(space)))
    lacking should not be empty
    for (face, bytes, space) <- lacking do
      withClue(s"${face.toString} U+${Integer.toHexString(space.codePointAt(0))}: ") {
        val layout = FontMetrics(bytes).layout(s"I${space}I", LetterSize)
        glyphs.outline(space, face, LetterSize, 0, 0) shouldBe ""
        layout(2).x shouldBe (layout(1).x + measure.width(space, face, LetterSize) +- Exact)
        glyphs.outline(s"I${space}I", face, LetterSize, 0, 0) shouldBe
          glyphs.outline("I", face, LetterSize, 0, 0) +
          glyphs.glyphOutline(face, layout(2).glyph, LetterSize, layout(2).x, 0)
      }
  }

  it should "draw a composite glyph through its parts, inside its box" in {
    val fonts = TestFonts.require()
    val glyphs = FontGlyphs(fonts)
    val composite = fonts.toVector.filter((_, bytes) =>
      withFont(bytes)(font => glyphOf(font, ShortI).getDescription.isComposite)
    )
    composite should not be empty
    for (face, bytes) <- composite do
      val path = glyphs.outline(ShortI.toString, face, LetterSize, 0, 0)
      withClue(s"${face.toString}: ") {
        path should fullyMatch regex ClosedContours
        withFont(bytes) { font =>
          val glyph = glyphOf(font, ShortI)
          contours(path) should have size glyph.getDescription.getContourCount.toLong
          val scale = LetterSize / font.getHeader.getUnitsPerEm
          outside(path, glyph, scale) shouldBe empty
          // The box is computed from the placed parts: a misplaced one leaves an edge unreached.
          val box = glyph.getBoundingBox
          val xs = points(path).map(_.x)
          val ys = points(path).map(_.y)
          xs.min shouldBe (box.getLowerLeftX * scale +- HalfRounding)
          xs.max shouldBe (box.getUpperRightX * scale +- HalfRounding)
          ys.min shouldBe (-box.getUpperRightY * scale +- HalfRounding)
          ys.max shouldBe (-box.getLowerLeftY * scale +- HalfRounding)
        }
      }
  }

  it should "draw the missing glyph of a font that has one with an outline" in {
    val fonts = TestFonts.require()
    val glyphs = FontGlyphs(fonts)
    val drawn = fonts.keys.toVector
      .map(glyphs.glyphOutline(_, FontMetrics.MissingGlyph, LetterSize, 0, 0))
    atLeast(1, drawn) should not be empty
  }

  it should "draw nothing for nothing" in {
    val fonts = TestFonts.require()
    FontGlyphs(Map.empty).outline("", bold, LetterSize, 0, 0) shouldBe ""
    FontGlyphs(fonts).outline("   ", bold, LetterSize, 0, 0) shouldBe ""
  }

  it should "draw nothing for a character drawn without a glyph" in {
    val fonts = TestFonts.require()
    val glyphs = FontGlyphs(fonts)
    glyphs.outline("A\u200dV", bold, LetterSize, 0, 0) should fullyMatch regex ClosedContours
    glyphs.outline("\u200d\u00ad\u2028", bold, LetterSize, 0, 0) shouldBe ""
  }

  it should "refuse a face it has no font for" in {
    val error = intercept[IllegalArgumentException](
      FontGlyphs(Map.empty).outline("a", Face("Other", Weight.Bold), LetterSize, 0, 0)
    )
    error.getMessage should include("Other")
  }
