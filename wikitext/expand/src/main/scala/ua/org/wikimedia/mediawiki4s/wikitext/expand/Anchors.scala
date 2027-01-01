package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.{Escapes, LinkTarget, Quotes}

/** The parts of a page as an address names them, on a wiki whose `$wgFragmentMode` begins with
  * `html5`, as MediaWiki's own setting and Wikimedia's do.
  */
private[wikitext] object Anchors:

  /** `section` as it stands after the `#` of an address (`Sanitizer::escapeIdForLink`). */
  def id(section: String): String = Percent.replaceAllIn(attribute(section), "%25$1")

  /** `id` as an attribute `id` has it (`Sanitizer::escapeIdForAttribute`). */
  def attribute(id: String): String =
    Blank.replaceAllIn(shortened(id), "_")

  private def shortened(id: String): String =
    id.substring(0, id.offsetByCodePoints(0, id.codePointCount(0, id.length).min(Longest)))

  /** `id` as an attribute had it before HTML 5, with a code for each byte that is no Latin letter
    * (`$wgFragmentMode`'s `legacy`).
    */
  def legacyAttribute(id: String): String =
    Urls.percent(shortened(id).replace(' ', '_'), "-_.:").replace('%', '.')

  /** The part of a page that `heading`, a text without codes, names (`Parser::normalizeSectionName`
    * after `Sanitizer::normalizeSectionNameWhitespace`).
    */
  def section(heading: String): String =
    val single = Php.trimmed(Blanks.replaceAllIn(heading, " "))
    if single.contains(Escapes.Unreadable) then single
    else Spaces.replaceAllIn(LinkTarget.withoutDirection(single), " ").stripSuffix(" ")

  private val Longest = 1024
  private val Blank = "[\t\n\f\r ]".r
  private val Percent = "%([a-fA-F0-9]{2})".r

  /** `{{anchorencode:}}`: the place in a page of a heading that is written as `text`. */
  private[expand] def inAttribute(text: String, run: Run): String =
    val stripped = Blanks.replaceAllIn(withoutMarkup(Marks.removed(text), run.protocols), " ")
    val attribute = InAttribute.in(Escaping.htmlWithApostrophe(id(read(Php.trimmed(stripped)))))
    run.protocols.withCodes(attribute)

  private val Blanks = "[ _]++".r

  /** `text` with its references to characters read, as the part of a title after its `#`. */
  private def read(text: String): String =
    val decoded = Escapes.referencesDecoded(text)
    if decoded.contains(Escapes.Unreadable) then decoded
    else Spaces.replaceAllIn(LinkTarget.decoded(text), " ").stripSuffix(" ")

  /** What a title reads as a blank. */
  private val Spaces =
    "[ _\u00a0\u1680\u180e\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]++".r

  private val InAttribute = Escaping.Replacements(
    "{" -> "&#123;",
    "}" -> "&#125;",
    "[" -> "&#91;",
    "]" -> "&#93;",
    "ISBN" -> "&#73;SBN",
    "RFC" -> "&#82;FC",
    "PMID" -> "&#80;MID",
    "|" -> "&#124;",
    "\uff3f" -> "&#xFF3F;"
  )

  /** `text` without its links, its bold and italic, and its tags (`Parser::stripSectionName`). */
  def withoutMarkup(text: String, protocols: Protocols): String =
    val withoutLinks = Link.replaceAllIn(Piped.replaceAllIn(text, "$2"), "$1")
    withoutTags(Quotes.html(protocols.withoutLinks(withoutLinks)))

  private val Piped = """\[\[:?([^\[|]+)\|([^\[]+)\]\]""".r
  private val Link = """\[\[:?([^\[]+)\|?\]\]""".r

  /** `text` without what stands from each `<` to the next `>`. */
  private def withoutTags(text: String): String =
    val out = StringBuilder()
    @tailrec def from(at: Int): Unit =
      val open = text.indexOf('<', at)
      val close = if open < 0 then -1 else text.indexOf('>', open)
      if close < 0 then out ++= text.substring(at): Unit
      else
        out ++= text.substring(at, open)
        from(close + 1)
    from(0)
    out.toString
