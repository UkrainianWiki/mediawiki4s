package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.US_ASCII
import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.id.EntityId

/** An item or a property as its line of Wikidata's dump has it. The line is not parsed: only its
  * `id` was read.
  */
final class ItemLine private (text: Array[Byte], from: Int, until: Int, val id: EntityId):

  import ItemLine.*

  /** The entity in JSON, as `wbgetentities` writes it. */
  def json: Array[Byte] = Arrays.copyOfRange(text, from, until)

  /** Whether the item has a page on the wiki that Wikidata calls `site` (`ukwiki`). */
  def hasPageOn(site: String): Boolean =
    indexOf(text, bytes(s""""site":"$site""""), pages, until) != NotThere

  /** Where the pages begin, near the end of the line, the whole of which is looked through when it
    * has none. A `"` inside a text is written `\"`, so what is looked for is never in one.
    */
  private lazy val pages: Int = lastIndexOf(text, Pages, from, until).max(from)

private[wikidata] object ItemLine:

  private val NotThere = -1

  private val Items = bytes("""{"type":"item","id":"""")
  private val Properties = bytes("""{"type":"property",""")
  private val DataType = bytes(""""datatype":"""")
  private val WordEnd = bytes("""",""")
  private val Id = bytes(""""id":"""")
  private val AnyEntity = bytes("""{"type":"""")
  private val Pages = bytes(""""sitelinks":""")

  /** Far more than an id, or what a type of values is called, has. */
  private val LongestWord = 100

  /** The entity in the line of `text` from `from` to `until`, with or without the comma after it;
    * `None` when it is no item and no property.
    */
  def of(text: Array[Byte], from: Int, until: Int): Option[ItemLine] =
    val end = if until > from && text(until - 1) == ',' then until - 1 else until
    val start = startOfId(text, from, end)
    for
      number <- Option.when(start != NotThere && text(end - 1) == '}')(wordAt(text, start, end))
      id <- number.flatMap(EntityId.parse)
    yield ItemLine(text, from, end, id)

  /** Whether that line is another kind of entity, such as a lexeme. */
  def isOther(text: Array[Byte], from: Int, until: Int): Boolean =
    isAt(text, AnyEntity, from, until) && !Kinds.exists(isAt(text, _, from, until))

  private val Kinds = Vector(bytes("""{"type":"item""""), bytes("""{"type":"property""""))

  /** Where the id of an entity begins: right after its type, and a property's type of values. */
  private def startOfId(text: Array[Byte], from: Int, until: Int): Int =
    if isAt(text, Items, from, until) then from + Items.length
    else if !isAt(text, Properties, from, until) then NotThere
    else
      val after = from + Properties.length
      val at =
        if !isAt(text, DataType, after, until) then after
        else
          val start = after + DataType.length
          wordAt(text, start, until).fold(until)(start + _.length + WordEnd.length)
      if isAt(text, Id, at, until) then at + Id.length else NotThere

  /** The ASCII text from `from` to the next quote. */
  private def wordAt(text: Array[Byte], from: Int, until: Int): Option[String] =
    val end = (from until until.min(from + LongestWord)).find(text(_) == '"')
    end.map(at => String(text, from, at - from, US_ASCII))

  private def bytes(text: String): Array[Byte] = text.getBytes(US_ASCII)

  private def isAt(text: Array[Byte], what: Array[Byte], at: Int, until: Int): Boolean =
    at + what.length <= until &&
      Arrays.equals(text, at, at + what.length, what, 0, what.length)

  /** The first place of `what` from `from` on, [[NotThere]] when it is not before `until`. */
  @tailrec
  private def indexOf(text: Array[Byte], what: Array[Byte], from: Int, until: Int): Int =
    if from + what.length > until then NotThere
    else if startsLike(text, what, from) && isAt(text, what, from, until) then from
    else indexOf(text, what, from + 1, until)

  /** The last place of `what`. */
  private def lastIndexOf(text: Array[Byte], what: Array[Byte], from: Int, until: Int): Int =
    @tailrec
    def go(at: Int): Int =
      if at < from then NotThere
      else if startsLike(text, what, at) && isAt(text, what, at, until) then at
      else go(at - 1)
    go(until - what.length)

  /** Two bytes that are compared first: a quote alone is too common. */
  private def startsLike(text: Array[Byte], what: Array[Byte], at: Int): Boolean =
    text(at) == what(0) && text(at + 1) == what(1)
