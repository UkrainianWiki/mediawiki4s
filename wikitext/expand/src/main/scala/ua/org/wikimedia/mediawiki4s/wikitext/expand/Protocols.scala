package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.{Matcher, Pattern}

import scala.annotation.tailrec
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.AnyOf

/** The protocols that an address may begin with on a wiki, as `mailto:` and `https://`. */
private[wikitext] final class Protocols(names: Vector[String]):

  /** A pattern of any of them, in any case. */
  val pattern: String = anyOf(names)

  /** The same but for `//`, by which an address goes on with the protocol of the page. */
  def absolute: String = anyOf(withScheme)

  /** Looks ahead for a character by which one of [[absolute]] or of `others` begins. */
  def startOf(others: String*): String = s"(?i:${AnyOf.startOf(withScheme ++ others)})"

  private def withScheme: Vector[String] = names.filterNot(_ == "//")

  private def anyOf(some: Vector[String]): String =
    s"(?i:${AnyOf(some)})"

  private val any: Regex = pattern.r

  private lazy val atLetter = s"\\b$pattern".r

  /** `text` in which none begins an address until [[Protocols.bare]] (`Parser::armorLinks`). */
  def shielded(text: String): String =
    atLetter.replaceAllIn(text, one => Matcher.quoteReplacement(Protocols.Shield + one.matched))

  /** Whether `text` begins with one. */
  def begins(text: String): Boolean = any.pattern.matcher(text).lookingAt()

  /** Those that end with a `:`, without it. */
  private val withColon: Vector[Regex] =
    names
      .filter(_.endsWith(":"))
      .map(name => s"(?i)\\b(${Pattern.quote(name.dropRight(1))}):".r)

  /** `text` in which no protocol that ends with a `:` begins an address. */
  def removed(text: String): String =
    if text.indexOf(':') < 0 then text
    else
      withColon.foldLeft(text): (escaped, protocol) =>
        protocol.replaceAllIn(
          escaped,
          found => Matcher.quoteReplacement(s"${found.group(1)}&#58;")
        )

  /** `text` with the `:` of each protocol as a code. */
  def withCodes(text: String): String =
    any.replaceAllIn(text, found => Matcher.quoteReplacement(found.matched.replace(":", "&#58;")))

  /** `text` with the words of each link to the web, `[https://example.org words]`, in its place. */
  def withoutLinks(text: String): String =
    val opening = any.pattern.matcher(text)
    val out = StringBuilder()

    // `blank` is the first one after the last address that was looked at, `end` where the link
    // with that blank ends: links that begin before one blank all end at one place.
    @tailrec def from(copied: Int, at: Int, blank: Int, end: Int): Unit =
      val open = text.indexOf('[', at)
      if open < 0 then out ++= text.substring(copied): Unit
      else
        opening.region(open + 1, text.length)
        if !opening.lookingAt() then from(copied, open + 1, blank, end)
        else
          val address = opening.end
          val isSame = address <= blank
          val next = if isSame then blank else indexOr(text, ' ', address)
          val close = if isSame then end else endOfWords(text, next)
          if next == address || close < 0 then from(copied, open + 1, next, close)
          else
            out ++= text.substring(copied, open)
            out ++= text.substring(next + 1, close)
            from(close + 1, close + 1, next, close)

    from(0, 0, -1, -1)
    out.toString

  /** The `]` that ends the words after `blank`, the last one before another `[`; -1 for none. */
  private def endOfWords(text: String, blank: Int): Int =
    if blank >= text.length then -1
    else
      val words = blank + 1
      // At least one character stands before the `]`.
      val close = text.substring(words, indexOr(text, '[', words)).lastIndexOf(']')
      if close > 0 then words + close else -1

  private def indexOr(text: String, char: Char, from: Int): Int =
    val at = text.indexOf(char, from)
    if at < 0 then text.length else at

private[wikitext] object Protocols:

  private val Shield = s"${Marks.Prefix}NOPARSE"

  /** `text` without what [[Protocols.shielded]] put there. */
  def bare(text: String): String = text.replace(Shield, "")
