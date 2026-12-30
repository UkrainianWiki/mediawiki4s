package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Php, PhpNumber, Tag, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.MapError.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.{Direction, MapRules}

/** What the attributes of a map ask for.
  *
  * @param frame
  *   how the map stands in the page, `None` for a link to one
  * @param place
  *   its latitude and its longitude
  * @param text
  *   the words of a link or what stands below a map, wikitext
  * @param language
  *   the one that the tag names
  * @param shownLanguage
  *   the one that the map has
  * @param group
  *   the name that the map gives to its own data, for other maps to show them too
  * @param shown
  *   the groups that the map shows, its own among them
  */
final private[html] case class MapArguments(
    frame: Option[MapFrame],
    place: Option[(Double, Double)],
    zoom: Option[Int],
    style: String,
    text: Option[String],
    alt: String,
    language: Option[String],
    shownLanguage: String,
    className: String,
    isFrameless: Boolean,
    group: Option[String],
    shown: Vector[String]
)

/** The size of a map and its side of the page.
  *
  * @param width
  *   pixels as the page writes them, or `full`
  */
final private[html] case class MapFrame(width: String, height: Int, align: String):

  def isFull: Boolean = width == MapFrame.Full

private[html] object MapFrame:

  val Name: String = "mapframe"

  /** As wide as the page. */
  val Full: String = "full"

/** Reads the attributes of a map (`MapTagArgumentValidator`). */
private[html] object MapArguments:

  /** Those of `tag`, which stands at `place` of a page in `language`, or all that is wrong with
    * them.
    */
  def of(
      tag: Tag,
      place: TagPlace,
      rules: MapRules,
      language: String
  ): Either[Vector[MapError], MapArguments] =
    val reader = ArgumentReader(tag, place, rules, language)
    Either.cond(reader.errors.isEmpty, reader.arguments, reader.errors)

final private class ArgumentReader(
    tag: Tag,
    place: TagPlace,
    rules: MapRules,
    pageLanguage: String
):
  import ArgumentReader.*

  private val written =
    Attributes.of(tag).map(one => one.name -> Php.trimmed(one.value)).toMap

  /** The value of `name` that `read` makes, or that it has another form. */
  private def valueOf[A](name: String)(read: String => Option[A]): Read[A] =
    written.get(name) match
      case None        => Right(None)
      case Some(value) => read(value).toRight(BadAttribute(name)).map(Some(_))

  private def whole(name: String): Read[Long] =
    valueOf(name)(value => Option.when(Whole.matches(value))(PhpNumber.whole(value)))

  /** A number of more than `most` counts as none. */
  private def degrees(name: String, most: Int): Read[Double] =
    valueOf(name)(value => Option.when(Decimal.matches(value))(value.toDouble))
      .map(_.filter(_.abs <= most))

  private val isFrame = Attributes.lowered(tag.name) == MapFrame.Name

  private val missing =
    if !isFrame then Vector.empty
    else Vector("width", "height").filterNot(written.contains).map(MissingAttribute(_))

  private val width: Read[String] =
    if !isFrame then Right(None) else valueOf("width")(widthOf)

  private def widthOf(value: String): Option[String] = value match
    case MapFrame.Full | "100%" => Some(MapFrame.Full)
    case Part()                 => Some(OfPart)
    case Digits()               => Some(value)
    case _                      => None

  private val height: Read[Long] = if !isFrame then Right(None) else whole("height")

  /** The sides that are written right, but are too short or too long. */
  private val wrongSides =
    val pixels = Vector(
      "width" -> width.toOption.flatten.filter(_ != MapFrame.Full).map(_.toDouble),
      "height" -> height.toOption.flatten.map(_.toDouble)
    )
    pixels.collect { case (name, Some(side)) if !isSide(side) => BadAttribute(name) }

  private val latitude = degrees("latitude", MostLatitude)
  private val longitude = degrees("longitude", MostLongitude)
  private val zoom =
    whole("zoom").filterOrElse(_.forall(zoom => zoom.abs <= MostZoom), BadAttribute("zoom"))
  private val style = valueOf("mapstyle")(Some(_).filter(rules.styles.contains))
  private val align =
    if width.toOption.flatten.forall(_ == MapFrame.Full) then Right(None)
    else valueOf("align")(Some(_).filter(Sides))
  private val className = valueOf("class")(Some(_).filter(ClassName.matches))

  private val group: Read[String] =
    if rules.groups then valueOf("group")(MapGroups.name) else Right(None)
  private val others: Read[Vector[String]] =
    if rules.groups then valueOf("show")(MapGroups.list) else Right(None)

  private def first(all: Either[MapError, Any]*): Vector[MapError] =
    all.toVector.flatMap(_.left.toOption)

  val errors: Vector[MapError] =
    val before = missing ++ first(width, height) ++ wrongSides ++ first(latitude, longitude)
    val half = (latitude, longitude) match
      case (Right(one), Right(other)) if before.isEmpty && one.isDefined != other.isDefined =>
        Vector(HalfPlace)
      case _ => Vector.empty
    before ++ half ++ first(zoom, style, align, className, group, others)

  /** What is asked for when nothing is wrong. */
  def arguments: MapArguments =
    def of[A](read: Read[A]) = read.toOption.flatten
    val language = written.get("lang").filter(MapLanguages.isKnown)
    val text = Attributes.wikitext(tag, place, "text").map(Php.trimmed)
    val usualSide = if Direction.of(pageLanguage) == "rtl" then "left" else "right"
    MapArguments(
      for
        width <- of(width)
        height <- of(height)
      yield
        val side = if width == MapFrame.Full then "none" else of(align).getOrElse(usualSide)
        MapFrame(width, height.toInt, side)
      ,
      of(latitude).zip(of(longitude)),
      of(zoom).map(_.toInt),
      of(style).getOrElse(rules.styles.head),
      text,
      written.getOrElse("alt", ""),
      language,
      language.getOrElse(
        if MapLanguages.isKnown(pageLanguage) then pageLanguage else MapLanguages.OfPlaces
      ),
      of(className).getOrElse(""),
      // A text is never shown without its frame
      written.contains("frameless") && text.forall(_.isEmpty),
      of(group),
      (of(others).getOrElse(Vector.empty) ++ of(group)).distinct
    )

private object ArgumentReader:

  /** The value of an attribute, `None` when the tag does not have it. */
  type Read[A] = Either[MapError, Option[A]]

  private val Whole = "-?[0-9]++".r
  private val Decimal = "-?(?:[0-9]++(?:\\.[0-9]++)?|\\.[0-9]++)".r
  private val Digits = "[0-9]++".r
  private val Part = "[1-9][0-9]?%".r
  private val ClassName = "(?:[A-Za-z][A-Za-z0-9_-]*+)?".r

  private val Sides = Set("left", "center", "right")

  /** The width of a map that asks for a part of the page. */
  private val OfPart = "300"

  private val MostLatitude = 90
  private val MostLongitude = 360
  private val MostZoom = 100
  private val LongestSide = 65535

  private def isSide(pixels: Double): Boolean = pixels >= 1 && pixels <= LongestSide
