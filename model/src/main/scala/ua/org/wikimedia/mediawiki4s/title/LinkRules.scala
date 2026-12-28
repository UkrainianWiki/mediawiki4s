package ua.org.wikimedia.mediawiki4s.title

import java.util.regex.{Pattern, PatternSyntaxException}

import scala.annotation.tailrec
import scala.util.matching.Regex

/** What a wiki decides about the links of its pages. `wiki.site.linkRules` asks a wiki for its own.
  *
  * `trail` is the wiki's pattern, in PHP's form, of the text after a link that belongs to it
  * (`[[city]]s`), and `prefixCharset` the characters before a link that do, as they stand in a
  * pattern between `[` and `]`; empty where nothing does. A pattern of another form than those of
  * MediaWiki's own languages is refused with an `IllegalArgumentException`.
  *
  * `otherWikis` are the wikis that a link may lead to, by their prefixes, `magicLinks` those of
  * `ISBN`, `PMID` and `RFC` that make a link of a number after them. With `noFollow` a link to the
  * web tells search engines not to follow it, but on pages of `noFollowNamespaces` and to addresses
  * of `noFollowDomains`.
  */
final case class LinkRules(
    trail: String,
    prefixCharset: String,
    otherWikis: Map[String, LinkRules.OtherWiki],
    magicLinks: Set[String],
    noFollow: Boolean,
    noFollowNamespaces: Set[Namespace],
    noFollowDomains: Vector[String]
):

  private val afterLink: Option[Pattern] = LinkRules.trailPattern(trail)
  private val beforeLink: Option[Pattern] = LinkRules.prefixPattern(prefixCharset)

  /** How many characters at the start of `text`, which follows a link, belong to the link. */
  def trailOf(text: CharSequence): Int =
    afterLink.map(_.matcher(text)).filter(_.lookingAt()).fold(0)(_.end)

  /** How many characters at the end of `text`, which stands before a link, belong to the link. */
  def prefixOf(text: CharSequence): Int =
    beforeLink.fold(0): one =>
      val found = one.matcher(text)
      @tailrec def from(end: Int): Int =
        if end == 0 then text.length
        else
          val start = end - Character.charCount(Character.codePointBefore(text, end))
          if found.region(start, end).matches() then from(start) else text.length - end
      from(text.length)

object LinkRules:

  /** A wiki that links lead to by a prefix.
    *
    * @param url
    *   the address of its pages, with `$1` for the name of one
    * @param isLocal
    *   whether it is of the same group of wikis, which name the parts of their pages alike
    * @param isThisWiki
    *   whether the prefix leads to this wiki itself
    * @param isLanguage
    *   whether the prefix is a language, so that a link stands among the page's other languages
    */
  final case class OtherWiki(
      url: String,
      isLocal: Boolean,
      isThisWiki: Boolean,
      isLanguage: Boolean
  )

  // The forms of PHP's patterns that are read. Each means the same in Java but for the names of
  // scripts and for `&&`.
  private val Escape = """\\x\{[0-9A-Fa-f]{1,6}\}|\\x[0-9A-Fa-f]{2}|\\p\{\w++\}|\\'"""
  private val InBrackets = s"""(?!\\^)(?:$Escape|[^\\\\\\[\\]])++"""
  private val Alternative =
    s"""(?:$Escape|\\[$InBrackets\\]|'\\(\\?!'\\)|[^\\\\\\[\\](){}|.*+?^$$])++"""

  private val Charset = InBrackets.r

  /** Characters of a set, or any of some words, again and again. */
  private val Repeated =
    s"""(?::\\?)?\\[$InBrackets\\]\\+|\\\\p\\{\\w++\\}\\+|\\(\\?:$Alternative(?:\\|$Alternative)*+\\)\\+""".r

  private val Trail = """(?s)/\^\((.*)\)\(\.\*\)\$/([sDu]+)""".r
  private val Script = """\\p\{(\w{3,})\}""".r

  // After the patterns, which it is read with.
  /** Those of MediaWiki in English as it is installed. */
  val English: LinkRules = LinkRules(
    trail = "/^([a-z]+)(.*)$/sD",
    prefixCharset = "",
    otherWikis = Map.empty,
    magicLinks = Set.empty,
    noFollow = true,
    noFollowNamespaces = Set.empty,
    noFollowDomains = Vector.empty
  )

  private def trailPattern(trail: String): Option[Pattern] = trail match
    case "" | Trail("", _)                                                           => None
    case Trail(repeated, flags) if flags.contains('s') && Repeated.matches(repeated) =>
      // Without `u` PHP reads bytes, which are characters only in ASCII.
      if !flags.contains('u') && !repeated.matches("[ -~&&[^\\\\]]*+") then refuse("linktrail")
      // What follows matches anything, so nothing is ever given back.
      Some(compiled(s"$repeated+", "linktrail"))
    case _ => refuse("linktrail")

  private def prefixPattern(charset: String): Option[Pattern] = charset match
    case ""        => None
    case Charset() => Some(compiled(s"[$charset]", "linkprefixcharset"))
    case _         => refuse("linkprefixcharset")

  private def compiled(pattern: String, name: String): Pattern =
    val scripts =
      Script.replaceAllIn(pattern, one => Regex.quoteReplacement(s"\\p{Is${one.group(1)}}"))
    try Pattern.compile(scripts.replace("&", "\\&"))
    catch case _: PatternSyntaxException => refuse(name)

  private def refuse(name: String): Nothing =
    throw IllegalArgumentException(s"the wiki's $name is not of a form that is read here")
