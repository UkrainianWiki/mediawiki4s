package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Part, Passage}
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.Numerals
import ua.org.wikimedia.mediawiki4s.wikitext.html.tags.PageOfTags

/** Reads the maps of a page (`LegacyTagHandler`). */
final private[html] class MapTags(
    page: PageOfTags,
    site: ExpansionSite,
    rules: MapRules
):
  import MapTags.*

  private val language = page.facts.language
  private val reader = MapReader(
    rules,
    site.general.scriptpath,
    site.general.lang,
    language,
    Protocols(site.syntax.words.protocols)
  )
  private val numerals = Numerals.of(language, site.ownDigits)

  /** What `tag`, which stands at `place`, asks for and its data, or what is wrong with it. */
  def read(tag: Tag, place: TagPlace): Either[MapFault, (MapArguments, MapData)] =
    for
      arguments <- MapArguments
        .of(tag, place, rules, language)
        .left
        .map(MapFault(_, Vector.empty))
      data <- reader.read(tag.content.getOrElse(""))
    yield (arguments, data)

  /** The map of `data`, whose first marker that is counted is `marker`. `passage` reads its words.
    */
  def map(
      arguments: MapArguments,
      data: MapData,
      titles: Vector[Passage],
      marker: Option[MapData.Marker]
  )(passage: String => Passage): PageMap =
    val isLink = arguments.frame.isEmpty
    val text = arguments.text.orElse(marker.filter(_ => isLink).map(_.words))
    val words = text.map: text =>
      if text.forall(isPlain) then Part.Html(text) else Part.Of(passage(text))
    def usual = if isLink then Part.Html(placeOf(arguments)) else Part.Html("")
    val alt =
      if isLink || arguments.alt.nonEmpty then arguments.alt else page.message(UsualAlt)
    PageMap(
      arguments,
      data,
      words.getOrElse(usual),
      titles,
      alt,
      isNowhere = arguments.place.isEmpty && text.isEmpty,
      colour = marker.flatMap(_.colour).filter(_ => isLink && rules.markerColours)
    )

  private def placeOf(arguments: MapArguments): String =
    val (latitude, longitude) = arguments.place.getOrElse((0.0, 0.0))
    Escaping.htmlOnce:
      MapPlace.words(latitude, longitude, numerals)((key, values) => page.message(key, values*))

  /** What the page shows for `errors` of `tag` (`ErrorReporter`). `message` reads a message apart
    * from the page.
    */
  def told(errors: Vector[MapError], tag: Tag)(message: String => Part): Vector[Part] =
    val inside = errors.map(error => message(textOf(error)))
    val (key, parts) = inside match
      case Vector(_) => ("kartographer-error-context", inside)
      case _         =>
        val items =
          inside.flatMap(one => Vector(Part.Html("<li>"), one, Part.Html("</li>\n")))
        (
          "kartographer-error-context-multi",
          Part.Html("<ul>") +: items :+ Part.Html("</ul>")
        )
    val context = page.message(key, s"<${Attributes.lowered(tag.name)}>", Place.toString)
    val (before, after) = Escaping.htmlOnce(context).span(_ != Place)
    Part.Html(s"<div class=\"mw-kartographer-error\">$before") +: parts :+
      Part.Html(s"${after.drop(1)}</div>")

  private def textOf(error: MapError): String = error match
    case MapError.BadJson(fault) => page.message(error.key, page.message(fault))
    case _                       => page.message(error.key, error.value.toVector*)

private[html] object MapTags:

  val Names: Set[String] = Set(MapFrame.Name, "maplink")

  private val UsualAlt = "kartographer-static-mapframe-alt"

  /** Stands in a message for what is wrong. No text of a page has it. */
  private val Place = '\u0000'

  /** What MediaWiki does not read as wikitext. */
  private def isPlain(char: Char): Boolean =
    (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z') || (char >= '0' && char <= '9')
