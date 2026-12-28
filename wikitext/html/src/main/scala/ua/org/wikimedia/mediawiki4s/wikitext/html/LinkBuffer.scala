package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.LinkRules
import ua.org.wikimedia.mediawiki4s.wikitext.Blanks

/** The text before a link, whose end may belong to the link. What was looked at once is not looked
  * at again, so that many links after one long text stay fast.
  */
final private[html] class LinkBuffer(start: String, rules: LinkRules):

  private val out = StringBuilder(start)

  // scalafix:off DisableSyntax.var
  /** The characters from `prefixFrom` to `prefixTo` are those that a link after them takes. */
  private var prefixFrom = 0
  private var prefixTo = 0

  /** The blanks that end here have no line break among them. */
  private var withoutBreak = 0
  // scalafix:on DisableSyntax.var

  def +=(text: String): Unit = out ++= text: Unit

  /** Takes off the characters that belong to a link after them. */
  def takePrefix(): String =
    findPrefix()
    val prefix = out.substring(prefixFrom)
    cutTo(prefixFrom)
    prefix

  private def findPrefix(): Unit =
    val added = out.length - prefixTo
    val length = rules.prefixOf(out.subSequence(prefixTo, out.length))
    if length < added then prefixFrom = out.length - length
    prefixTo = out.length

  /** Takes off the blanks at the end from the first line break among them on. */
  def dropLines(): Unit =
    @tailrec def first(at: Int, found: Int): Int =
      if at == withoutBreak || !Blanks.isBlank(out(at - 1)) then found
      else first(at - 1, if out(at - 1) == '\n' then at - 1 else found)
    val break = first(out.length, -1)
    if break >= 0 then cutTo(break)
    withoutBreak = out.length

  private def cutTo(length: Int): Unit =
    out.setLength(length)
    prefixTo = prefixTo.min(length)
    prefixFrom = prefixFrom.min(length)
    withoutBreak = withoutBreak.min(length)

  def result: String = out.toString
