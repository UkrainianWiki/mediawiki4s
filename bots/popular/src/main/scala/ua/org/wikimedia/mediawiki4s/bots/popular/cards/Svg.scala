package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.math.{BigDecimal as JBigDecimal, RoundingMode}
import java.util.Base64

/** Where a text's `x` is: its start or its end. */
enum Anchor:
  case Start, End

/** The few SVG elements a card is drawn with, as text. Ids name Figma's layers. */
object Svg:
  private val Decimals = 2
  private val Weights = Map(Weight.Regular -> 400, Weight.Medium -> 500, Weight.Bold -> 700)
  private val NormalWeight = 400

  /** Text as XML may hold it, in an element or an attribute. */
  def escape(text: String): String =
    text.flatMap {
      case '&'   => "&amp;"
      case '<'   => "&lt;"
      case '>'   => "&gt;"
      case '"'   => "&quot;"
      case other => other.toString
    }

  /** A number with at most two decimals and a full stop, whatever the default locale. */
  def number(value: Double): String =
    JBigDecimal
      .valueOf(value)
      .setScale(Decimals, RoundingMode.HALF_UP)
      .stripTrailingZeros
      .toPlainString

  def document(width: Int, height: Int, body: Vector[String]): String =
    val open = """<svg xmlns="http://www.w3.org/2000/svg" """ +
      s"""xmlns:xlink="http://www.w3.org/1999/xlink" width="$width" height="$height" """ +
      s"""viewBox="0 0 $width $height">"""
    (open +: body :+ "</svg>").mkString("", "\n", "\n")

  private def idOf(id: String) = s"""id="${escape(id)}" """

  def rect(
      id: Option[String],
      x: Double,
      y: Double,
      w: Double,
      h: Double,
      radius: Double,
      fill: String,
      opacity: Double
  ): String =
    s"""<rect ${id.fold("")(idOf)}x="${number(x)}" y="${number(y)}" width="${number(w)}" """ +
      s"""height="${number(h)}" rx="${number(radius)}" fill="$fill" """ +
      s"""fill-opacity="${number(opacity)}"/>"""

  def text(
      id: String,
      x: Double,
      y: Double,
      content: String,
      face: Face,
      size: Double,
      fill: String,
      anchor: Anchor
  ): String =
    val style = if face.weight == Weight.Italic then """ font-style="italic"""" else ""
    val weight = Weights.getOrElse(face.weight, NormalWeight)
    val end = anchor match
      case Anchor.Start => "start"
      case Anchor.End   => "end"
    s"""<text ${idOf(id)}x="${number(x)}" y="${number(y)}" """ +
      s"""font-family="${escape(face.family)}" font-weight="$weight"$style """ +
      s"""font-size="${number(size)}" fill="$fill" text-anchor="$end">${escape(content)}</text>"""

  /** Lines of one text, a layer of its own, each line a `tspan` starting at `x`. */
  def lines(
      id: String,
      x: Double,
      y: Double,
      lineHeight: Double,
      content: Vector[String],
      face: Face,
      size: Double,
      fill: String,
      opacity: Double
  ): String =
    val style = if face.weight == Weight.Italic then """ font-style="italic"""" else ""
    val weight = Weights.getOrElse(face.weight, NormalWeight)
    val spans = content.zipWithIndex.map((line, index) =>
      s"""<tspan x="${number(x)}" y="${number(y + index * lineHeight)}">${escape(line)}</tspan>"""
    )
    s"""<text ${idOf(id)}font-family="${escape(face.family)}" font-weight="$weight"$style """ +
      s"""font-size="${number(size)}" fill="$fill" fill-opacity="${number(opacity)}">""" +
      spans.mkString("\n", "\n", "\n") + "</text>"

  /** A PNG embedded as a data address. */
  /** The address is given twice: `href` for SVG 2, `xlink:href` for importers that read only SVG
    * 1.1.
    */
  def image(id: String, x: Double, y: Double, w: Double, h: Double, png: Array[Byte]): String =
    val data = s"data:image/png;base64,${Base64.getEncoder.encodeToString(png)}"
    s"""<image ${idOf(id)}x="${number(x)}" y="${number(y)}" width="${number(w)}" """ +
      s"""height="${number(h)}" href="$data" xlink:href="$data"/>"""

  def line(
      x1: Double,
      y1: Double,
      x2: Double,
      y2: Double,
      stroke: String,
      opacity: Double
  ): String =
    s"""<line x1="${number(x1)}" y1="${number(y1)}" x2="${number(x2)}" y2="${number(y2)}" """ +
      s"""stroke="$stroke" stroke-opacity="${number(opacity)}"/>"""
