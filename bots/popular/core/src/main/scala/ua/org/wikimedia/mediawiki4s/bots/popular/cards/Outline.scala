package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import scala.util.Using

import org.apache.fontbox.ttf.{GlyfDescript, GlyphDescription, GlyphTable, TTFParser}
import org.apache.pdfbox.io.RandomAccessReadBuffer

/** Measures a text and draws it as the outlines of its glyphs. */
trait Glyphs extends Measure:

  /** The text's glyphs as SVG path data in absolute coordinates: the text starting at `x`, on the
    * baseline at `baseline`, each glyph where the text's width places it; `""` for a text with
    * nothing to draw.
    */
  def outline(text: String, face: Face, size: Double, x: Double, baseline: Double): String

/** Draws with the faces' own TrueType files: each glyph placed as [[FontMeasure]] lays it out, so
  * the outlines end where the measured width does, and drawn from the font's `glyf` table, a
  * composite glyph through its parts. A character the font lacks is drawn as the glyph it is
  * measured with: the font's missing glyph, or the space a missing space is measured as.
  */
final class FontGlyphs(fonts: Map[Face, Array[Byte]]) extends Glyphs:

  private val measure = FontMeasure(fonts)

  private val outlines: Map[Face, GlyphOutlines] =
    fonts.map((face, bytes) => face -> GlyphOutlines.read(bytes))

  def width(text: String, face: Face, size: Double): Double = measure.width(text, face, size)

  def outline(text: String, face: Face, size: Double, x: Double, baseline: Double): String =
    if text.isEmpty then ""
    else
      measure
        .metricsOf(face)
        .layout(text, size)
        .map(placed => glyphOutline(face, placed.glyph, size, x + placed.x, baseline))
        .mkString

  /** The first character of `text` that `face`'s font lacks, drawn with its missing glyph; `None`
    * when it has them all (a space or hyphen it lacks is drawn with a substitute, an ignorable with
    * nothing).
    */
  private[cards] def missing(text: String, face: Face): Option[Int] =
    // The glyph a character is drawn with does not depend on the size.
    val glyphs = measure.metricsOf(face).layout(text, FontGlyphs.AnySize)
    text.codePoints.toArray.toVector.zip(glyphs).collectFirst {
      case (codePoint, placed) if placed.glyph == FontMetrics.MissingGlyph => codePoint
    }

  /** One glyph of the face as path data, its origin at `x` on the baseline; `""` for a glyph with
    * no contour and for [[Kerning.Ignorable]] and [[Kerning.Invisible]].
    */
  private[cards] def glyphOutline(
      face: Face,
      glyph: Int,
      size: Double,
      x: Double,
      baseline: Double
  ): String =
    val font = outlines.getOrElse(
      face,
      throw IllegalArgumentException(s"no font for ${face.family} ${face.weight.toString}")
    )
    val scale = size / font.unitsPerEm
    def at(point: Outline.Point) =
      s"${Svg.number(x + point.x * scale)} ${Svg.number(baseline - point.y * scale)}"
    val drawn =
      if glyph == Kerning.Ignorable || glyph == Kerning.Invisible then Vector.empty
      else font.contours(glyph)
    drawn.map { contour =>
      val segments = contour.segments.map {
        case Outline.Segment.Line(to)           => s"L${at(to)}"
        case Outline.Segment.Curve(control, to) => s"Q${at(control)} ${at(to)}"
      }
      s"M${at(contour.start)}${segments.mkString}Z"
    }.mkString

object FontGlyphs:
  /** The size a text is laid out at to learn its glyphs. */
  private val AnySize: Double = 1.0

private object Outline:

  /** A point of an outline, in the font's units, y upwards. */
  final case class Point(x: Double, y: Double):
    def midway(other: Point): Point =
      Point((x + other.x) / Halves, (y + other.y) / Halves)

  /** A point of a TrueType contour as the `glyf` table gives it: on the curve, or its control. */
  final case class Node(point: Point, onCurve: Boolean)

  /** A piece of a contour from where the previous one ended. */
  enum Segment:
    case Line(to: Point)
    case Curve(control: Point, to: Point)

  /** A closed contour: its start and the pieces that lead back to it, the last line back left to
    * the path's `Z`.
    */
  final case class Contour(start: Point, segments: Vector[Segment])

  /** The pieces of a contour drawn so far and the control point of a curve not yet ended. */
  private final case class Walk(segments: Vector[Segment], control: Option[Point])

  /** The divisor of a midpoint. */
  val Halves: Double = 2.0

  /** A TrueType contour as lines and quadratic curves: between two control points lies the point on
    * the curve midway between them; a contour that starts at a control point starts at its last
    * point when that one is on the curve, else midway between the two.
    */
  def contour(nodes: Vector[Node]): Contour =
    val (start, rest) =
      if nodes.head.onCurve then (nodes.head.point, nodes.tail)
      else if nodes.last.onCurve then (nodes.last.point, nodes.init)
      else (nodes.head.point.midway(nodes.last.point), nodes)
    val walked = (rest :+ Node(start, onCurve = true)).foldLeft(Walk(Vector.empty, None)) {
      (walk, node) =>
        (walk.control, node.onCurve) match
          case (None, true)          => Walk(walk.segments :+ Segment.Line(node.point), None)
          case (Some(control), true) =>
            Walk(walk.segments :+ Segment.Curve(control, node.point), None)
          case (None, false)          => Walk(walk.segments, Some(node.point))
          case (Some(control), false) =>
            Walk(
              walk.segments :+ Segment.Curve(control, control.midway(node.point)),
              Some(node.point)
            )
    }
    val closing = walked.segments.lastOption match
      case Some(Segment.Line(_)) => walked.segments.init
      case _                     => walked.segments
    Contour(start, closing)

/** The glyph outlines of one font: its `glyf` table, which holds its own copy of the table's bytes,
  * so the font is closed after reading. A glyph is read under a lock, as FontBox's table reads from
  * one stream.
  */
private final class GlyphOutlines(table: Option[GlyphTable], val unitsPerEm: Int):

  /** The glyph's contours; none for a glyph without an outline or that the font does not have. */
  def contours(glyph: Int): Vector[Outline.Contour] =
    table
      .flatMap(glyphs => synchronized(Option(glyphs.getGlyph(glyph))))
      .fold(Vector.empty)(data => contoursOf(data.getDescription))

  private def contoursOf(description: GlyphDescription): Vector[Outline.Contour] =
    val ends = (0 until description.getContourCount).map(description.getEndPtOfContours).toVector
    val starts = 0 +: ends.map(_ + 1)
    starts
      .zip(ends)
      .collect {
        case (first, last) if last >= first =>
          Outline.contour((first to last).toVector.map { point =>
            Outline.Node(
              Outline.Point(
                description.getXCoordinate(point).toDouble,
                description.getYCoordinate(point).toDouble
              ),
              (description.getFlags(point) & GlyfDescript.ON_CURVE) != 0
            )
          })
      }

private object GlyphOutlines:

  def read(bytes: Array[Byte]): GlyphOutlines =
    Using.resource(TTFParser().parse(RandomAccessReadBuffer(bytes))) { font =>
      GlyphOutlines(Option(font.getGlyph), font.getHeader.getUnitsPerEm)
    }
