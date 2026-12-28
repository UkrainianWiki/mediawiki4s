package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

/** What is wrong in a style sheet: the key of MediaWiki's message about it and the values of the
  * message.
  */
final private[html] case class StyleError(message: String, values: Vector[String])

private[html] object StyleError:

  /** `templatestyles-error-{key}` about `place` and the property or the rule `name`. */
  private[styles] def apply(key: String, place: CssPlace, name: String*): StyleError =
    StyleError(s"templatestyles-error-$key", Vector(s"${place.line}", s"${place.column}") ++ name)
