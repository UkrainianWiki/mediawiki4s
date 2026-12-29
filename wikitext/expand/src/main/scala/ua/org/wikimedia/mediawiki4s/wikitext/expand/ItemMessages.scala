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
    "wikibase-error-deserialize-error" -> "Failed to deserialize data.",
    "wikibase-property-render-error" ->
      "Failed to render property $1: $2",
    "wikibase-property-notfound" ->
      "$1 property not found.",
    "wikibase-snakview-snaktypeselector-somevalue" ->
      "unknown value",
    "wikibase-snakview-snaktypeselector-novalue" ->
      "no value",
    "wikibase-undeserializable-value" ->
      "The value is invalid and cannot be displayed.",
    "wikibase-snakformatter-valuetype-mismatch" ->
      "The value's type \"$1\" does not match Property's type \"$2\".",
    "wikibase-snakformatter-property-not-found" ->
      "Property $1 not found, cannot determine the data type to use.",
    "wikibase-time-precision-CE" ->
      "$1 CE",
    "wikibase-time-precision-Gannum" ->
      "$1 billion years CE",
    "wikibase-time-precision-Mannum" ->
      "$1 million years CE",
    "wikibase-time-precision-annum" ->
      "{{PLURAL:$1|$1 year|$1 years}} CE",
    "wikibase-time-precision-millennium" ->
      "$1. millennium",
    "wikibase-time-precision-century" ->
      "$1. century",
    "wikibase-time-precision-10annum" ->
      "$1s",
    "wikibase-time-precision-BCE" ->
      "$1 BCE",
    "wikibase-time-precision-BCE-Gannum" ->
      "$1 billion years BCE",
    "wikibase-time-precision-BCE-Mannum" ->
      "$1 million years BCE",
    "wikibase-time-precision-BCE-annum" ->
      "{{PLURAL:$1|$1 year|$1 years}} BCE",
    "wikibase-time-precision-BCE-millennium" ->
      "$1. millennium BCE",
    "wikibase-time-precision-BCE-century" ->
      "$1. century BCE",
    "wikibase-time-precision-BCE-10annum" ->
      "$1s BCE"
  )

  val Keys: Vector[String] = English.keys.toVector.sorted
