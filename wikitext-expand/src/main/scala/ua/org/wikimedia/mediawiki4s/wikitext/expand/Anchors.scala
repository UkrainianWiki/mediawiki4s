package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.wikitext.{Escapes, LinkTarget}

/** The parts of a page as an address names them, on a wiki whose `$wgFragmentMode` begins with
  * `html5`, as MediaWiki's own setting and Wikimedia's do.
  */
private[expand] object Anchors:

  /** `section` as it stands after the `#` of an address (`Sanitizer::escapeIdForLink`). */
  def id(section: String): String =
    val most = section.offsetByCodePoints(0, section.codePointCount(0, section.length).min(Longest))
    Percent.replaceAllIn(Blank.replaceAllIn(section.substring(0, most), "_"), "%25$1")

  private val Longest = 1024
  private val Blank = "[\t\n\f\r ]".r
  private val Percent = "%([a-fA-F0-9]{2})".r

  /** `{{anchorencode:}}`: the place in a page of a heading that is written as `text`. */
  def inAttribute(text: String, run: Run): String =
    val protocols = run.site.syntax.words.protocols
    val stripped = Blanks.replaceAllIn(plain(Marks.removed(text), protocols), " ")
    val attribute = InAttribute.in(Escaping.htmlWithApostrophe(id(read(Php.trimmed(stripped)))))
    anyOf(protocols).r.replaceAllIn(attribute, _.matched.replace(":", "&#58;"))

  private def anyOf(protocols: Vector[String]): String =
    s"(?i:${protocols.map(Pattern.quote).mkString("|")})"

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
  private def plain(text: String, protocols: Vector[String]): String =
    val withoutLinks = Link.replaceAllIn(Piped.replaceAllIn(text, "$2"), "$1")
    val outside =
      s"\\[${anyOf(protocols)}([^ ]+?) ([^\\[]+)\\]".r
    Tag.replaceAllIn(Quotes.asTags(outside.replaceAllIn(withoutLinks, "$2")), "")

  private val Piped = """\[\[:?([^\[|]+)\|([^\[]+)\]\]""".r
  private val Link = """\[\[:?([^\[]+)\|?\]\]""".r
  private val Tag = "(?s)<.*?>".r
