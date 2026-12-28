package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

/** `module:line: message`, all in one line, as an error of Lua begins with its place. */
private[lua] object Placed:

  def unapply(text: String): Option[(String, String, String)] =
    val line = text.stripSuffix("\n")
    if line.contains('\n') then None
    else
      Line
        .findFirstMatchIn(line)
        .map(place => (line.take(place.start), place.group(1), line.drop(place.end)))

  private val Line = ":([0-9]++): ".r
