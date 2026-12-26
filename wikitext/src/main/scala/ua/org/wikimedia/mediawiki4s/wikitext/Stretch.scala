package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import Stretch.*

/** The part `within` of a page's `source`, as the reader looks at it: what lies outside is never
  * seen.
  */
private[wikitext] final class Stretch(source: String, within: Span):

  val start: Int = within.start
  val end: Int = within.end

  def apply(at: Int): Char = source.charAt(at)

  def has(char: Char, at: Int): Boolean = at >= start && at < end && source.charAt(at) == char

  def has(text: String, at: Int): Boolean =
    at + text.length <= end && source.startsWith(text, at)

  /** How many times `char` stands from `from` on. */
  def run(char: Char, from: Int): Int = after(_ == char, from, end) - from

  /** The same, but counted no further than `most`. */
  def run(char: Char, from: Int, most: Int): Int =
    after(_ == char, from, math.min(end, from + most)) - from

  /** How many times `char` stands just before `until`. */
  def runBefore(char: Char, until: Int): Int = until - before(_ == char, until)

  /** The end of the spaces and tabs that begin at `from`. */
  def afterBlanks(from: Int): Int = after(isBlank, from, end)

  /** The start of the spaces and tabs that end at `until`. */
  def beforeBlanks(until: Int): Int = before(isBlank, until)

  def find(char: Char, from: Int): Option[Int] = found(source.indexOf(char, from, end))

  def find(text: String, from: Int): Option[Int] = found(source.indexOf(text, from, end))

  /** The end of a tag's name that begins at `from`: a white space, a `>` or a `/>` has to follow
    * it.
    */
  @tailrec
  def tagNameEnd(from: Int): Option[Int] =
    if from >= end || has('<', from) then None
    else if isSpace(source.charAt(from)) || has('>', from) || has("/>", from) then Some(from)
    else tagNameEnd(from + 1)

  /** The first closing tag of `tag`, a name in lower case, from `from` on. */
  @tailrec
  def closingTag(tag: String, from: Int): Option[Span] =
    find(ClosingTag, from) match
      case None     => None
      case Some(at) =>
        val name = at + ClosingTag.length
        closingTagEnd(tag, name) match
          case Some(end) => Some(Span(at, end))
          case None      => closingTag(tag, name)

  /** The end of a closing tag whose name begins at `from`, if it is `tag`'s. */
  private def closingTagEnd(tag: String, from: Int): Option[Int] =
    Option
      .when(isNamed(tag, from))(after(isSpace, from + tag.length, end))
      .filter(has('>', _))
      .map(_ + 1)

  private def isNamed(tag: String, at: Int): Boolean =
    at + tag.length <= end &&
      tag.indices.forall(n => lowerCase(source.charAt(at + n)) == tag.charAt(n))

  private def found(at: Int): Option[Int] = Option.when(at >= 0)(at)

  @tailrec
  private def after(accepts: Char => Boolean, from: Int, until: Int): Int =
    if from < until && accepts(source.charAt(from)) then after(accepts, from + 1, until) else from

  @tailrec
  private def before(accepts: Char => Boolean, until: Int): Int =
    if until > start && accepts(source.charAt(until - 1)) then before(accepts, until - 1)
    else until

private[wikitext] object Stretch:

  private val ClosingTag = "</"

  /** A tag's name in lower case. Only `A` to `Z` have another case for MediaWiki, whatever the
    * language of the machine.
    */
  def lowerCase(name: String): String = name.map(lowerCase)

  private def lowerCase(char: Char): Char =
    if char >= 'A' && char <= 'Z' then (char - 'A' + 'a').toChar else char

  private def isBlank(char: Char): Boolean = char == ' ' || char == '\t'

  /** White space inside a tag: that of ASCII, so no no-break space. */
  private def isSpace(char: Char): Boolean = char == ' ' || (char >= '\t' && char <= '\r')
