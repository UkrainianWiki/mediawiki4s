package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The messages of MediaWiki's extension Wikibase 1.47 in English that a page may show, wikitext
  * all of them.
  */
private[wikitext] object ItemMessages:

  val English: Map[String, String] = Map(
    "wikibase-error-invalid-entity-id" ->
      "The ID \"$2\" is unknown to the system. Please use a valid entity ID.",
    "wikibase-error-exceeded-entity-access-limit" ->
      "Too many {{WBREPONAME}} entities accessed. Number of entities loaded: $2/$3.",
    "wikibase-error-exceeded-referenced-entity-id-limit" ->
      "Too many \"mw.wikibase.getReferencedEntityId\" calls, only up to $2 {{PLURAL:$2|allowed}}.",
    "wikibase-error-serialize-error" -> "Failed to serialize data.",
    "wikibase-error-deserialize-error" -> "Failed to deserialize data."
  )

  val Keys: Vector[String] = English.keys.toVector.sorted
