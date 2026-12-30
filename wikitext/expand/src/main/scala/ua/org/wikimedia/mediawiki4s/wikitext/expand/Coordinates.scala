package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** A place that a page says it is about, or tells of: a call of `{{#coordinates:}}`, the function
  * of MediaWiki's extension GeoData. Nothing of it is seen in the page's text.
  *
  * @param latitude
  *   in degrees, from -90 to 90
  * @param longitude
  *   in degrees, from -180 to 180 on the earth and the moon, from 0 to 360 on the other `globe`s
  *   that GeoData knows
  * @param globe
  *   which body it is on, `earth` where the page does not say
  * @param isPrimary
  *   whether it is where the page's own subject is; a page has one of these at most
  * @param dim
  *   about how large what is there is, in metres: as the page says, or by its `kind`, else 1000
  * @param kind
  *   what is there, as `city` or `mountain` (`type` in the call)
  * @param name
  *   what the page calls it. As in MediaWiki it has a mark where the page gave a tag in it.
  * @param country
  *   its country's code, `UA`
  * @param region
  *   the code of the country's part, `30` of `UA-30`
  */
final case class Coordinates(
    latitude: Double,
    longitude: Double,
    globe: String,
    isPrimary: Boolean,
    dim: Long,
    kind: Option[String],
    name: Option[String],
    country: Option[String],
    region: Option[String]
):

  /** The same without the marks of tags. */
  private[wikitext] def withoutMarks: Coordinates = copy(
    // These two are in small letters, their marks too.
    globe = Marks.removedInAnyCase(globe),
    kind = kind.map(Marks.removedInAnyCase),
    name = name.map(Marks.removed)
  )

  /** How many letters its texts have. */
  private[expand] def length: Long =
    globe.length.toLong + kind.fold(0)(_.length) + name.fold(0)(_.length)

/** The places that a page has told of so far.
  *
  * @param others
  *   those that are not primary, in the order of the page
  * @param isOver
  *   whether the page was told that it has too many
  */
private[expand] final case class Places(
    primary: Option[Coordinates],
    others: Vector[Coordinates],
    isOver: Boolean
):

  def size: Int = primary.size + others.size

  def all: Vector[Coordinates] = primary.toVector ++ others

  def and(place: Coordinates): Places =
    if place.isPrimary then copy(primary = Some(place)) else copy(others = others :+ place)

private[expand] object Places:

  val None: Places = Places(Option.empty, Vector.empty, isOver = false)
