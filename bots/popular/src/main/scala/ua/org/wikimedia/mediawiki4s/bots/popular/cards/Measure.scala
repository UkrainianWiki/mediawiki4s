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
  * the JDK's FreeType scaler and HarfBuzz shaper, so a width is the JDK's to the last bit.
  */
final class FontMeasure(fonts: Map[Face, Array[Byte]]) extends Measure:

  private val loaded: Map[Face, FontMetrics] =
    fonts.map((face, bytes) => face -> FontMetrics(bytes))

  def width(text: String, face: Face, size: Double): Double =
    if text.isEmpty then 0
    else
      val metrics = loaded.getOrElse(
        face,
        throw IllegalArgumentException(s"no font for ${face.family} ${face.weight.toString}")
      )
      metrics.width(text, size)

/** The tables of one font that a width needs, read once; the font is closed after reading, so the
  * metrics hold no file and can be read from any thread.
  */
private final case class FontMetrics(
    cmap: CmapLookup,
    advances: HorizontalMetricsTable,
    kerning: Kerning,
    unitsPerEm: Int
):

  /** The text's width at the size, in pixels, as the JDK lays it out: the size is a `Float`; the
    * scaler takes it in 26.6 fixed point, truncated, and gives each advance in 16.16, rounded
    * (FreeType's `FT_DivFix` and `FT_MulDiv`); the shaper scales a kerning value by the size in
    * 16.16, truncated, and rounds (HarfBuzz's `em_mult`); the glyphs' positions add up as `Float`s.
    */
  def width(text: String, size: Double): Double =
    val sizeF = size.toFloat
    val scalerSize = math.floor(sizeF.toDouble * FontMetrics.Fixed26Dot6).toLong
    val scale = ((scalerSize << FontMetrics.FixedBits) + FontMetrics.half(unitsPerEm)) / unitsPerEm
    val shaperSize = math.floor(sizeF.toDouble * FontMetrics.Fixed16Dot16).toLong
    val kernScale = (shaperSize << FontMetrics.FixedBits) / unitsPerEm
    val codePoints = text.codePoints.toArray.toVector
    val glyphs = codePoints.map(cmap.getGlyphId)
    val deltas = kerning.deltas(glyphs, ScriptRuns.tags(codePoints))
    glyphs
      .zip(deltas)
      .foldLeft(0f) { (position, glyphAndDelta) =>
        val (glyph, delta) = glyphAndDelta
        val advance =
          (advances.getAdvanceWidth(glyph).toLong * scale + FontMetrics.half(
            FontMetrics.Fixed26Dot6
          )) /
            FontMetrics.Fixed26Dot6
        val kern =
          (delta.toLong * kernScale + FontMetrics.half(
            FontMetrics.Fixed16Dot16
          )) >> FontMetrics.FixedBits
        position + (advance + kern).toFloat / FontMetrics.Fixed16Dot16
      }
      .toDouble

private object FontMetrics:

  /** 16.16 fixed point: the bits of the fraction, and one in it. */
  private[cards] val FixedBits = 16
  private[cards] val Fixed16Dot16: Long = 1L << FixedBits

  /** 26.6 fixed point, FreeType's sizes: one in it. */
  private[cards] val Fixed26Dot6: Long = 64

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
