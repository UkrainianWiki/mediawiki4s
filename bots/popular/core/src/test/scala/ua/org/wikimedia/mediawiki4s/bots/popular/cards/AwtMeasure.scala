package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.awt.Font
import java.awt.font.{FontRenderContext, TextAttribute, TextLayout}
import java.io.ByteArrayInputStream

import scala.jdk.CollectionConverters.*

/** The measurer the cards used before FontBox: the JDK's own layout, kerning on. The reference the
  * new measurer is compared with.
  */
final class AwtMeasure(fonts: Map[Face, Array[Byte]]) extends Measure:

  private val context = FontRenderContext(null, true, true) // scalafix:ok DisableSyntax.null

  private val loaded: Map[Face, Font] = fonts.map((face, bytes) =>
    face -> Font
      .createFont(Font.TRUETYPE_FONT, ByteArrayInputStream(bytes))
      .deriveFont(Map(TextAttribute.KERNING -> TextAttribute.KERNING_ON).asJava)
  )

  def width(text: String, face: Face, size: Double): Double =
    if text.isEmpty then 0
    else TextLayout(text, loaded(face).deriveFont(size.toFloat), context).getAdvance.toDouble
