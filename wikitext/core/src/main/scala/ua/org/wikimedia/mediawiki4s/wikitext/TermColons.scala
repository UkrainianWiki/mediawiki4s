package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.regex.Pattern

import scala.annotation.tailrec

/** Finds the `:` of `; term : text` in the lines of a page. MediaWiki looks for it once tags, bold
  * marks and links to the web are HTML, and in none of these does one count.
  */
private[wikitext] final class TermColons(protocols: Vector[String]):

  import TermColons.*

  /** An address by itself, with the marks at its end that are none of it. */
  private val freeAddress =
    (s"(?<![\\p{L}\\p{N}_])${anyOf(protocols.filterNot(_.startsWith("/")))}" +
      s"(?:(?!'')[^$NeverInAddress])++").r

  /** What stands before the label of a link in brackets. */
  private val bracketBefore = Pattern.compile(s"\\[${anyOf(protocols)}[^$NeverInAddress]")

  /** Where the first `most` of them stand in `line`, in which links are no text any more. `tagAt`
    * tells the tag of HTML that begins at a `<` of it.
    */
  def in(line: String, most: Int, tagAt: Int => Option[SourceLines.Tag]): Vector[Int] =
    if line.indexOf(':') < 0 then Vector.empty
    else
      val masked = withoutAddresses(line)
      // The HTML has as many `:` as `masked`, so the number of each tells its place.
      val html = Quotes.html(withTags(masked, tagAt))
      val found = Iterator
        .iterate(DefinitionColon.in(html, 0))(last => DefinitionColon.in(html, last + 1))
        .takeWhile(_ >= 0)
        .take(most)
        .toVector
      val numbers = found
        .scanLeft((0, 0)):
          case ((from, number), at) =>
            (at + 1, number + html.substring(from, at + 1).count(_ == ':'))
        .drop(1)
        .map((_, number) => number)
      if numbers.isEmpty then Vector.empty
      else
        val places =
          masked.indices.iterator.filter(masked.charAt(_) == ':').take(numbers.last).toVector
        numbers.map(number => places(number - 1))

  /** `line` with a [[Hidden]] for each `:` in a link to the web. */
  private def withoutAddresses(line: String): String =
    val chars = line.toCharArray
    def hide(from: Int, until: Int): Unit =
      (from until until).foreach(at => if chars(at) == ':' then chars(at) = Hidden)
    val opening = bracketBefore.matcher(line)

    @tailrec def brackets(at: Int): Unit =
      if opening.find(at) then
        val close = line.indexOf(']', opening.end)
        if close >= 0 then
          hide(opening.start, close)
          brackets(close)
    brackets(0)
    freeAddress
      .findAllMatchIn(String(chars))
      .foreach: found =>
        val marks = if found.matched.contains('(') then NeverAtEnd else s"$NeverAtEnd)"
        val behind = found.matched.reverseIterator.takeWhile(marks.contains(_)).size
        hide(found.start, found.end - behind)
    String(chars)

private object TermColons:

  /** Stands for a `:` that does not count, and for a `<` that begins no tag. */
  private val Hidden = Siblings.Marker

  /** `\x7F` begins MediaWiki's marks and is ours for a link or an extension's tag. */
  private val NeverInAddress = "\\]\\[<>\"\\x00-\\x20\\x7F\\p{Zs}\\x{FFFD}"

  /** The marks that end a sentence and not an address, as a `)` does when the address has no `(`
    * (`Parser::makeFreeExternalLink`).
    */
  private val NeverAtEnd = ",;.:!?"

  /** Any of `texts` in any case, or what is never there for none. */
  private def anyOf(texts: Vector[String]): String =
    if texts.isEmpty then "(?!)" else texts.map(Pattern.quote).mkString("(?i:", "|", ")")

  /** `line` with the tags as MediaWiki writes them, but for their attributes. */
  private def withTags(line: String, tagAt: Int => Option[SourceLines.Tag]): String =
    val out = StringBuilder()
    @tailrec def from(at: Int): Unit =
      val open = line.indexOf('<', at)
      out ++= line.substring(at, if open < 0 then line.length else open)
      if open >= 0 then
        tagAt(open) match
          case Some(tag) =>
            out ++= (if tag.isEnd then s"</${tag.name}>" else s"<${tag.name}>")
            from(open + tag.end - tag.start + 1)
          case None =>
            out += Hidden
            from(open + 1)
    from(0)
    out.result()
