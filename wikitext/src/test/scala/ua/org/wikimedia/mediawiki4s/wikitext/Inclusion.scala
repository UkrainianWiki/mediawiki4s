package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Locale

import scala.annotation.tailrec
import scala.util.matching.Regex

/** A page's source as MediaWiki reads it when the page is transcluded (`Preprocessor_Hash` of 1.47
  * with `DOM_FOR_INCLUSION`): each part that is left out stands as one `<noinclude>`, a mark that
  * the parser drops, so what is around it does not join.
  */
final class Inclusion(source: String, syntax: WikiSyntax):

  import Inclusion.*

  private val onlyMarked = source.contains(OnlyStart) && source.contains(OnlyEnd)

  /** The parts of the source that are left out, in order. */
  val leftOut: Vector[Span] = read(0, onlyMarked, Vector.empty)

  /** What is left, with the marks. */
  val text: String =
    val starts = 0 +: leftOut.map(_.end)
    val ends = leftOut.map(_.start) :+ source.length
    starts.zip(ends).map((from, until) => source.substring(from, until)).mkString(Mark)

  /** Where the character of [[text]] at `at` stands in the source. */
  def place(at: Int): Int =
    leftOut.foldLeft(at): (place, span) =>
      if place < span.start + Mark.length && place > span.start then span.start
      else if place > span.start then place - Mark.length + span.end - span.start
      else place

  @tailrec
  private def read(at: Int, skips: Boolean, done: Vector[Span]): Vector[Span] =
    if skips then
      source.indexOf(OnlyStart, at) match
        case -1    => done :+ Span(at, source.length)
        case start =>
          val end = start + OnlyStart.length
          read(end, skips = false, done :+ Span(at, end))
    else
      source.indexOf('<', at) match
        case -1                                                       => done
        case start if onlyMarked && source.startsWith(OnlyEnd, start) =>
          read(start, skips = true, done)
        case start =>
          val found = element(start)
          read(found.end, skips = false, if found.isLeftOut then done :+ found.span else done)

  private def element(start: Int): Element =
    if source.startsWith("<!--", start) then
      val end = source.indexOf("-->", start + 4)
      Element(start, if end < 0 then source.length else end + 3, isLeftOut = false)
    else
      TagName
        .findPrefixMatchOf(source.substring(start))
        .map(_.group(1))
        .filter(name => isRead(name.toLowerCase(Locale.ROOT)))
        .flatMap: name =>
          Option(source.indexOf('>', start + 1 + name.length))
            .filter(_ >= 0)
            .map(tag(start, name, _))
        .getOrElse(Element(start, start + 1, isLeftOut = false))

  private def isRead(name: String): Boolean =
    syntax.words.extensionTags(name) || IncludeOnly(name) || name == NoInclude

  private def tag(start: Int, name: String, tagEnd: Int): Element =
    val lower = name.toLowerCase(Locale.ROOT)
    val leftOut = lower == NoInclude
    val closing = s"(?i)</${Regex.quote(name)}\\s*>".r
    if IncludeOnly(lower) then Element(start, tagEnd + 1, isLeftOut = true)
    else if source.charAt(tagEnd - 1) == '/' then Element(start, tagEnd + 1, leftOut)
    else
      closing.findFirstMatchIn(source.substring(tagEnd + 1)) match
        case Some(found)               => Element(start, tagEnd + 1 + found.end, leftOut)
        case None if name == NoInclude => Element(start, source.length, isLeftOut = true)
        case None                      => Element(start, tagEnd + 1, isLeftOut = false)

object Inclusion:

  private val Mark = "<noinclude>"
  private val OnlyStart = "<onlyinclude>"
  private val OnlyEnd = "</onlyinclude>"
  private val NoInclude = "noinclude"
  private val IncludeOnly = Set("includeonly", "/includeonly")
  private val TagName = """<([^\s<>]+?)(?=\s|/?>)""".r

  private final case class Element(start: Int, end: Int, isLeftOut: Boolean):
    def span: Span = Span(start, end)
