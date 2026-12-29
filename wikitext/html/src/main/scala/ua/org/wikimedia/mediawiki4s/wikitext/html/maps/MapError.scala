package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

/** Why a map is not shown, by the message of Kartographer that tells it. */
private[html] enum MapError(val key: String, val value: Option[String]):
  case MissingAttribute(name: String)
      extends MapError("kartographer-error-missing-attr", Some(name))
  case BadAttribute(name: String) extends MapError("kartographer-error-bad_attr", Some(name))
  case HalfPlace extends MapError("kartographer-error-latlon", None)

  /** The text is no JSON, by the message `fault`. */
  case BadJson(fault: String) extends MapError("kartographer-error-json", Some(fault))
  case NoObject extends MapError("kartographer-error-json-object", None)
  case NoType extends MapError("kartographer-error-json-type", None)
  case NotGeoJson extends MapError("kartographer-error-bad_data", None)
  case BadTitle(title: String) extends MapError("kartographer-error-title", Some(title))
