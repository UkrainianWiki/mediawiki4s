package ua.org.wikimedia.mediawiki4s.wikitext.html.files

/** The codes of languages. */
private[files] object Languages:

  /** Whether `code` has the form of a language's (`LanguageCode::isWellFormedLanguageTag`). */
  def isTag(code: String): Boolean = Tag.matches(code)

  // Its parts are never read twice (`*+`), for which Java would take stack for each of them.
  private val Tag =
    val variant = "(?:[a-z0-9]{5,8}|[0-9][a-z0-9]{3})"
    val extension = "[a-wy-z](?:-[a-z0-9]{2,8})++"
    val own = "x(?:-[a-z0-9]{1,8})++"
    val usual = "(?:[a-z]{2,8}|[a-z]{2,3}-[a-z]{3})(?:-[a-z]{4})?(?:-(?:[a-z]{2}|[0-9]{3}))?" +
      s"(?:-$variant)*+(?:-$extension)*+(?:-$own)?"
    val old =
      "en-gb-oed|i-(?:ami|bnn|default|enochian|hak|klingon|lux|mingo|navajo|pwn|tao|tay|tsu)" +
        "|no-(?:bok|nyn)|sgn-(?:be-(?:fr|nl)|ch-de)|zh-min-nan"
    s"(?i)(?:$usual|$own|$old)".r
