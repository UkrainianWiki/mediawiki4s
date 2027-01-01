package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{InputStream, InputStreamReader}
import java.nio.charset.StandardCharsets.UTF_8
import javax.xml.stream.XMLStreamConstants.*
import javax.xml.stream.{XMLInputFactory, XMLStreamException, XMLStreamReader}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, TextParts}
import ua.org.wikimedia.mediawiki4s.id.PageId

/** Goes through the elements of some XML. It stands at the start of an element, whose children
  * [[child]] then gives; each of them must be read to its end, by [[text]], [[skip]] or its own
  * children, before the next is asked for. So a name is only ever looked for among the children of
  * one element, never deeper.
  *
  * Whatever does not read is [[DumpError.Damaged]], without the parser's message, which may quote
  * the file.
  */
private[pages] final class XmlCursor private (parser: XMLStreamReader, name: String):

  import XmlCursor.*

  // The state of a stream.
  // scalafix:off DisableSyntax.var
  private var place = ""
  // scalafix:on DisableSyntax.var
  private val built = StringBuilder()

  /** From here on a failure names the page it is in. */
  def within(page: PageId): Unit = place = s"page ${page.value}: "

  /** From here on a failure names the page before it. */
  def after(page: PageId): Unit = place = s"after page ${page.value}: "

  def damaged(what: String): DumpError = TextParts.damaged(name, place + what)

  /** Goes to the start of the outermost element. */
  @tailrec
  def root(): Unit =
    advance() match
      case START_ELEMENT => ()
      case DTD           => throw damaged("a document type, which no export has")
      case _             => root()

  /** Goes to the end of the XML, once the outermost element has ended. */
  @tailrec
  def end(): Unit = if advance() != END_DOCUMENT then end()

  /** Goes to the start of the next child and gives its name, or to the end of the element: `None`.
    */
  @tailrec
  def child(): Option[String] =
    advance() match
      case START_ELEMENT => Some(parser.getLocalName)
      case END_ELEMENT   => None
      case _             => child()

  /** Reads all children that are left, each added to what came of those before it. */
  @tailrec
  def children[A](before: A)(add: (A, String) => A): A =
    child() match
      case None        => before
      case Some(found) => children(add(before, found))(add)

  /** An attribute of the element at whose start this is. */
  def attribute(attribute: String): Option[String] =
    (0 until parser.getAttributeCount)
      .find(parser.getAttributeLocalName(_) == attribute)
      .map(parser.getAttributeValue(_))

  /** Goes to the end of the element, which must hold nothing but text, and gives it. */
  def text(): String =
    built.setLength(0)
    collect()
    built.toString

  /** Goes to the end of the element, whatever it holds. */
  def skip(): Unit = skip(1)

  @tailrec
  private def skip(depth: Int): Unit =
    if depth > 0 then
      advance() match
        case START_ELEMENT => skip(depth + 1)
        case END_ELEMENT   => skip(depth - 1)
        case _             => skip(depth)

  @tailrec
  private def collect(): Unit =
    advance() match
      case CHARACTERS | CDATA | SPACE =>
        built.appendAll(parser.getTextCharacters, parser.getTextStart, parser.getTextLength): Unit
        collect()
      case END_ELEMENT                      => ()
      case START_ELEMENT | ENTITY_REFERENCE => throw damaged(NoXml)
      case _                                => collect()

  private def advance(): Int =
    try parser.next()
    catch case _: XMLStreamException => throw damaged(NoXml)

private[pages] object XmlCursor:

  private val NoXml = "not the XML of an export, or cut short"

  /** Before the outermost element of `in`, which is closed by nobody. The factories of the JDK are
    * not said to be safe for several threads, so one at a time makes its parser.
    */
  def open(in: InputStream, name: String, factory: XMLInputFactory): XmlCursor =
    val text = InputStreamReader(in, UTF_8.newDecoder)
    try XmlCursor(factory.synchronized(factory.createXMLStreamReader(text)), name)
    catch case _: XMLStreamException => throw TextParts.damaged(name, NoXml)
