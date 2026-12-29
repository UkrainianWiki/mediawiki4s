package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson.{Items, Record, Text}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.MapError.*

/** Reads the data of maps (`SimpleStyleParser`).
  *
  * @param scriptPath
  *   where the wiki's `api.php` is
  * @param language
  *   the wiki's
  * @param pageLanguage
  *   that of the page
  */
final private[html] case class MapReader(
    rules: MapRules,
    scriptPath: String,
    language: String,
    pageLanguage: String,
    protocols: Protocols
):
  import MapReader.*

  /** The names of pages with data have no other namespaces than their own. */
  private val titles = Titles(TitleCodec(Vector.empty).forLanguage(language))

  /** What `text` has, the text of a tag, or what is wrong with it. */
  def read(text: String): Either[MapFault, MapData] =
    if text == "0" || Php.trimmed(text).isEmpty then Right(MapData(Vector.empty, isPlain))
    else
      for
        json <- PhpJson
          .readFixing(PhpJson.withoutComments(text))
          .left
          .map(fault => MapFault(BadJson(fault.message)))
        items = json match
          case Items(all) => all
          case one        => Vector(one)
        _ <- items.iterator.flatMap(wrongIn).nextOption().map(MapFault(_)).toLeft(())
        _ <- Either.cond(MapSchema.isValid(items), (), MapFault(NotGeoJson))
        addressed = items.map(ofElsewhere)
        wrong = addressed.flatMap(_.left.toOption)
        whole = addressed.zip(items).map((found, item) => found.getOrElse(item))
        data = MapData(whole.map(MapData.sanitized(_, identity)), isPlain)
        // MediaWiki reads the titles before it looks whether something is wrong
        read <- Either.cond(wrong.isEmpty, data, MapFault(wrong, data.titles))
      yield read

  private def isPlain(title: String): Boolean =
    Escaping.bytes(title) < LongTitle && Escaping.wikitext(title, protocols) == title

  /** `item` with an address in place of what names data of elsewhere. */
  private def ofElsewhere(item: PhpJson): Either[MapError, PhpJson] = item match
    case Record(fields) if fields.get("type").contains(External) =>
      val service = fields.get("service").fold("")(textOf)
      val address =
        if service == "page" then ofPage(fields.get("title").fold("")(textOf))
        else Right(ofService(service, fields))
      address.map: url =>
        // MediaWiki leaves out how the data of a page is to look
        val style = fields.get("properties").filter(_ => service != "page")
        Record(
          VectorMap("type" -> External, "service" -> Text(service), "url" -> Text(url)) ++
            style.map("properties" -> _)
        )
    case _ => Right(item)

  private def ofService(service: String, fields: VectorMap[String, PhpJson]): String =
    val ids = fields
      .get("ids")
      .map:
        case Items(all) => all.map(textOf).mkString(",")
        case one        => BetweenIds.replaceAllIn(textOf(one), ",")
    val query = Vector("getgeojson" -> "1") ++ ids.map("ids" -> _) ++
      fields.get("query").map("query" -> textOf(_))
    // The server has no service for all but a shape
    val name = if service == "geomask" then "geoshape" else service
    s"${rules.server}/$name?${MapQuery.of(query)}"

  private def ofPage(name: String): Either[MapError, String] =
    titles
      .read(name)
      .filter(title => title.fragment.isEmpty && isOfMap(title.text.value))
      .filterNot(_ => name.exists(isMark))
      .toRight(BadTitle(name))
      .map: title =>
        val query = Vector(
          "format" -> "json",
          "formatversion" -> "2",
          "action" -> "jsondata",
          "title" -> title.text.value,
          "uselang" -> pageLanguage
        )
        s"$scriptPath/api.php?${MapQuery.of(query)}"

/** What is wrong with the data of a map, and the titles in them that are read nevertheless. */
final private[html] case class MapFault(errors: Vector[MapError], titles: Vector[String])

private[html] object MapFault:

  def apply(error: MapError): MapFault = MapFault(Vector(error), Vector.empty)

private[html] object MapReader:

  private val External = Text("ExternalData")

  /** What is wrong with `item` at a first look. */
  private def wrongIn(item: PhpJson): Option[MapError] = item match
    case Record(fields) =>
      fields.get("type") match
        case Some(Text(name)) if name.nonEmpty && name != "0" => None
        case _                                                => Some(NoType)
    case _ => Some(NoObject)

  private def textOf(json: PhpJson): String = json match
    case Text(text) => text
    case _          => ""

  /** A title of so many bytes is always read as wikitext. */
  private val LongTitle = 65536

  private val BetweenIds = "[ \t\n\u000b\f\r]*+,[ \t\n\u000b\f\r]*+".r

  private val Ending = ".map"

  private def isOfMap(name: String): Boolean = name.endsWith(Ending) && name != Ending

  /** Marks of the direction of a text, which other titles lose. */
  private def isMark(char: Char): Boolean =
    char == '\u200e' || char == '\u200f' || (char >= '\u202a' && char <= '\u202e')

/** Queries of addresses. */
private[maps] object MapQuery:

  /** `wfArrayToCgi`. */
  def of(fields: Vector[(String, String)]): String =
    fields.map((name, value) => s"${encoded(name)}=${encoded(value)}").mkString("&")

  private def encoded(text: String): String = Urls.percent(text, "-_. ").replace(' ', '+')
