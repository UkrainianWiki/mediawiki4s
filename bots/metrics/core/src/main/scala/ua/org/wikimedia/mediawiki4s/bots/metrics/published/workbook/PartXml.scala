package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import java.io.ByteArrayInputStream
import javax.xml.stream.XMLStreamConstants.*
import javax.xml.stream.{XMLInputFactory, XMLStreamReader}

import scala.annotation.tailrec
import scala.util.control.NonFatal
import scala.util.matching.Regex

/** Goes through the elements of a workbook's part, names without their prefixes. It stands at the
  * start of an element; each child that [[children]] gives must be read to its end, by [[text]],
  * [[richText]], [[skip]] or its own children. Whatever does not read is [[WorkbookError.Damaged]].
  */
private[published] final class PartXml private (parser: XMLStreamReader):

  import PartXml.*

  /** Reads all children, each added to what came of those before it. */
  @tailrec
  def children[A](before: A)(add: (A, String) => A): A =
    child() match
      case None       => before
      case Some(name) => children(add(before, name))(add)

  /** An attribute of the element at whose start this is. */
  def attribute(name: String): Option[String] =
    (0 until parser.getAttributeCount)
      .find(parser.getAttributeLocalName(_) == name)
      .map(parser.getAttributeValue(_))

  def required(name: String): String = attribute(name).getOrElse(throw damaged)

  /** The text of an element that has nothing else. */
  def text(): String =
    val built = StringBuilder()

    @tailrec
    def collect(): Unit =
      advance() match
        case CHARACTERS | CDATA | SPACE =>
          built ++= parser.getText
          collect()
        case END_ELEMENT                      => ()
        case START_ELEMENT | ENTITY_REFERENCE => throw damaged
        case _                                => collect()

    collect()
    built.toString

  /** The text of an element that has it in runs, each with its own look; how it sounds, which
    * Japanese texts have beside it, is left out.
    */
  def richText(): String =
    val built = StringBuilder()
    children(()) {
      case (_, "t") => built ++= plainText(): Unit
      case (_, "r") =>
        children(()) {
          case (_, "t") => built ++= plainText(): Unit
          case _        => skip()
        }
      case _ => skip()
    }
    built.toString

  /** Goes to the end of the element, whatever it has. */
  def skip(): Unit = skip(1)

  /** A text with the characters that it has as their codes, `_x000D_`. */
  private def plainText(): String = PartXml.plain(text())

  @tailrec
  private def skip(depth: Int): Unit =
    if depth > 0 then
      advance() match
        case START_ELEMENT => skip(depth + 1)
        case END_ELEMENT   => skip(depth - 1)
        case _             => skip(depth)

  @tailrec
  private def child(): Option[String] =
    advance() match
      case START_ELEMENT => Some(parser.getLocalName)
      case END_ELEMENT   => None
      case _             => child()

  @tailrec
  private def root(): String =
    advance() match
      case START_ELEMENT => parser.getLocalName
      case DTD           => throw damaged
      case _             => root()

  @tailrec
  private def end(): Unit = if advance() != END_DOCUMENT then end()

  private def advance(): Int = orDamaged(parser.next())

private[published] object PartXml:

  private val Coded = "_x([0-9A-Fa-f]{4})_".r
  private val Hexadecimal = 16

  /** `text` with the characters that it has as their codes. */
  def plain(text: String): String = Coded.replaceAllIn(
    text,
    code => Regex.quoteReplacement(Integer.parseInt(code.group(1), Hexadecimal).toChar.toString)
  )

  /** What `use` makes of the outermost element, which must have this name. */
  def read[A](part: Array[Byte], outermost: String)(use: PartXml => A): A =
    read(part, outermost, WorkbookError.Damaged)(use)

  /** As the other, `another` what a part with another outermost element is refused as. */
  def read[A](part: Array[Byte], outermost: String, another: WorkbookError)(use: PartXml => A): A =
    // The factories of the JDK are not said to be safe for several threads.
    val xml = PartXml(
      orDamaged(Factory.synchronized(Factory.createXMLStreamReader(ByteArrayInputStream(part))))
    )
    if xml.root() != outermost then throw Refusal(another)
    val read = use(xml)
    xml.end()
    read

  private def damaged: Refusal = Refusal(WorkbookError.Damaged)

  /** The JDK's parser fails on some broken files with other exceptions than its own. */
  private def orDamaged[A](step: => A): A =
    try step
    catch case NonFatal(_) => throw damaged

  private val EntityLimits = Vector(
    "jdk.xml.totalEntitySizeLimit",
    "jdk.xml.maxGeneralEntitySizeLimit",
    "jdk.xml.entityExpansionLimit",
    "jdk.xml.entityReplacementLimit"
  )

  private val NoLimit = "0"

  /** The JDK's own parser, whatever other one the class path has. It reads no document type and
    * opens nothing. Its limits for entities are off: they count each `&lt;` of a text, though
    * without a document type there is nothing to guard against.
    */
  private val Factory: XMLInputFactory =
    val factory = XMLInputFactory.newDefaultFactory()
    val off = Boolean.box(false)
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, off)
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, off)
    EntityLimits.filter(factory.isPropertySupported).foreach(factory.setProperty(_, NoLimit))
    factory
