package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The messages of MediaWiki's extension Kartographer 1.47 in English. */
private[wikitext] object MapMessages:

  private val Own: Map[String, String] = Map(
    "kartographer-error-context" ->
      "$1: $2",
    "kartographer-error-context-multi" ->
      "$1 problems:\n$2",
    "kartographer-error-json" ->
      "Couldn't parse JSON: $1",
    "kartographer-error-json-object" ->
      "The content must be a valid GeoJSON+simplestyle object or an array of such objects.",
    "kartographer-error-json-type" ->
      "Each GeoJSON+simplestyle object must have a non-empty type, e.g. <code>{ \"type\": \"Feature\" }</code>.",
    "kartographer-error-missing-attr" ->
      "Attribute \"$1\" is missing",
    "kartographer-error-bad_attr" ->
      "Attribute \"$1\" has an invalid value",
    "kartographer-error-bad_data" ->
      "The JSON content is not valid GeoJSON+simplestyle. The list below shows all attempts to interpret it according to [https://phabricator.wikimedia.org/diffusion/EKAR/browse/master/schemas/geojson.json the JSON Schema]. Not all are errors.",
    "kartographer-error-latlon" ->
      "Either both \"latitude\" and \"longitude\" parameters should be supplied or neither of them",
    "kartographer-error-title" ->
      "Title \"$1\" is not a valid map data page",
    "kartographer-static-mapframe-alt" ->
      "Map",
    "kartographer-coord-lat-pos-lon-pos" ->
      "$1°$2′$3″N $4°$5′$6″E",
    "kartographer-coord-lat-pos-lon-neg" ->
      "$1°$2′$3″N $4°$5′$6″W",
    "kartographer-coord-lat-neg-lon-pos" ->
      "$1°$2′$3″S $4°$5′$6″E",
    "kartographer-coord-lat-neg-lon-neg" ->
      "$1°$2′$3″S $4°$5′$6″W",
    "json-error-invalid-property-name" ->
      "The decoded property name is invalid"
  )

  /** With what may be wrong with JSON. */
  val English: Map[String, String] =
    Own ++ Notices.English.filter((key, _) => key.startsWith("json-error-"))

  /** The messages that a page with maps may show, beside those of [[Notices]]. */
  val Keys: Vector[String] = Own.keys.toVector
