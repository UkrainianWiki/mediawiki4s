package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** A body in space with the degrees that a longitude on it may have.
  *
  * @param east
  *   the sign of a longitude to the east: on some bodies the degrees are counted to the west
  */
private[expand] final case class Globe(name: String, least: Double, most: Double, east: Int)

private[expand] object Globe:

  private val HalfCircle = 180.0
  private val Circle = 360.0

  val Earth: Globe = Globe("earth", -HalfCircle, HalfCircle, 1)

  private val Westward = Set(
    "mercury",
    "phobos",
    "deimos",
    "ganymede",
    "callisto",
    "io",
    "europa",
    "mimas",
    "enceladus",
    "tethys",
    "dione",
    "rhea",
    "titan",
    "hyperion",
    "iapetus",
    "phoebe"
  )

  private val Eastward =
    Set("venus", "mars", "miranda", "ariel", "umbriel", "titania", "oberon", "triton", "pluto")

  /** The one called `name`, in small letters; one that is not known has both kinds of degrees. */
  def named(name: String): Globe = name match
    case Earth.name          => Earth
    case "moon"              => Earth.copy(name = name)
    case _ if Westward(name) => Globe(name, 0, Circle, -1)
    case _ if Eastward(name) => Globe(name, 0, Circle, 1)
    case _                   => Globe(name, -Circle, Circle, 1)
