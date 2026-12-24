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
    val (box, unitsPerEm) = withFont(fonts(bold))(font =>
      (glyphOf(font, 'I').getBoundingBox, font.getHeader.getUnitsPerEm)
    )
    val scale = LetterSize / unitsPerEm
    val found = points(path)
    found should not be empty
    val outside = found.filterNot(point =>
      point.x >= box.getLowerLeftX * scale - HalfRounding &&
        point.x <= box.getUpperRightX * scale + HalfRounding &&
        point.y >= -box.getUpperRightY * scale - HalfRounding &&
        point.y <= -box.getLowerLeftY * scale + HalfRounding
    )
    outside shouldBe empty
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
