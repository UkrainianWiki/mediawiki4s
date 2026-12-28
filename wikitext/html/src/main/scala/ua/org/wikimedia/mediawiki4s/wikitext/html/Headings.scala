package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{Matcher, Pattern}

import ua.org.wikimedia.mediawiki4s.wikitext.Blanks

/** Reads the headings of a page, `== a ==`, as the tags that [[Mark]] tells from those that the
  * page writes itself (`Parser::handleHeadings`).
  */
private[html] object Headings:

  /** The attribute of a heading that was wikitext. */
  val Mark: String = "data-mw-wikitext"

  private val Deepest = 6

  /** By the number of `=`, the most first. Empty lines after a heading go with it. */
  private val Lines = Vector
    .range(1, Deepest + 1)
    .reverse
    .map(level => level -> Pattern.compile(s"(?dm)^={$level}(.+)={$level}\\s*$$"))

  def read(text: String): String = read(text, Blanks.trimmed)

  /** The headings of a page, each with the blank before its text. In MediaWiki the number of the
    * heading stands before that, and [[HeadingAnchors]] takes both away, but for a heading inside
    * another that was not closed.
    */
  def ofPage(text: String): String = read(text, _.reverse.dropWhile(Blanks.isBlank).reverse)

  private def read(text: String, trimmed: String => String): String =
    if text.indexOf('=') < 0 then text
    else
      Lines.foldLeft(text):
        case (read, (level, line)) if hasLine(read, "=" * level) =>
          line
            .matcher(read)
            .replaceAll: found =>
              Matcher.quoteReplacement(
                s"<h$level $Mark>${trimmed(found.group(1))}</h$level>"
              )
        case (read, _) => read

  private def hasLine(text: String, opening: String): Boolean =
    text.startsWith(opening) || text.contains(s"\n$opening")
