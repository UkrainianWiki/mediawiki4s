package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.annotation.tailrec
import scala.collection.mutable

import HtmlTokens.*
import Paragraphs.isBlank

/** The tags, the comments and the text of HTML, told to `reader` one after another. The codes of
  * characters stay as they are written. A tag that never ends is left out with all after it.
  */
final private[tidy] class HtmlTokens(html: String, reader: Reader):

  @tailrec def read(from: Int = 0): Unit =
    val at = opening(from)
    if at > from then reader.text(html.substring(from, at))
    if at < html.length then read(token(at))

  /** The next `<` that begins something, or the end. */
  @tailrec private def opening(from: Int): Int =
    val at = html.indexOf('<', from)
    if at < 0 then html.length
    else if isLetter(at + 1) || "/!?".indexOf(character(at + 1)) >= 0 then at
    else opening(at + 1)

  private def character(at: Int): Char = if at < html.length then html.charAt(at) else ' '

  private def isLetter(at: Int) =
    val lower = character(at) | ('a' ^ 'A')
    lower >= 'a' && lower <= 'z'

  /** Tells what begins at `at`, and gives where it ends. */
  private def token(at: Int): Int =
    val isEnd = character(at + 1) == '/'
    val name = at + (if isEnd then "</" else "<").length
    if isLetter(name) then tag(name, isEnd)
    else if html.startsWith("<!--", at) then comment(at + "<!--".length)
    else if isEnd && name == html.length then
      reader.text("</")
      name
    else
      val end = html.indexOf('>', at)
      val last = if end < 0 then html.length else end
      if last > name || !isEnd then
        reader.comment(
          html.substring(at + (if character(at + 1) == '?' then "<" else "<!").length, last)
        )
      (last + 1).min(html.length)

  private def comment(from: Int): Int =
    if html.startsWith(">", from) || html.startsWith("->", from) then
      reader.comment("")
      html.indexOf('>', from) + 1
    else
      commentEnd(from) match
        case Some((at, end)) =>
          reader.comment(html.substring(from, at))
          at + end.length
        case None =>
          val left = Vector("--!", "--", "-").find(html.endsWith).fold(0)(_.length)
          reader.comment(html.substring(from, (html.length - left).max(from)))
          html.length

  /** Where the first end of a comment stands, and which it is. It looks for both at once: a search
    * for each would go to the end of the page at every comment when the page has only the other.
    */
  @tailrec private def commentEnd(from: Int): Option[(Int, String)] =
    val at = html.indexOf("--", from)
    if at < 0 then None
    else
      CommentEnds.find(html.startsWith(_, at)) match
        case Some(end) => Some((at, end))
        case None      => commentEnd(at + 1)

  private def tag(from: Int, isEnd: Boolean): Int =
    val end = until(from, one => isBlankInTag(one) || one == '/' || one == '>')
    val name = lower(html.substring(from, end))
    val attributes = mutable.LinkedHashMap.empty[String, String]
    val closing = readAttributes(end, attributes)
    if closing >= html.length then html.length
    else
      val after = html.indexOf('>', closing) + 1
      lazy val values = attributes.iterator.map(Attribute(_, _)).toVector
      if isEnd then
        reader.end(name)
        after
      else if name == "style" then style(values, after)
      else
        if html.startsWith("/>", closing) then reader.startClosed(name, values)
        else reader.start(name, values)
        after

  /** The text of a `<style>` is no HTML, up to its end tag. */
  private def style(attributes: Vector[Attribute], from: Int): Int =
    val end = Iterator
      .iterate(html.indexOf("</", from))(at => html.indexOf("</", at + 1))
      .takeWhile(_ >= 0)
      .find: at =>
        val after = at + "</style".length
        html.regionMatches(true, at, "</style", 0, "</style".length) && after < html.length &&
        (isBlankInTag(html.charAt(after)) || "/>".indexOf(html.charAt(after)) >= 0)
      .getOrElse(html.length)
    reader.style(attributes, html.substring(from, end))
    if end == html.length then end
    else
      val closing = readAttributes(end + "</style".length, mutable.LinkedHashMap.empty)
      if closing >= html.length then html.length else html.indexOf('>', closing) + 1

  /** Reads a tag's attributes, the first of a name, and gives where its `>` or `/>` stands. */
  @tailrec private def readAttributes(
      from: Int,
      found: mutable.LinkedHashMap[String, String]
  ): Int =
    val at = until(from, !isBlankInTag(_))
    if at >= html.length || html.charAt(at) == '>' || html.startsWith("/>", at) then at
    else if html.charAt(at) == '/' then readAttributes(at + 1, found)
    else
      val end =
        until(at + 1, one => isBlankInTag(one) || one == '=' || one == '/' || one == '>')
      val equals = until(end, !isBlankInTag(_))
      val (value, after) =
        if character(equals) == '=' then this.value(until(equals + 1, !isBlankInTag(_)))
        else ("", equals)
      found.getOrElseUpdate(lower(html.substring(at, end)), value): Unit
      readAttributes(after, found)

  private def value(at: Int): (String, Int) =
    val quote = character(at)
    if quote == '"' || quote == '\'' then
      val end = until(at + 1, _ == quote)
      (html.substring(at + 1, end), (end + 1).min(html.length))
    else
      val end = until(at, one => isBlankInTag(one) || one == '>')
      (html.substring(at, end), end)

  @tailrec private def until(at: Int, isEnd: Char => Boolean): Int =
    if at < html.length && !isEnd(html.charAt(at)) then until(at + 1, isEnd)
    else at.min(html.length)

private[tidy] object HtmlTokens:

  /** What the parts of the HTML are told to. */
  trait Reader:
    def text(text: String): Unit
    def comment(text: String): Unit
    def start(name: String, attributes: Vector[Attribute]): Unit
    def end(name: String): Unit

    /** A tag `<…/>`, which HTML 5 reads as any other. */
    def startClosed(name: String, attributes: Vector[Attribute]): Unit = start(name, attributes)

    def style(attributes: Vector[Attribute], text: String): Unit

  private val CommentEnds = Vector("-->", "--!>")

  private def isBlankInTag(character: Char) = character != '\r' && isBlank(character)

  /** The letters of ASCII alone, as names of tags are compared. */
  private def lower(name: String): String =
    if name.exists(one => one >= 'A' && one <= 'Z') then
      name.map(one => if one >= 'A' && one <= 'Z' then (one | ('a' ^ 'A')).toChar else one)
    else name
