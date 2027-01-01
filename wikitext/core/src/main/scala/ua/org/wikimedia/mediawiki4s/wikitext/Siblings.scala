package ua.org.wikimedia.mediawiki4s.wikitext

import NodeRow.lastUpTo
import Siblings.*

/** Nodes that stand one after another in `source`, with their text as MediaWiki has it when it
  * looks for links. By then comments and ignored marks are gone, a call has become the text it
  * gives, and an extension's tag a mark that no page's name can hold. A node of which `isBar` is
  * true is the `|` that it gives.
  */
private[wikitext] final class Siblings(
    source: String,
    val nodes: Vector[Node],
    isBar: Node => Boolean
):

  def this(source: String, nodes: Vector[Node]) = this(source, nodes, _ => false)

  private val visible = nodes.filterNot(isGone)
  private val visibleTexts = visible.map(node => if isBar(node) then "|" else textOf(source, node))

  /** What MediaWiki sees. */
  val text: String = visibleTexts.mkString

  private val row = NodeRow(nodes)

  /** Where each visible node begins in [[text]]. */
  private val visibleStarts = visibleTexts.scanLeft(0)(_ + _.length).toArray

  /** The node that the character of [[text]] at `at` stands for or belongs to. */
  def nodeAt(at: Int): Node = visible(lastUpTo(visibleStarts, at))

  /** Where in the source the character of [[text]] at `at` stands. */
  def place(at: Int): Int =
    val n = lastUpTo(visibleStarts, at)
    visible(n).span.start + at - visibleStarts(n)

  /** What stands between two characters of [[text]], such as the marks around a link's part. */
  def between(before: Int, after: Int): Span = Span(place(before) + 1, place(after))

  /** Where in the source what stands behind the character of [[text]] at `at` begins. */
  def after(at: Int): Int = nodeAt(at) match
    case _: Node.Text => place(at) + 1
    case node         => node.span.end

  /** The nodes in `span`; a text that reaches out of it is cut. */
  def in(span: Span): Vector[Node] = row.in(span)

private[wikitext] object Siblings:

  /** Stands for the text that a call gives, which only the wiki knows. */
  val Unknown: Char = '\ufffc'

  /** Stands for what no page's name can hold. MediaWiki's own marks begin with this character. */
  val Marker: Char = '\u007f'

  /** Whether `char` may stand for a node that is no text. */
  def standsForOther(char: Char): Boolean = char == Unknown || char == Marker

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
