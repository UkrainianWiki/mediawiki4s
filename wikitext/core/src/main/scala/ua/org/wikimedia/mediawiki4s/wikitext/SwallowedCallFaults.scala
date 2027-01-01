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
      found(List(Around(page.nodesWithoutLinks, Map.empty)), Vector.empty)
        .flatMap(taken => Option.when(taken.calls.nonEmpty)(taken.tag -> taken.calls))
        .toMap

  @tailrec
  private def found(left: List[Around], done: Vector[Taken]): Vector[Taken] = left match
    case Nil            => done
    case around :: rest =>
      found(
        around.nodes.flatMap(inside(_, around.titles)) ++: rest,
        done ++ around.nodes.flatMap(takenAt(_, around.titles))
      )

  private def takenAt(node: Node, titles: Map[PageTitle, Int]): Vector[Taken] = node match
    case _ if titles.isEmpty => Vector.empty
    case Node.Text(span)     =>
      takers
        .slice(
          NodeRow.lastUpTo(starts, span.start - 1) + 1,
          NodeRow.lastUpTo(starts, span.end - 1) + 1
        )
        .map(taken(_, titles))
    case tag: Node.Extension =>
      takers
        .lift(NodeRow.lastUpTo(starts, tag.span.start))
        .filter(_ == tag.span)
        .toVector
        .map(taken(_, titles))
    case _ => Vector.empty

  private def taken(tag: Span, titles: Map[PageTitle, Int]): Taken =
    val calls = page.surroundings
      .callsIn(reachOf(tag, titles))
      .filter(call => titles.get(call.title).exists(call.at < _))
      .map(_.at)
    Taken(tag.start, calls.distinct.map(at => Span(at, at + "{{".length)))

  /** `tag`, and behind one that took the end of a call what stands before the next such tag. */
  private def reachOf(tag: Span, titles: Map[PageTitle, Int]): Span =
    val n = NodeRow.lastUpTo(endTakers, tag.start)
    if !endTakers.lift(n).contains(tag.start) then tag
    else
      val next = endTakers.lift(n + 1).getOrElse(page.source.length)
      tag.copy(end = math.max(tag.end, math.min(next, titles.values.max)))

  /** What `node` holds, with the templates that are called around it. */
  private def inside(node: Node, titles: Map[PageTitle, Int]): Vector[Around] = node match
    case call: Node.Template =>
      // A change of a parameter leaves the name of the call.
      Around(call.name.nodes, titles) +:
        ofArguments(call.arguments, withTitle(titles, call))
    case Node.Parameter(_, name, defaults) =>
      Around(name.nodes, titles) +: ofArguments(defaults, titles)
    case Node.Heading(_, _, _, children) => Vector(Around(children, titles))
    case tag: Node.Extension             => Vector(Around(tag.children, titles))
    case _                               => Vector.empty

  private def withTitle(titles: Map[PageTitle, Int], call: Node.Template): Map[PageTitle, Int] =
    TemplateCall(page, call).title
      .filterNot(titles.contains)
      .fold(titles)(titles.updated(_, call.span.end))

  private def ofArguments(
      arguments: Vector[Argument],
      titles: Map[PageTitle, Int]
  ): Vector[Around] =
    arguments
      .flatMap(argument => argument.name.toVector :+ argument.value)
      .map: part =>
        Around(part.nodes, titles)

private[wikitext] object SwallowedCallFaults:

  /** Siblings in the arguments of calls of `titles`, each with the end of its outermost call. */
  private final case class Around(nodes: Vector[Node], titles: Map[PageTitle, Int])

  /** The `calls` that the tag at `tag` took. */
  private final case class Taken(tag: Int, calls: Vector[Span])
