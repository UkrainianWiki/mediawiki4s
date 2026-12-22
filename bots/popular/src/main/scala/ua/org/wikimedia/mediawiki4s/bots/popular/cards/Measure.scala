package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.awt.Font
import java.awt.font.{FontRenderContext, TextAttribute, TextLayout}
import java.io.ByteArrayInputStream

import scala.jdk.CollectionConverters.*

/** The weights and styles a card uses: `Italic` is a regular italic, `MediumItalic` a medium one.
  */
enum Weight:
  case Regular, Medium, Bold, Italic, MediumItalic

/** A typeface in one weight, as the SVG names it. */
final case class Face(family: String, weight: Weight)

/** How wide a text is drawn, in pixels. */
trait Measure:
  def width(text: String, face: Face, size: Double): Double

/** Measures with the faces' own TrueType files, kerning on, as a browser or Figma draws them. */
final class FontMeasure(fonts: Map[Face, Array[Byte]]) extends Measure:

  private val context = FontRenderContext(null, true, true) // scalafix:ok DisableSyntax.null

  private val loaded: Map[Face, Font] = fonts.map((face, bytes) =>
    face -> Font
      .createFont(Font.TRUETYPE_FONT, ByteArrayInputStream(bytes))
      .deriveFont(Map(TextAttribute.KERNING -> TextAttribute.KERNING_ON).asJava)
  )

  def width(text: String, face: Face, size: Double): Double =
    if text.isEmpty then 0
    else
      val font = loaded
        .getOrElse(
          face,
          throw IllegalArgumentException(s"no font for ${face.family} ${face.weight.toString}")
        )
        .deriveFont(size.toFloat)
      TextLayout(text, font, context).getAdvance.toDouble
