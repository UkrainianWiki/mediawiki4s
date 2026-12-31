package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.{US_ASCII, UTF_8}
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

  /** How many bytes [[json]] has. */
  private[wikidata] def length: Int = until - from

  /** The same line that does not hold what stands around it. */
  private[wikidata] def alone: ItemLine = ItemLine(json, 0, length, id)

  /** The names of the entity in every language and its pages, for which its statements are not
    * parsed. It fails when they are no JSON.
    */
  private[wikidata] def names: EntityNames = EntityNames.of:
    case EntityNames.Pages => pagesInJson
    case field             => valueAfter(indexOf(text, bytes(s""""$field":"""), from, until), field)

  /** The titles of the item's pages by their wikis, found without the rest of the line. */
  private[wikidata] def pagesOn: Map[String, String] = EntityNames.pages(pagesInJson)

  private def pagesInJson: Option[ujson.Value] = valueAfter(pages, EntityNames.Pages)

  /** The statements, to be gone over; `None` when it has no such field. */
  private[wikidata] def claims: Option[JsonWalk] =
    walkAfter(indexOf(text, Claims, from, until), Claims)

  /** The pages, to be gone over; `None` when it has no such field, as a property. */
  private[wikidata] def sitelinks: Option[JsonWalk] = walkAfter(pages, Pages)

  private def walkAfter(at: Int, name: Array[Byte]): Option[JsonWalk] =
    Option.when(at != NotThere)(JsonWalk(text, at + name.length, until))

  /** The object that stands after the name `field` at `at`. */
  private def valueAfter(at: Int, field: String): Option[ujson.Value] =
    val start = at + field.length + QuotesAndColon
    if at == NotThere || !isObjectAt(text, start) then None
    // Of bytes ujson would refuse, or drop, half of a character that takes two
    else Some(ujson.read(String(text, start, endOfValue(text, start, until) - start, UTF_8)))

  /** Whether the item has a page on the wiki that Wikidata calls `site` (`ukwiki`). */
  def hasPageOn(site: String): Boolean =
    pages != NotThere && indexOf(text, bytes(s""""site":"$site""""), pages, until) != NotThere

  /** Where the pages begin, near the end of the line, the whole of which is looked through when it
    * has none. A `"` inside a text is written `\"`, so what is looked for is never in one.
    */
  private lazy val pages: Int = lastIndexOf(text, Pages, from, until)

private[wikidata] object ItemLine:

  private val NotThere = -1

  private val Items = bytes("""{"type":"item","id":"""")
  private val Properties = bytes("""{"type":"property",""")
  private val DataType = bytes(""""datatype":"""")
  private val WordEnd = bytes("""",""")
  private val Id = bytes(""""id":"""")
  private val AnyEntity = bytes("""{"type":"""")
  private val Pages = bytes(""""sitelinks":""")
  private val Claims = bytes(""""claims":""")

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

  /** Both quotes of a name and the colon after it. */
  private val QuotesAndColon = 3

  /** A backslash and what it stands before. */
  private val EscapeLength = 2

  /** Whether an object with anything in it begins at `at`: PHP writes an empty one as a list. */
  private def isObjectAt(text: Array[Byte], at: Int): Boolean =
    at + 1 < text.length && text(at) == '{' && text(at + 1) != '}'

  /** Where the object ends that begins at `from`; `until` when it does not end. */
  private def endOfValue(text: Array[Byte], from: Int, until: Int): Int =
    @tailrec
    def go(at: Int, depth: Int, inText: Boolean): Int =
      if at >= until then until
      else
        text(at) match
          case '\\' if inText => go(at + EscapeLength, depth, inText)
          case '"'            => go(at + 1, depth, !inText)
          case '{' if !inText => go(at + 1, depth + 1, inText)
          case '}' if !inText => if depth == 1 then at + 1 else go(at + 1, depth - 1, inText)
          case _              => go(at + 1, depth, inText)
    go(from, 0, inText = false)

  /** Two bytes that are compared first: a quote alone is too common. */
  private def startsLike(text: Array[Byte], what: Array[Byte], at: Int): Boolean =
    text(at) == what(0) && text(at + 1) == what(1)
