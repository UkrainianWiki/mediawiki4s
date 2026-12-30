package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import scala.util.Using

import org.apache.fontbox.ttf.{CmapLookup, HorizontalMetricsTable, TTFParser}
import org.apache.pdfbox.io.RandomAccessReadBuffer

/** The weights and styles a card uses: `Italic` is a regular italic, `MediumItalic` a medium one.
  */
enum Weight:
  case Regular, Medium, Bold, Italic, MediumItalic

/** A typeface in one weight, as the SVG names it. */
final case class Face(family: String, weight: Weight)

/** How wide a text is drawn, in pixels. */
trait Measure:
  def width(text: String, face: Face, size: Double): Double

/** Measures with the faces' own TrueType files, as the JDK's layout measures them with kerning on:
  * each glyph's advance from the font's tables, and the pair kerning of its GPOS table inside each
  * run of one script ([[Kerning]], [[ScriptRuns]]), scaled to the size in the fixed-point steps of
  * the JDK's FreeType scaler and HarfBuzz shaper, so a width is the JDK's to the last bit. Without
  * `java.awt`, whose libraries a native executable would need beside it.
  */
final class FontMeasure(fonts: Map[Face, Array[Byte]]) extends Measure:

  private val loaded: Map[Face, FontMetrics] =
    fonts.map((face, bytes) => face -> FontMetrics(bytes))

  def width(text: String, face: Face, size: Double): Double =
    if text.isEmpty then 0 else metricsOf(face).width(text, size)

  /** The face's metrics, or an `IllegalArgumentException` for a face without a font. */
  private[cards] def metricsOf(face: Face): FontMetrics =
    loaded.getOrElse(
      face,
      throw IllegalArgumentException(s"no font for ${face.family} ${face.weight.toString}")
    )

/** A glyph of a laid-out text and its place: `x` pixels from the text's start, along the baseline.
  * Its glyph is the font's, or [[Kerning.Ignorable]] or [[Kerning.Invisible]] for a character drawn
  * with nothing.
  */
final case class PlacedGlyph(glyph: Int, x: Double)

/** A text laid out: its glyphs in order, and where the last ends, which is the text's width. */
private[cards] final case class Layout(glyphs: Vector[PlacedGlyph], end: Double)

/** The tables of one font that a width needs, read once; the font is closed after reading, so the
  * metrics hold no file and can be read from any thread.
  */
private[cards] final case class FontMetrics(
    cmap: CmapLookup,
    advances: HorizontalMetricsTable,
    kerning: Kerning,
    unitsPerEm: Int
):

  /** The text's width at the size, in pixels, as the JDK lays it out: where its [[laidOut]] glyphs
    * end.
    */
  def width(text: String, size: Double): Double = laidOut(text, size).end

  /** The glyphs the text is drawn with, one per code point, each at its place from the text's start
    * ([[laidOut]]).
    */
  def layout(text: String, size: Double): Vector[PlacedGlyph] = laidOut(text, size).glyphs

  /** The text laid out at the size as the JDK lays it out: the size is a `Float`; the scaler takes
    * it in 26.6 fixed point, truncated, and gives each advance in 16.16, rounded (FreeType's
    * `FT_DivFix` and `FT_MulDiv`); the shaper scales a kerning value by the size in 16.16,
    * truncated, and rounds (HarfBuzz's `em_mult`); the shaper lays out each script run alone, its
    * glyphs' positions adding up as `Float`s from 0, and a glyph is placed at its run's start plus
    * its position, the next run starting where this one ends, as `Float`s too (the JDK's
    * `storeGVData`).
    */
  def laidOut(text: String, size: Double): Layout =
    val scaling = Scaling(size.toFloat, unitsPerEm)
    val codePoints = text.codePoints.toArray.toVector
    val placed = ScriptRuns
      .runs(codePoints)
      .foldLeft(FontMetrics.Placing(Vector.empty, 0f)) { (done, run) =>
        val glyphs = codePoints.slice(run.start, run.end).map(shaped(_, scaling))
        val deltas = kerning.deltas(glyphs.map(_.glyph), run.tag)
        val inRun =
          glyphs.zip(deltas).foldLeft(FontMetrics.Placing(done.glyphs, 0f)) {
            (sofar, glyphAndDelta) =>
              val (glyph, delta) = glyphAndDelta
              FontMetrics.Placing(
                sofar.glyphs :+ PlacedGlyph(glyph.glyph, (done.end + sofar.end).toDouble),
                sofar.end + (glyph.advance + scaling.kern(delta)).toFloat / FontMetrics.Fixed16Dot16
              )
          }
        FontMetrics.Placing(inRun.glyphs, done.end + inRun.end)
      }
    Layout(placed.glyphs, placed.end.toDouble)

  /** The glyph a character is drawn with and its advance in 16.16 ([[Shaping]]). */
  private def shaped(codePoint: Int, scaling: Scaling): Shaped =
    Shaping.kindOf(codePoint) match
      case Shaping.Kind.Ignorable => Shaped(Kerning.Ignorable, 0)
      case Shaping.Kind.Drawn     =>
        val glyph = cmap.getGlyphId(codePoint)
        if glyph != FontMetrics.MissingGlyph then drawn(glyph, scaling)
        else if Shaping.invisibleWhenMissing(codePoint) then Shaped(Kerning.Invisible, 0)
        else substitute(codePoint, scaling).getOrElse(drawn(glyph, scaling))

  private def drawn(glyph: Int, scaling: Scaling): Shaped =
    Shaped(glyph, scaling.advance(advances.getAdvanceWidth(glyph)))

  private def glyphOf(codePoint: Int): Option[Int] =
    Option(cmap.getGlyphId(codePoint)).filter(_ != FontMetrics.MissingGlyph)

  /** A space the font lacks, drawn with the space's glyph at HarfBuzz's width for it, or the
    * non-breaking hyphen drawn with the hyphen's glyph.
    */
  private def substitute(codePoint: Int, scaling: Scaling): Option[Shaped] =
    val space = glyphOf(' ').flatMap(glyph =>
      Shaping.SpaceFallbacks.get(codePoint).map { width =>
        val spaceAdvance = drawn(glyph, scaling).advance
        def advanceOfFirst(chars: Seq[Char]) =
          chars.iterator
            .flatMap(glyphOf(_))
            .nextOption()
            .fold(spaceAdvance)(drawn(_, scaling).advance)
        Shaped(
          glyph,
          width match
            case Shaping.SpaceWidth.EmPart(parts) =>
              (scaling.shaperSize + FontMetrics.half(parts)) / parts
            case Shaping.SpaceWidth.MathSpace =>
              scaling.shaperSize * Shaping.MathSpaceEighteenths / Shaping.Eighteenths
            case Shaping.SpaceWidth.Figure      => advanceOfFirst('0' to '9')
            case Shaping.SpaceWidth.Punctuation => advanceOfFirst(Vector('.', ','))
            case Shaping.SpaceWidth.Narrow      => FontMetrics.half(spaceAdvance)
            case Shaping.SpaceWidth.Space       => spaceAdvance
        )
      }
    )
    space.orElse(
      Option
        .when(codePoint == Shaping.NonBreakingHyphen)(glyphOf(Shaping.Hyphen))
        .flatten
        .map(drawn(_, scaling))
    )

/** A glyph to draw and its advance in 16.16 pixels. */
private final case class Shaped(glyph: Int, advance: Long)

/** The fixed-point scales of one size: the scaler's, for advances, and the shaper's, for kerning
  * and for the spaces it makes up.
  */
private final case class Scaling(scale: Long, shaperSize: Long, kernScale: Long):

  /** An advance in font units, in 16.16 pixels. */
  def advance(units: Int): Long =
    (units.toLong * scale + FontMetrics.half(FontMetrics.Fixed26Dot6)) / FontMetrics.Fixed26Dot6

  /** A kerning value in font units, in 16.16 pixels. */
  def kern(delta: Int): Long =
    (delta.toLong * kernScale + FontMetrics.half(FontMetrics.Fixed16Dot16)) >> FontMetrics.FixedBits

private object Scaling:

  def apply(size: Float, unitsPerEm: Int): Scaling =
    val scalerSize = math.floor(size.toDouble * FontMetrics.Fixed26Dot6).toLong
    val shaperSize = math.floor(size.toDouble * FontMetrics.Fixed16Dot16).toLong
    Scaling(
      ((scalerSize << FontMetrics.FixedBits) + FontMetrics.half(unitsPerEm)) / unitsPerEm,
      shaperSize,
      (shaperSize << FontMetrics.FixedBits) / unitsPerEm
    )

private[cards] object FontMetrics:

  /** The glyphs placed so far and where they end, while a text is laid out. */
  private final case class Placing(glyphs: Vector[PlacedGlyph], end: Float)

  /** 16.16 fixed point: the bits of the fraction, and one in it. */
  private[cards] val FixedBits = 16
  private[cards] val Fixed16Dot16: Long = 1L << FixedBits

  /** 26.6 fixed point, FreeType's sizes: one in it. */
  private[cards] val Fixed26Dot6: Long = 64

  /** The glyph a font's `cmap` gives a character it lacks. */
  private[cards] val MissingGlyph = 0

  /** Half of a divisor, added before dividing to round to the nearest. */
  private[cards] def half(divisor: Long): Long = divisor >> 1

  private val GposTag = "GPOS"
  private val GdefTag = "GDEF"

  def apply(bytes: Array[Byte]): FontMetrics =
    Using.resource(TTFParser().parse(RandomAccessReadBuffer(bytes))) { font =>
      def tableBytes(tag: String) = Option(font.getTableMap.get(tag)).map(table =>
        bytes.slice(table.getOffset.toInt, (table.getOffset + table.getLength).toInt)
      )
      val kerning = tableBytes(GposTag).fold(Kerning.Empty)(Kerning.read(_, tableBytes(GdefTag)))
      FontMetrics(
        font.getUnicodeCmapLookup,
        font.getHorizontalMetrics,
        kerning,
        font.getHeader.getUnitsPerEm
      )
    }
