package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The messages of MediaWiki's extension GeoData in English. */
private[wikitext] object CoordinateMessages:

  val English: Map[String, String] = Map(
    "geodata-bad-input" ->
      "Invalid arguments have been passed to the <nowiki>{{#coordinates:}}</nowiki> function",
    "geodata-bad-latitude" -> "<nowiki>{{#coordinates:}}</nowiki>: invalid latitude",
    "geodata-bad-longitude" -> "<nowiki>{{#coordinates:}}</nowiki>: invalid longitude",
    "geodata-multiple-primary" ->
      "<nowiki>{{#coordinates:}}</nowiki>: cannot have more than one primary tag per page",
    "geodata-limit-exceeded" ->
      ("The limit of $1 <nowiki>{{#coordinates:}}</nowiki> {{PLURAL:$1|tag|tags}} per page " +
        "has been exceeded")
  )

  /** The messages that a page with coordinates may show. */
  val Keys: Vector[String] = English.keys.toVector
