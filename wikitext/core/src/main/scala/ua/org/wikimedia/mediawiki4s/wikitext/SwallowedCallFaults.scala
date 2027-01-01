package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.PageTitle

import SwallowedCallFaults.*

/** Finds the calls that tags of `page` took into values of calls of the same template, at any depth
  * of these: `set` and `remove` refuse to take them away. A tag that took the `}}` of the call it
  * stands in has made that call go on, so the calls behind the tag are taken too.
  *
  * It goes over the tree once, with the templates that are called around each place, and then looks
  * at the calls in each tag and behind it. Of two tags in one another the names differ, and what is
  * behind a tag is looked at up to the next one, so a call is looked at only a few times.
  *
  * @param takers
  *   the tags that may have taken calls, each from its `<` to its end, in the order of the text
  * @param likely
  *   where those of them begin that most likely lack their end. What is behind another one is not
  *   asked: the `}}` in it may be that of a formula.
  */
private[wikitext] final class SwallowedCallFaults(
    page: Document,
    takers: Vector[Span],
    likely: Set[Int]
):

  private val starts = takers.map(_.start).toArray

  /** Where those begin that took the end of a call. */
  private val endTakers = takers
    .filter(tag => likely(tag.start) && TagMarks.endsCall(page.text(tag)))
    .map(_.start)
    .toArray

  /** The braces of the calls that each of `takers` took, by the place where it begins. */
  def byTag: Map[Int, Vector[Span]] =
    if takers.isEmpty then Map.empty
    else
      found(List(Around(page.nodesWithoutLinks, Called(Map.empty, 0))), Vector.empty)
        .flatMap(taken => Option.when(taken.calls.nonEmpty)(taken.tag -> taken.calls))
        .toMap

  @tailrec
  private def found(left: List[Around], done: Vector[Taken]): Vector[Taken] = left match
    case Nil            => done
    case around :: rest =>
      found(
        around.nodes.flatMap(inside(_, around.calls)) ++: rest,
        done ++ around.nodes.flatMap(takenAt(_, around.calls))
      )

  private def takenAt(node: Node, around: Called): Vector[Taken] = node match
    case _ if around.ends.isEmpty => Vector.empty
    case Node.Text(span)          =>
      takers
        .slice(
          NodeRow.lastUpTo(starts, span.start - 1) + 1,
          NodeRow.lastUpTo(starts, span.end - 1) + 1
        )
        .map(taken(_, around))
    case tag: Node.Extension =>
      takers
        .lift(NodeRow.lastUpTo(starts, tag.span.start))
        .filter(_ == tag.span)
        .toVector
        .map(taken(_, around))
    case _ => Vector.empty

  private def taken(tag: Span, around: Called): Taken =
    val calls = page.surroundings
      .callsIn(reachOf(tag, around))
      .filter(call => around.ends.get(call.title).exists(call.at < _))
      .map(_.at)
    Taken(tag.start, calls.distinct.map(at => Span(at, at + "{{".length)))

  /** `tag`, and behind one that took the end of a call what stands before the next such tag. */
  private def reachOf(tag: Span, around: Called): Span =
    val n = NodeRow.lastUpTo(endTakers, tag.start)
    if !endTakers.lift(n).contains(tag.start) then tag
    else
      val next = endTakers.lift(n + 1).getOrElse(page.source.length)
      tag.copy(end = math.max(tag.end, math.min(next, around.end)))

  /** What `node` holds, with the templates that are called around it. */
  private def inside(node: Node, around: Called): Vector[Around] = node match
    case call: Node.Template =>
      // A change of a parameter leaves the name of the call.
      Around(call.name.nodes, around) +:
        ofArguments(call.arguments, withCall(around, call))
    case Node.Parameter(_, name, defaults) =>
      Around(name.nodes, around) +: ofArguments(defaults, around)
    case Node.Heading(_, _, _, children) => Vector(Around(children, around))
    case tag: Node.Extension             => Vector(Around(tag.children, around))
    case _                               => Vector.empty

  private def withCall(around: Called, call: Node.Template): Called =
    TemplateCall(page, call).title
      .filterNot(around.ends.contains)
      .fold(around): title =>
        val end = call.span.end
        Called(around.ends.updated(title, end), math.max(around.end, end))

  private def ofArguments(arguments: Vector[Argument], around: Called): Vector[Around] =
    arguments
      .flatMap(argument => argument.name.toVector :+ argument.value)
      .map: part =>
        Around(part.nodes, around)

private[wikitext] object SwallowedCallFaults:

  /** The templates that are called around a place, each with the end of its outermost call, and the
    * furthest of these `ends`, which is asked for at many tags.
    */
  private final case class Called(ends: Map[PageTitle, Int], end: Int)

  /** Siblings in the arguments of `calls`. */
  private final case class Around(nodes: Vector[Node], calls: Called)

  /** The `calls` that the tag at `tag` took. */
  private final case class Taken(tag: Int, calls: Vector[Span])
