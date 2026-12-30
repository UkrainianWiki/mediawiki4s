package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The message of MediaWiki 1.47 about `<indicator>` in English. */
private[wikitext] object IndicatorMessages:

  val NoName: String = "invalid-indicator-name"

  val English: Map[String, String] = Map(
    NoName ->
      ("<strong>Error:</strong> Page status indicators' <code>name</code> attribute " +
        "must not be empty.")
  )

  val Keys: Vector[String] = English.keys.toVector
