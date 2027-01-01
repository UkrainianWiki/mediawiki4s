package ua.org.wikimedia.mediawiki4s.wikitext

/** The tags of HTML that a page may have. MediaWiki 1.47 makes a plain `<` of any other
  * (`Sanitizer::internalRemoveHtmlTags`).
  */
private[wikitext] object HtmlTags:

  /** Whether the `<` of `text` at `at` begins one: a known name follows it, or a `/` and the name,
    * and a `>` closes the tag before the next `<`.
    */
  def beginsAt(text: String, at: Int): Boolean = nameAt(text, at).isDefined

  /** What `text`, the attributes of a tag, says by their names in lower case, as
    * `Sanitizer::decodeTagAttributes` reads it; the last of a name counts. Unlike [[TagAttributes]]
    * it gives what is no name too: [[Covered]] is to see a call that stands among them.
    */
  def attributes(text: String): Map[String, String] =
    Attribute
      .findAllMatchIn(text)
      .map: found =>
        val value = Vector("double", "single", "plain").map(found.group)
        Stretch.lowerCase(found.group("name")) -> value.flatMap(Option(_)).mkString
      .toMap

  private val Attribute =
    """(?<name>[^\s/>][^\s/>=]*+)(?:\s*+=\s*+(?:"(?<double>[^"]*+)"?|'(?<single>[^']*+)'?|(?<plain>[^\s>]*+)))?+""".r

  /** The name of that tag in lower case. */
  def nameAt(text: String, at: Int): Option[String] =
    val afterOpening = at + 1
    val name = if text.startsWith("/", afterOpening) then afterOpening + 1 else afterOpening
    val end = text.indexWhere(endsTag, name)
    Option
      .when(end >= 0 && text.charAt(end) == '>')(
        Stretch.lowerCase(text.substring(name, end).takeWhile(!endsName(_)))
      )
      .filter(Names)

  private def endsTag(char: Char): Boolean = char == '<' || char == '>'

  private def endsName(char: Char): Boolean = "\t\n\u000b\f\r /\u0000".indexOf(char) >= 0

  /** Those of `Sanitizer::getRecognizedTagData` but for `meta` and `link`, which count only with
    * the attributes of microdata.
    */
  private val Names: Set[String] =
    """abbr b bdi bdo big blockquote br caption center cite code data dd del dfn div dl dt em font
      |h1 h2 h3 h4 h5 h6 hr i ins kbd li mark ol p pre q rb rp rt rtc ruby s samp small span strike
      |strong sub sup table td th time tr tt u ul var wbr""".stripMargin.split("\\s+").toSet
