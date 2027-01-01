package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.{HexFormat, Locale}

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson
import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson.{Items, Record, Text}
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.MapData.*

/** What a map shows, GeoJSON.
  *
  * @param isPlain
  *   whether a title has no wikitext, so that MediaWiki does not read it
  */
final private[html] class MapData(val items: Vector[PhpJson], isPlain: String => Boolean):

  /** The titles and the descriptions that are read as wikitext, in MediaWiki's order. */
  def titles: Vector[String] =
    val found = Vector.newBuilder[String]
    changed: text =>
      if !isPlain(text) then found += text
      text
    : Unit
    found.result()

  /** The same with `html` in place of the [[titles]]. */
  def withTitles(html: Vector[String]): MapData =
    val next = html.iterator
    changed(text => if isPlain(text) then text else next.next())

  private def changed(title: String => String): MapData =
    MapData(items.map(sanitized(_, title)), isPlain)

  /** The same with a number or a letter for each marker that asks for one, counted on from
    * `counters`, by the names that they ask by; those then, and the first marker.
    */
  def numbered(counters: Map[String, Int]): (MapData, Map[String, Int], Option[Marker]) =
    val all = counted(items, Counted(Vector.empty, counters, None))
    (MapData(all.items, isPlain), all.counters, all.first)

  /** By which the server of maps knows the data. */
  lazy val id: String =
    val hash =
      MessageDigest.getInstance("SHA-1").digest(PhpJson.write(Items(items)).getBytes(UTF_8))
    s"${MapData.IdBeginning}${HexFormat.of.formatHex(hash)}"

private[html] object MapData:

  /** With what each id begins, and how many characters follow. */
  val IdBeginning: String = "_"
  val HashLength: Int = 40

  private val Properties = "properties"
  private val Titles = Vector("title", "description")

  /** `json` without the fields that begin with `_`, and with `change` made to each title and
    * description, the inner ones first. (`SimpleStyleParser::recursivelySanitizeAndParseWikitext`)
    */
  private[maps] def sanitized(json: PhpJson, change: String => String): PhpJson = json match
    case Items(all)     => Items(all.map(sanitized(_, change)))
    case Record(fields) =>
      val inner = fields.collect:
        case (name, value) if !name.startsWith("_") => name -> sanitized(value, change)
      Record(inner.get(Properties) match
        case Some(Record(own)) => inner.updated(Properties, Record(titled(own, change)))
        case _                 => inner)
    case other => other

  /** What is no text, nor one for each language, goes. */
  private def titled(own: Fields, change: String => String): Fields =
    Titles.foldLeft(own): (fields, name) =>
      fields.get(name) match
        case None                              => fields
        case Some(Text(text)) if text.nonEmpty => fields.updated(name, Text(change(text)))
        case Some(Record(byLanguage))          =>
          val texts = byLanguage.collect:
            case (code, Text(text)) if text.nonEmpty => code -> Text(change(text))
          if texts.isEmpty then fields.removed(name) else fields.updated(name, Record(texts))
        case Some(_) => fields.removed(name)

  /** A marker that asked for a number or a letter.
    *
    * @param words
    *   what a link shows for it
    * @param colour
    *   its own, as a style sheet has it: `#` and 3 or 6 digits
    */
  final case class Marker(words: String, colour: Option[String])

  /** With or without its `#`; PHP lets a line end after it. */
  private val Colour = "#?((?:[0-9A-Fa-f]{3}){1,2})\\n?".r

  private def colourOf(own: Fields): Option[String] = own
    .get("marker-color")
    .collect:
      case Text(Colour(digits)) => s"#${digits.toLowerCase(Locale.ROOT)}"

  private type Fields = VectorMap[String, PhpJson]

  final private case class Counted(
      items: Vector[PhpJson],
      counters: Map[String, Int],
      first: Option[Marker]
  )

  private val Symbol = "marker-symbol"
  private val Numbers = "-number"
  private val Letters = "-letter"
  private val MostNumbers = 99
  private val MostLetters = 26

  /** Counts the markers among `values` (`SimpleStyleParser::updateMarkerSymbolCounters`). */
  private def counted(values: Vector[PhpJson], before: Counted): Counted =
    values.foldLeft(before.copy(items = Vector.empty)):
      case (known, Record(fields)) =>
        val (marked, counters, shown) = marker(fields, known.counters)
        val withOwn = Counted(known.items, counters, known.first.orElse(shown))
        // MediaWiki looks into a collection only while it has met no marker.
        val list =
          Vector("features", "geometries").find(name => marked.get(name).exists(_ != PhpJson.Null))
        list.map(name => name -> marked(name)) match
          case Some((name, Items(inner))) if inner.nonEmpty && withOwn.first.isEmpty =>
            val all = counted(inner, withOwn)
            all.copy(items = known.items :+ Record(marked.updated(name, Items(all.items))))
          case _ => withOwn.copy(items = known.items :+ Record(marked))
      case (known, other) => known.copy(items = known.items :+ other)

  /** `fields` with a number or a letter for a marker that asks for one, and that. */
  private def marker(
      fields: Fields,
      counters: Map[String, Int]
  ): (Fields, Map[String, Int], Option[Marker]) =
    val asked = fields.get(Properties) match
      case Some(Record(own)) => own.get(Symbol).collect { case Text(name) => own -> name }
      case _                 => None
    asked.filter((_, name) => name.startsWith(Numbers) || name.startsWith(Letters)) match
      case None              => (fields, counters, None)
      case Some((own, name)) =>
        val isNumber = name.startsWith(Numbers)
        val count =
          (counters.getOrElse(name, 0) + 1).min(if isNumber then MostNumbers else MostLetters)
        val shown = if isNumber then count.toString else ('a' + count - 1).toChar.toString
        val changed = Record(own.updated(Symbol, Text(shown)))
        val marker = Marker(shown.toUpperCase(Locale.ROOT), colourOf(own))
        (fields.updated(Properties, changed), counters.updated(name, count), Some(marker))
