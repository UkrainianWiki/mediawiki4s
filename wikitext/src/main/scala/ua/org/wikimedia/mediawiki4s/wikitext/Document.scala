package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import Document.*

/** A page as [[Wikitext.parse]] read it: its `source`, the `nodes` it is made of, one after
  * another, and the `syntax` it was read by. Two documents are equal only when they are the same
  * one.
  */
final class Document private[wikitext] (
    val source: String,
    val nodes: Vector[Node],
    val syntax: WikiSyntax
):

  /** Every node at any depth, in the order of the text, a parent before its children. The nodes are
    * found as they are asked for, and no depth of nesting takes stack.
    */
  def all: Iterator[Node] = Iterator.unfold(List(nodes.iterator))(nextNode)

  /** Every link at any depth, in the order of the text, a file before the links in its caption. */
  def links: Vector[Node.Link] = all.collect { case link: Node.Link => link }.toVector

  /** The source that `span` covers. */
  def text(span: Span): String = span.in(source)

object Document:

  /** The next node, and what is left to walk: the siblings still to come at each depth, the deepest
    * first.
    */
  @tailrec
  private def nextNode(left: List[Iterator[Node]]): Option[(Node, List[Iterator[Node]])] =
    left match
      case Nil                               => None
      case siblings :: _ if siblings.hasNext =>
        val node = siblings.next()
        Some((node, inside(node) :: left))
      case _ :: outer => nextNode(outer)

  /** The nodes that `node` holds, in the order of the text. */
  private def inside(node: Node): Iterator[Node] = node match
    case Node.Template(_, name, arguments)            => ofCall(name, arguments)
    case Node.Parameter(_, name, defaults)            => ofCall(name, defaults)
    case Node.Extension(_, _, _, children)            => children.iterator
    case Node.Heading(_, _, children)                 => children.iterator
    case Node.Link(_, target, parts)                  => (target +: parts).iterator.flatMap(_.nodes)
    case _: (Node.Text | Node.Comment | Node.Ignored) => Iterator.empty

  private def ofCall(name: Part, arguments: Vector[Argument]): Iterator[Node] =
    name.nodes.iterator ++ arguments.iterator.flatMap(argument =>
      argument.name.iterator.flatMap(_.nodes) ++ argument.value.nodes
    )
