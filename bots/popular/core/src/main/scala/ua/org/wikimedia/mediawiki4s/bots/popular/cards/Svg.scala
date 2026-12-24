package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.StringWriter
import java.math.{BigDecimal as JBigDecimal, RoundingMode}
import java.util.Base64
import javax.xml.stream.{XMLOutputFactory, XMLStreamWriter}

/** Where a text's `x` is: its start or its end. */
enum Anchor:
  case Start, End

/** An attribute of an [[Element]], its value as written. */
final case class Attribute(name: String, value: String)

/** An SVG element to write: its attributes in order and its children, texts or elements. */
final case class Element(
    name: String,
    attributes: Vector[Attribute],
    children: Vector[Element | String]
)

/** The few SVG elements a card is drawn with. Ids name Figma's layers.
  *
  * The XML is written by the JDK's StAX writer, which escapes every text and attribute value and
  * declares the namespaces; the characters XML 1.0 forbids (control characters, a lone surrogate,
  * U+FFFE and U+FFFF), which StAX would write as they are, are dropped first.
  */
object Svg:
  private val Decimals = 2
  private val Weights =
    Map(Weight.Regular -> 400, Weight.Medium -> 500, Weight.MediumItalic -> 500, Weight.Bold -> 700)
  private val Italics = Set(Weight.Italic, Weight.MediumItalic)
  private val NormalWeight = 400
  private val SvgNamespace = "http://www.w3.org/2000/svg"
  private val XLinkNamespace = "http://www.w3.org/1999/xlink"
  private val XLinkPrefix = "xlink"
  private val XLinkHref = "xlink:href"
  private val Href = "href"
  private val NewLine = "\n"

  /** The code points XML 1.0 allows (`Char` of the XML 1.0 specification, section 2.2). */
  private val Allowed: Vector[Range] =
    Vector(0x9 to 0xa, 0xd to 0xd, 0x20 to 0xd7ff, 0xe000 to 0xfffd, 0x10000 to 0x10ffff)

  /** A number with at most two decimals and a full stop, whatever the default locale. */
  def number(value: Double): String =
    JBigDecimal
      .valueOf(value)
      .setScale(Decimals, RoundingMode.HALF_UP)
      .stripTrailingZeros
      .toPlainString

  /** The card: an `svg` element of this size holding `body`, one element a line. */
  def document(width: Int, height: Int, body: Vector[Element]): String =
    written { writer =>
      writer.writeStartElement("svg")
      writer.writeDefaultNamespace(SvgNamespace)
      writer.writeNamespace(XLinkPrefix, XLinkNamespace)
      attributes(
        writer,
        Vector(
          Attribute("width", width.toString),
          Attribute("height", height.toString),
          Attribute("viewBox", s"0 0 ${width.toString} ${height.toString}")
        )
      )
      writer.writeCharacters(NewLine)
      body.foreach { element =>
        write(writer, element)
        writer.writeCharacters(NewLine)
      }
      writer.writeEndElement()
    } + NewLine

  /** One element alone, without the namespaces' declarations. */
  def fragment(element: Element): String = written(write(_, element))

  private def written(body: XMLStreamWriter => Unit): String =
    val out = StringWriter()
    val writer = XMLOutputFactory.newInstance.createXMLStreamWriter(out)
    try body(writer)
    finally writer.close()
    out.toString

  private def write(writer: XMLStreamWriter, node: Element | String): Unit = node match
    case text: String     => writer.writeCharacters(allowed(text))
    case element: Element =>
      if element.children.isEmpty then writer.writeEmptyElement(element.name)
      else writer.writeStartElement(element.name)
      attributes(writer, element.attributes)
      if element.children.nonEmpty then
        element.children.foreach(write(writer, _))
        writer.writeEndElement()

  private def attributes(writer: XMLStreamWriter, all: Vector[Attribute]): Unit =
    all.foreach {
      case Attribute(XLinkHref, value) =>
        writer.writeAttribute(XLinkPrefix, XLinkNamespace, Href, allowed(value))
      case Attribute(name, value) => writer.writeAttribute(name, allowed(value))
    }

  /** The text without the characters XML 1.0 forbids. */
  private[cards] def allowed(text: String): String =
    val kept = text.codePoints.filter(c => Allowed.exists(_.contains(c))).toArray
    String(kept, 0, kept.length)

  private def at(name: String, value: Double) = Attribute(name, number(value))

  private def idOf(id: String) = Attribute("id", id)

  private def font(face: Face, size: Double): Vector[Attribute] =
    Vector(
      Attribute("font-family", face.family),
      Attribute("font-weight", Weights.getOrElse(face.weight, NormalWeight).toString)
    ) ++ Option.when(Italics(face.weight))(Attribute("font-style", "italic")) :+
      at("font-size", size)

  def rect(
      id: Option[String],
      x: Double,
      y: Double,
      w: Double,
      h: Double,
      radius: Double,
      fill: String,
      opacity: Double
  ): Element =
    Element(
      "rect",
      id.map(idOf).toVector ++ Vector(
        at("x", x),
        at("y", y),
        at("width", w),
        at("height", h),
        at("rx", radius),
        Attribute("fill", fill),
        at("fill-opacity", opacity)
      ),
      Vector.empty
    )

  def text(
      id: String,
      x: Double,
      y: Double,
      content: String,
      face: Face,
      size: Double,
      fill: String,
      anchor: Anchor
  ): Element =
    val end = anchor match
      case Anchor.Start => "start"
      case Anchor.End   => "end"
    Element(
      "text",
      Vector(idOf(id), at("x", x), at("y", y)) ++ font(face, size) ++
        Vector(Attribute("fill", fill), Attribute("text-anchor", end)),
      Vector(content)
    )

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
  ): Element =
    val spans = content.zipWithIndex.map((line, index) =>
      Element("tspan", Vector(at("x", x), at("y", y + index * lineHeight)), Vector(line))
    )
    Element(
      "text",
      Vector(idOf(id)) ++ font(face, size) ++
        Vector(Attribute("fill", fill), at("fill-opacity", opacity)),
      spans.flatMap(span => Vector(NewLine, span)) :+ NewLine
    )

  /** A text drawn as path data ([[Glyphs.outline]]), a layer of its own; `text`, the words drawn,
    * is the path's `aria-label`, so they can still be read and searched.
    */
  def outlined(id: String, d: String, text: String, fill: String, opacity: Double): Element =
    Element(
      "path",
      Vector(
        idOf(id),
        Attribute("aria-label", text),
        Attribute("d", d),
        Attribute("fill", fill),
        at("fill-opacity", opacity)
      ),
      Vector.empty
    )

  /** A PNG embedded as a data address, given twice: `href` for SVG 2, `xlink:href` for importers
    * that read only SVG 1.1.
    */
  def image(id: String, x: Double, y: Double, w: Double, h: Double, png: Array[Byte]): Element =
    val data = s"data:image/png;base64,${Base64.getEncoder.encodeToString(png)}"
    Element(
      "image",
      Vector(
        idOf(id),
        at("x", x),
        at("y", y),
        at("width", w),
        at("height", h),
        Attribute(Href, data),
        Attribute(XLinkHref, data)
      ),
      Vector.empty
    )

  def line(
      x1: Double,
      y1: Double,
      x2: Double,
      y2: Double,
      stroke: String,
      opacity: Double
  ): Element =
    Element(
      "line",
      Vector(
        at("x1", x1),
        at("y1", y1),
        at("x2", x2),
        at("y2", y2),
        Attribute("stroke", stroke),
        at("stroke-opacity", opacity)
      ),
      Vector.empty
    )
