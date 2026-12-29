package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson

/** What the data of a map may be: Kartographer's `schemas/geojson.json`, each definition by its
  * name there, as the library that MediaWiki uses reads it. A rule for an object says nothing of
  * what is none, unless the schema asks for an object.
  */
private[html] object MapSchema:

  private type Rule = PhpJson => Boolean

  def isValid(items: Vector[PhpJson]): Boolean = items.forall(root)

  private val text: Rule =
    case _: PhpJson.Text => true
    case _               => false

  private val record: Rule =
    case _: PhpJson.Record => true
    case _                 => false

  private def number(isRight: Double => Boolean): Rule =
    case PhpJson.Whole(number) => isRight(number.toDouble)
    case PhpJson.Real(number)  => isRight(number)
    case _                     => false

  private val anyNumber = number(_ => true)

  private def word(all: String*): Rule =
    case PhpJson.Text(text) => all.contains(text)
    case _                  => false

  private def textLike(pattern: Regex): Rule =
    case PhpJson.Text(text) => pattern.matches(text)
    case _                  => false

  private def list(rule: Rule, least: Int = 0): Rule =
    case PhpJson.Items(all) => all.size >= least && all.forall(rule)
    case _                  => false

  private def both(one: Rule, other: Rule): Rule = value => one(value) && other(value)
  private def either(one: Rule, other: Rule): Rule = value => one(value) || other(value)

  /** An object that has `required`, and in each of `rules` a right value when it has one. */
  private def fields(required: String*)(rules: (String, Rule)*): Rule =
    case PhpJson.Record(fields) =>
      required.forall(fields.contains) &&
      rules.forall((name, rule) => fields.get(name).forall(rule))
    case _ => true

  /** An object without other fields than `names`. */
  private def only(names: String*): Rule =
    case PhpJson.Record(fields) => fields.keysIterator.forall(names.contains)
    case _                      => true

  private lazy val root: Rule = both(
    fields("type")("crs" -> crs, "bbox" -> list(anyNumber)),
    either(either(geometry, feature), either(featureCollection, externalData))
  )

  // The schema lets it be null, but then both kinds are right, where one alone may be
  private val crs: Rule = both(
    both(record, only("type", "properties")),
    both(
      fields("type", "properties")("type" -> text, "properties" -> record),
      either(namedCrs, linkedCrs)
    )
  )

  private def namedCrs: Rule = fields()(
    "type" -> word("name"),
    "properties" -> both(only("name"), fields("name")("name" -> text))
  )

  private def linkedCrs: Rule = fields()(
    "type" -> word("link"),
    "properties" -> fields("href")("href" -> MapAddress.isValid, "type" -> text)
  )

  private val LeastNumbers = 2
  private val LeastOfLine = 2

  /** The last position of a ring is the first one again. */
  private val LeastOfRing = 4

  private val position = list(anyNumber, LeastNumbers)
  private val lineString = list(position, LeastOfLine)
  private val linearRing = list(position, LeastOfRing)
  private val polygon = list(linearRing)

  /** What the coordinates of each kind are. */
  private val coordinates: Map[String, Rule] = Map(
    "Point" -> position,
    "MultiPoint" -> list(position),
    "LineString" -> lineString,
    "MultiLineString" -> list(lineString),
    "Polygon" -> polygon,
    "MultiPolygon" -> list(polygon)
  )

  private lazy val geometry: Rule =
    case PhpJson.Record(fields) =>
      fields.get("type") match
        case Some(PhpJson.Text("GeometryCollection")) =>
          fields.get("geometries").exists(list(geometry))
        case Some(PhpJson.Text(name)) =>
          coordinates.get(name).exists(rule => fields.get("coordinates").exists(rule))
        case _ => false
    case _ => false

  private lazy val feature: Rule = fields("geometry")(
    "type" -> word("Feature"),
    "geometry" -> either(_ == PhpJson.Null, geometry),
    "properties" -> simpleStyle,
    "id" -> either(text, anyNumber)
  )

  private lazy val featureCollection: Rule =
    fields("features")("type" -> word("FeatureCollection"), "features" -> list(feature))

  private lazy val externalData: Rule = both(
    fields("type", "service")("type" -> word("ExternalData"), "properties" -> simpleStyle),
    either(ofPage, ofService)
  )

  private def ofPage: Rule = fields("title")("service" -> word("page"), "title" -> text)

  private def ofService: Rule = both(
    either(fields("query")(), fields("ids")()),
    fields()(
      "service" -> word("geoshape", "geoline", "geopoint", "geomask"),
      "query" -> text,
      "ids" -> either(list(textLike(Item)), textLike(Items))
    )
  )

  private lazy val simpleStyle: Rule = both(
    record,
    fields()(
      "title" -> text,
      "description" -> text,
      "marker-size" -> word("small", "medium", "large"),
      "marker-symbol" -> textLike(Symbol),
      "marker-color" -> color,
      "stroke" -> color,
      "stroke-opacity" -> opacity,
      "stroke-width" -> number(_ >= 0),
      "fill" -> color,
      "fill-opacity" -> opacity
    )
  )

  private val color = textLike("#?(?:[0-9a-fA-F]{3}){1,2}\n?".r)
  private val opacity = number(opacity => opacity >= 0 && opacity <= 1)

  // PHP takes the end of a line at the end of a text for nothing, and digits and blanks of all
  // languages
  private val Id = "Q[1-9]\\p{Nd}{0,19}+"
  private val Blanks = "[\\p{Z}\\h\\x0B\\f\\n\\r\\x{85}]*+"
  private val Item = s"$Id\n?".r
  private val Items = s"$Id(?:$Blanks,$Blanks$Id)*+\n?".r
  private val Symbol = "[a-zA-Z0-9-]*+\n?".r
