package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Arrays

import NodeRow.lastUpTo

/** Nodes that stand one after another in a source, found by their places. */
private[wikitext] final class NodeRow(nodes: Vector[Node]):

  private val starts = nodes.map(_.span.start).toArray

  /** The nodes in `span`; a text that reaches out of it is cut. */
  def in(span: Span): Vector[Node] =
    if span.start == span.end then Vector.empty
    else
      nodes
        .slice(math.max(lastUpTo(starts, span.start), 0), lastUpTo(starts, span.end - 1) + 1)
        .map:
          case Node.Text(whole) =>
            Node.Text(Span(math.max(whole.start, span.start), math.min(whole.end, span.end)))
          case node => node

private[wikitext] object NodeRow:

  /** The index of the last of `starts`, which grow, that is not after `at`; -1 for none. */
  def lastUpTo(starts: Array[Int], at: Int): Int =
    val found = Arrays.binarySearch(starts, at)
    val after = if found >= 0 then found + 1 else ~found
    after - 1
