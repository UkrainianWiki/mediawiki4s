package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, SiteInfo}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PhpNumber, Urls}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.tags.WhenWhole

/** Writes the maps of the page `title` (`MapFrameAttributeGenerator`, `MapLinkAttributeGenerator`).
  *
  * @param revision
  *   that of the text, when it is saved
  */
final private[html] class MapHtml(
    rules: MapRules,
    general: SiteInfo.General,
    title: PageTitle,
    revision: Option[RevisionId]
):
  import MapHtml.*

  /** `map` with `words` in it. Data in no group are known to the server of maps by `id`, which
    * stands there as it is.
    */
  def html(map: PageMap, words: String, id: Option[String]): String =
    val groups = map.arguments.shown ++ id
    map.arguments.frame match
      case None        => link(map, words, groups)
      case Some(frame) => shown(map, frame, words, groups)

  private def link(map: PageMap, words: String, groups: Vector[String]): String =
    val asked = map.arguments
    val classes = "mw-kartographer-maplink" +: (map.colour.map(_ => "mw-kartographer-autostyled") ++
      Vector(asked.className) ++ Option.when(map.isNowhere)("error")).toVector
    val attributes =
      Vector(
        "class" -> classes.mkString(" "),
        "data-mw-kartographer" -> "maplink",
        "data-style" -> asked.style
      ) ++ address(asked) ++ placed(asked) ++ map.colour.map("style" -> styleOf(_)) ++
        overlays(groups)
    s"<a${written(attributes)}>$words</a>"

  private def shown(
      map: PageMap,
      frame: MapFrame,
      words: String,
      groups: Vector[String]
  ): String =
    val asked = map.arguments
    val container = "mw-kartographer-container" +: full(frame)
    val classes =
      if asked.isFrameless then
        Vector("mw-kartographer-map notheme noviewer mw-file-description") ++ container ++
          Floating.get(frame.align)
      else Vector("mw-kartographer-map notheme mw-file-description")
    val width = if frame.isFull then "100%" else s"${frame.width}px"
    val attributes =
      Vector(
        "class" -> classes.mkString(" "),
        "style" -> s"min-width: $width; min-height: ${frame.height}px;",
        "data-mw-kartographer" -> MapFrame.Name,
        "data-style" -> asked.style,
        "data-width" -> frame.width,
        "data-height" -> frame.height.toString
      ) ++ placed(asked) ++ overlays(groups) ++ address(asked)
    val inside = s"<a${written(attributes)}>${picture(map, frame, groups)}</a>"
    if asked.isFrameless then inside
    else
      val around = Vector(
        "class" -> (container :+ s"mw-halign-${frame.align}" :+ "noviewer").mkString(" "),
        "typeof" -> "mw:File/Thumb"
      )
      s"<figure${written(around)}>$inside<figcaption>$words</figcaption></figure>"

  private def full(frame: MapFrame): Vector[String] =
    Option.when(frame.isFull)("mw-kartographer-full").toVector

  /** The place that `asked` names. */
  private def placed(asked: MapArguments): Vector[(String, String)] =
    asked.zoom.map(zoom => "data-zoom" -> zoom.toString).toVector ++
      asked.place.toVector.flatMap: (latitude, longitude) =>
        Vector(
          "data-lat" -> PhpNumber.text(latitude),
          "data-lon" -> PhpNumber.text(longitude)
        )
      ++ asked.language.map("data-lang" -> _)

  /** What the map shows. No name of a group has a character that JSON writes otherwise. */
  private def overlays(groups: Vector[String]): Option[(String, String)] =
    Option.when(groups.nonEmpty)("data-overlays" -> groups.mkString("[\"", "\",\"", "\"]"))

  /** That of the special page with the map alone, which needs a place. */
  private def address(asked: MapArguments): Vector[(String, String)] =
    asked.place.toVector.map: (latitude, longitude) =>
      val language = Option(asked.shownLanguage).filter(_ != MapLanguages.OfPlaces)
      val parts =
        Vector(
          rules.specialPage,
          asked.zoom.getOrElse(0).toString,
          PhpNumber.text(latitude),
          PhpNumber.text(longitude)
        ) ++ language
      "href" -> Urls.local(parts.mkString("/"), "", general)

  private def picture(map: PageMap, frame: MapFrame, groups: Vector[String]): String =
    val asked = map.arguments
    val width = if frame.isFull then WidthOfFull else frame.width.toInt.toString
    val place = asked.place.fold(Vector(Unknown, Unknown)): (latitude, longitude) =>
      Vector(PhpNumber.text(latitude), PhpNumber.text(longitude))
    val view = asked.style +: asked.zoom.fold(Unknown)(_.toString) +: place :+
      s"${width}x${frame.height}"
    val address = s"${rules.server}/img/${view.mkString(",")}"
    val query = MapQuery.of(Vector("lang" -> asked.shownLanguage)) + (if groups.isEmpty then ""
                                                                      else ofData(groups))
    val attributes = Vector(
      "class" -> "mw-file-element",
      "src" -> s"$address.png?$query",
      "width" -> width,
      "height" -> frame.height.toString,
      "decoding" -> "async",
      "srcset" -> s"$address@2x.png?$query 2x",
      "alt" -> map.alt
    )
    s"<img${written(attributes)}>"

  /** By which the server asks the wiki for the data of `groups`. */
  private def ofData(groups: Vector[String]): String =
    val page = Vector("domain" -> rules.domain, "title" -> title.value.replace(' ', '_')) ++
      revision.map(revision => "revid" -> revision.value.toString)
    // What stands for an id is not written otherwise.
    val names = groups.map(one => if WhenWhole.isPlace(one) then one else MapQuery.encoded(one))
    s"&${MapQuery.of(page)}&groups=${names.mkString("%2C")}&parser=legacy"

private[html] object MapHtml:

  private def written(attributes: Vector[(String, String)]): String =
    HtmlAttributes.written(attributes.map(Attribute(_, _)))

  /** The server finds what is not told by the data. */
  private val Unknown = "a"

  /** How wide the picture of a map is that is as wide as the page
    * (`$wgKartographerStaticFullWidth`).
    */
  private val WidthOfFull = "1024"

  /** A link in the colour of its marker, with words that can be read on it (`contrastingFill`). */
  private def styleOf(colour: String): String =
    val digits = colour.drop(1)
    val whole = if digits.length == ShortColour then digits.flatMap(one => s"$one$one") else digits
    val light = whole
      .grouped(DigitsOfPart)
      .map(part => linear(Integer.parseInt(part, Hexadecimal) / MostOfColour))
      .zip(Weights)
      .map(_ * _)
      .sum
    s"background-color: $colour; color: ${if light > HalfLight then "#202122" else "#fff"};"

  // The luminance of https://www.w3.org/TR/WCAG20/#relativeluminancedef
  private def linear(part: Double): Double =
    if part <= DarkPart then part / DarkScale
    else math.pow((part + Offset) / (1 + Offset), Gamma)

  private val Weights = Vector(0.2126, 0.7152, 0.0722)
  private val HalfLight = 0.386
  private val ShortColour = 3
  private val DigitsOfPart = 2
  private val DarkPart = 0.03928
  private val DarkScale = 12.92
  private val Offset = 0.055
  private val Gamma = 2.4
  private val Hexadecimal = 16
  private val MostOfColour = 255.0

  private val Floating =
    Map("left" -> "floatleft", "center" -> "center", "right" -> "floatright")
