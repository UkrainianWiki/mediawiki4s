package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.io.StringReader
import java.math.BigInteger
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.regex.Pattern
import javax.xml.stream.{XMLInputFactory, XMLStreamConstants, XMLStreamException, XMLStreamReader}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.FileRules
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, Attributes, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  PageSource,
  Php,
  Problem,
  TimelineAsked,
  TimelineFile
}

/** A `<timeline>` of a page. `asked` is `None` for one that no wiki draws. */
final private[html] class Timeline(val asked: Option[TimelineAsked], val written: String)

/** Shows the timelines of a page as the extension EasyTimeline does on Wikimedia's wikis, whose
  * version is newer than that of MediaWiki 1.47: by the picture that the wiki has drawn, at an
  * address that follows from the text, and the parts of it that are links. Nothing is drawn here.
  */
final private[html] class Timelines(
    source: PageSource,
    files: FileRules,
    protocols: Vector[String]
):
  import Timelines.*

  private val known = mutable.HashMap.empty[String, Option[TimelineFile]]

  /** The areas of each, which a page may show in many places; `None` when they do not read. */
  private val areas = mutable.HashMap.empty[String, Option[String]]

  /** Asks about `all` in one question. */
  def ask(all: Vector[Timeline]): Unit =
    val unknown = all.flatMap(_.asked).distinct.filterNot(one => known.contains(one.name))
    if unknown.nonEmpty then
      val found = source.timelines(unknown)
      known ++= unknown.map(one => one.name -> found.get(one.name))

  /** The HTML of `timeline`, and what is not as the wiki has it. */
  def html(timeline: Timeline): (String, Option[Problem.Kind]) =
    val notDrawn = CoreTags.unsupported(timeline.written) -> Some(Problem.Kind.TimelineNotDrawn)
    (files.repositories.get(Here), timeline.asked) match
      case (None, _) => CoreTags.unsupported(timeline.written) -> Some(Problem.Kind.NoTag(Tag))
      case (_, None) => notDrawn
      case (Some(place), Some(TimelineAsked(name, _))) =>
        ask(Vector(timeline))
        known(name) match
          case None => shown(place.url, name, "") -> Some(Problem.Kind.TimelineNotSeen)
          case Some(TimelineFile.NotDrawn)     => notDrawn
          case Some(TimelineFile.Drawn(parts)) =>
            areas
              .getOrElseUpdate(name, mapOf(name, parts.getOrElse(""), protocols))
              .fold(notDrawn)(map => shown(place.url, name, map) -> None)

private[html] object Timelines:

  val Tag: String = "timeline"

  /** The timeline with `text`, which the page has as `written`. */
  def of(text: String, written: String): Timeline =
    // MediaWiki has a mark of its own for a tag in such a text, of which nobody knows the number.
    val isDrawn = text.indexOf(Mark) < 0 && text.getBytes(UTF_8).length <= MostBytes
    Timeline(Option.when(isDrawn)(TimelineAsked(nameOf(text), mayHaveLinks(text))), written)

  /** Under what a wiki keeps the picture of a timeline with `text`: the SHA-1 of what PHP writes of
    * the text, the options and the version of the pictures, in digits of the base 36.
    */
  def nameOf(text: String): String =
    val bytes = text.getBytes(UTF_8)
    val hash = MessageDigest.getInstance("SHA-1")
    hash.update(s"a:3:{s:4:\"code\";s:${bytes.length}:\"".getBytes(UTF_8))
    hash.update(bytes)
    hash.update(s"\";s:7:\"options\";a:0:{}s:10:\"ExtVersion\";i:$Version;}".getBytes(UTF_8))
    val name = BigInteger(1, hash.digest()).toString(Character.MAX_RADIX)
    "0" * (NameLength - name.length) + name

  /** Where the files of the wiki itself lie, in `FileRules.repositories`. */
  private val Here = "local"

  /** The version of the pictures (`Timeline::CACHE_VERSION`). */
  private val Version = 5
  private val NameLength = 31

  /** The longest text that is drawn (`Timeline::MAX_SOURCE_BYTES`). */
  private val MostBytes = 200_000

  private val Mark = '\u007f'

  /** Whether `text` may have links: `[[page]]`, `[address words]` or `link:address`. */
  private def mayHaveLinks(text: String): Boolean = Link.matcher(text).find()

  private val Link = Pattern.compile("\\[|link", Pattern.CASE_INSENSITIVE)

  private def shown(uploads: String, name: String, map: String): String =
    val image = Option.when(map.nonEmpty)(Attribute("usemap", s"#${mapName(name)}")).toVector :+
      Attribute("src", s"$uploads/$Tag/$name.svg")
    s"<div class=\"timeline-wrapper\">$map<img${HtmlAttributes.written(image)} /></div>"

  private def mapName(name: String): String = s"${Tag}_$name"

  /** The `<map>` with those of the areas in `text` that a page may have (`Timeline::fixMap`), empty
    * without any text, `None` when it is no XML.
    */
  private def mapOf(name: String, text: String, protocols: Vector[String]): Option[String] =
    if Php.trimmed(text).isEmpty then Some("")
    else
      val whole = Bare.matcher(text.replace(" >", " />")).replaceAll("&amp;")
      val opening = s"<map${HtmlAttributes.written(Vector(Attribute("name", mapName(name))))}>"
      try
        val reader = Factory.createXMLStreamReader(StringReader(s"$opening$whole</map>"))
        Some(s"$opening${areasOf(reader, protocols)}</map>")
      catch case _: XMLStreamException => None

  private def areasOf(reader: XMLStreamReader, protocols: Vector[String]): String =
    val all = StringBuilder()
    // One thread reads one file.
    var depth = 0 // scalafix:ok DisableSyntax.var
    while reader.hasNext do
      reader.next() match
        case XMLStreamConstants.START_ELEMENT =>
          depth += 1
          if depth == InMap && Attributes.lowered(reader.getLocalName) == "area" then
            all ++= areaOf(reader, protocols)
        case XMLStreamConstants.END_ELEMENT => depth -= 1
        case _                              => ()
    all.result()

  private def areaOf(reader: XMLStreamReader, protocols: Vector[String]): String =
    val attributes = Vector.tabulate(reader.getAttributeCount): at =>
      Attribute(reader.getAttributeLocalName(at), reader.getAttributeValue(at))
    if attributes.forall(mayHave(_, protocols)) then
      // A rectangle is what an area is that says nothing.
      val told = attributes.filterNot(one => one.name == "shape" && one.value == "rect")
      s"<area${HtmlAttributes.written(told)} />"
    else "<!-- illegal element removed -->\n"

  private def mayHave(attribute: Attribute, protocols: Vector[String]): Boolean =
    Attributes.lowered(attribute.name) match
      case "href" => attribute.value.startsWith("/") || protocols.exists(attribute.value.startsWith)
      case name   => Allowed(name)

  private val Allowed = Set("shape", "coords", "nohref", "alt", "tabindex", "title")

  /** How deep the areas stand in the file, which are not looked for deeper. */
  private val InMap = 2

  /** A `&` that begins no code of XML. */
  private val Bare = Pattern.compile("&(?!(?:amp|lt|gt|quot|apos|#[0-9]++|#x[0-9A-Fa-f]++);)")

  /** Without definitions of its own a file cannot name others or grow. */
  private val Factory: XMLInputFactory =
    val factory = XMLInputFactory.newDefaultFactory()
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false)
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false)
    factory
