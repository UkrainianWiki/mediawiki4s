package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Arrays

import Siblings.*

/** Nodes that stand one after another in `source`, with their text as MediaWiki has it when it
  * looks for links. By then comments and ignored marks are gone, a call has become the text it
  * gives, and an extension's tag a mark that no page's name can hold.
  */
private[wikitext] final class Siblings(source: String, val nodes: Vector[Node]):

  private val visible = nodes.filterNot(isGone)
  private val visibleTexts = visible.map(textOf(source, _))

  /** What MediaWiki sees. */
  val text: String = visibleTexts.mkString

  /** Where each node begins in the source, and where each visible one begins in [[text]]. */
  private val starts = nodes.map(_.span.start).toArray
  private val visibleStarts = visibleTexts.scanLeft(0)(_ + _.length).toArray

  /** The node that the character of [[text]] at `at` stands for or belongs to. */
  def nodeAt(at: Int): Node = visible(lastUpTo(visibleStarts, at))

  /** Where in the source the character of [[text]] at `at` stands. */
  def place(at: Int): Int =
    val n = lastUpTo(visibleStarts, at)
    visible(n).span.start + at - visibleStarts(n)

  /** What stands between two characters of [[text]], such as the marks around a link's part. */
  def between(before: Int, after: Int): Span = Span(place(before) + 1, place(after))

  /** The nodes in `span`; a text that reaches out of it is cut. */
  def in(span: Span): Vector[Node] =
    if span.start == span.end then Vector.empty
    else
      nodes
        .slice(lastUpTo(starts, span.start), lastUpTo(starts, span.end - 1) + 1)
        .map:
          case Node.Text(whole) =>
            Node.Text(Span(math.max(whole.start, span.start), math.min(whole.end, span.end)))
          case node => node

private[wikitext] object Siblings:

  /** Stands for the text that a call gives, which only the wiki knows. */
  val Unknown: Char = '\ufffc'

  /** Stands for what no page's name can hold. MediaWiki's own marks begin with this character. */
  private val Marker = '\u007f'

  /** `written`, a text of the source, as MediaWiki reads it: it takes a [[Marker]] of the page for
    * a `?`.
    */
  def readFrom(written: String): String = written.replace(Marker, '?')

  private def isGone(node: Node): Boolean = node match
    case _: (Node.Comment | Node.Ignored) => true
    case _                                => false

  private def textOf(source: String, node: Node): String = node match
    case Node.Text(span)                     => readFrom(span.in(source))
    case _: (Node.Template | Node.Parameter) => Unknown.toString
    case _                                   => Marker.toString

  /** The index of the last of `starts`, which grow, that is not after `at`; -1 for none. */
  def lastUpTo(starts: Array[Int], at: Int): Int =
    val found = Arrays.binarySearch(starts, at)
    val after = if found >= 0 then found + 1 else ~found
    after - 1
