package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import Node.*

/** The spans of a tree at any depth, walked without a call for each level. */
object Spans:

  /** Nodes that stand one after another, and the span they have to fill. */
  private final case class Run(span: Span, nodes: Vector[Node])

  /** Whether `nodes` follow one another without a gap over the whole of `within`, and so do the
    * nodes of every name, value, heading and content that is wikitext in them.
    */
  def areWhole(within: Span, nodes: Vector[Node]): Boolean =
    runs(List(Run(within, nodes)), Vector.empty).forall: run =>
      run.nodes.foldLeft(Option(run.span.start))((at, node) =>
        at.filter(_ == node.span.start).map(_ => node.span.end)
      ) == Some(run.span.end)

  /** Every span of `nodes` and of what is in them, in one fixed order. */
  def all(nodes: Vector[Node]): Vector[Span] =
    nodes.flatMap(own) ++
      runs(nodes.flatMap(inside).toList, Vector.empty)
        .flatMap(run => run.span +: run.nodes.flatMap(own))

  private def own(node: Node): Vector[Span] = node match
    case Extension(span, _, content, _) => span +: content.toVector
    case _                              => Vector(node.span)

  @tailrec
  private def runs(left: List[Run], done: Vector[Run]): Vector[Run] = left match
    case Nil         => done
    case run :: rest => runs(run.nodes.flatMap(inside).toList ::: rest, done :+ run)

  private def inside(node: Node): Vector[Run] = node match
    case Template(_, name, arguments)  => parts(name, arguments)
    case Parameter(_, name, defaults)  => parts(name, defaults)
    case Heading(span, _, _, children) => Vector(Run(span, children))
    case Link(_, target, linked)       => ofParts(target +: linked)
    case Extension(_, tag, Some(content), children) if WikiSyntax.WikitextTags(tag) =>
      Vector(Run(content, children))
    case _ => Vector.empty

  private def parts(name: Part, arguments: Vector[Argument]): Vector[Run] =
    ofParts(name +: arguments.flatMap(argument => argument.name.toVector :+ argument.value))

  private def ofParts(parts: Vector[Part]): Vector[Run] =
    parts.map(part => Run(part.span, part.nodes))
