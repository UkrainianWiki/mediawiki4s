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
  def all: Iterator[Node] = walk(nodes, inside)

  /** Every call of `{{…}}` at any depth, in the order of the text: of templates, of parser
    * functions and variables, and those whose name no page can have.
    */
  def templates: Vector[TemplateCall] =
    all.collect { case node: Node.Template => TemplateCall(this, node) }.toVector

  /** The calls of the template `name` at any depth, in the order of the text. Names are compared as
    * the wiki compares them: with the namespace's name or without it, `_` as a space, the first
    * letter by the namespace's rule. None for a `name` that is no page of this wiki.
    */
  def templates(name: String): Vector[TemplateCall] =
    TemplateNames
      .title(name, syntax)
      .fold(Vector.empty[TemplateCall])(asked => templates.filter(_.title.contains(asked)))

  /** Every link at any depth, in the order of the text, a file before the links in its caption. */
  def links: Vector[Node.Link] = all.collect { case link: Node.Link => link }.toVector

  /** The source that `span` covers. */
  def text(span: Span): String = span.in(source)

  /** The source with `edits` made and nothing else changed. They have to be of this document's own
    * calls, and may come in any order.
    *
    * Edits that overlap are refused with an `IllegalArgumentException`: two of one parameter, one
    * of a call that stands in the name or the value of a parameter which another sets, and two of
    * parameters without a name when one of them has to write the number of the other. Several
    * parameters may be added to one call: they come in the order of the edits, and one name twice
    * is refused.
    */
  def edited(edits: Iterable[Edit]): String = Edit.applied(this, edits)

  /** What changes of this page have to heed. */
  private[wikitext] lazy val surroundings: Surroundings = Surroundings(this)

  /** The source of `part` without what MediaWiki removes from a text: comments, and what a page
    * that is viewed does not take as text. An extension's tag keeps all that is in it.
    */
  private[wikitext] def kept(part: Part): String =
    val removed = walk(part.nodes, insideKept).flatMap(removedBy).toVector.sortBy(_.start)
    val whole = part.span
    val starts = whole.start +: removed.map(_.end)
    val ends = removed.map(_.start) :+ whole.end
    val out = StringBuilder()
    starts.zip(ends).foreach((from, until) => out.underlying.append(source, from, until))
    out.result()

  private def removedBy(node: Node): Iterator[Span] = node match
    case Node.Comment(span) => Iterator.single(span)
    case Node.Ignored(span) => Iterator.single(span)
    case link: Node.Link    => removedBetweenPartsOf(link)
    case _                  => Iterator.empty

  /** A comment between two brackets of a link is in no node, so the text around the parts is read
    * once more.
    */
  private def removedBetweenPartsOf(link: Node.Link): Iterator[Span] =
    LinkReader
      .spansBetween(link.span, (link.target +: link.parts).map(_.span))
      .iterator
      .filter(text(_).contains('<'))
      .flatMap(TreeReader.read(source, _, syntax))
      .collect:
        case Node.Comment(span) => span
        case Node.Ignored(span) => span

object Document:

  private def walk(nodes: Vector[Node], inside: Node => Iterator[Node]): Iterator[Node] =
    Iterator.unfold(List(nodes.iterator))(nextNode(_, inside))

  /** The next node, and what is left to walk: the siblings still to come at each depth, the deepest
    * first.
    */
  @tailrec
  private def nextNode(
      left: List[Iterator[Node]],
      inside: Node => Iterator[Node]
  ): Option[(Node, List[Iterator[Node]])] =
    left match
      case Nil                               => None
      case siblings :: _ if siblings.hasNext =>
        val node = siblings.next()
        Some((node, inside(node) :: left))
      case _ :: outer => nextNode(outer, inside)

  /** The nodes that `node` holds, in the order of the text. */
  private def inside(node: Node): Iterator[Node] = node match
    case Node.Template(_, name, arguments)            => ofCall(name, arguments)
    case Node.Parameter(_, name, defaults)            => ofCall(name, defaults)
    case Node.Extension(_, _, _, children)            => children.iterator
    case Node.Heading(_, _, children)                 => children.iterator
    case Node.Link(_, target, parts)                  => (target +: parts).iterator.flatMap(_.nodes)
    case _: (Node.Text | Node.Comment | Node.Ignored) => Iterator.empty

  /** The same, but for the content of an extension's tag, which is left as it is. */
  private def insideKept(node: Node): Iterator[Node] = node match
    case _: Node.Extension => Iterator.empty
    case _                 => inside(node)

  private def ofCall(name: Part, arguments: Vector[Argument]): Iterator[Node] =
    name.nodes.iterator ++ arguments.iterator.flatMap(argument =>
      argument.name.iterator.flatMap(_.nodes) ++ argument.value.nodes
    )
