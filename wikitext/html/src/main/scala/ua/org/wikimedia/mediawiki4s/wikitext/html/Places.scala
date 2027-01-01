package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.Arrays

import scala.collection.immutable.TreeMap
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.Span
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.Held
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Marks, Piece, Problem, Tag}

/** Something that is not as MediaWiki has it, met in the link that begins with the `link`-th `[[`
  * of the text that was read.
  */
final private[html] case class Met(kind: Problem.Kind, link: Int)

/** An expanded text as the steps begin to read it: `marked`, made of `parts`, in which `marks`
  * stand for tags. It tells where each part of it comes from in the page of `length` characters.
  * `isRead` tells whether a tag was read while the page was expanded, by its name.
  */
final private[html] class Places(marks: Marks, marked: String, parts: Vector[Piece], length: Int)(
    isRead: String => Boolean
):

  import Places.*

  /** The expanded text, in which nothing reads a call that is left as it is written, and the calls
    * with their places in it.
    */
  val (text: String, pieces: Vector[Piece]) =
    val out = StringBuilder()
    val moved = Vector.newBuilder[Piece]
    val end = parts.foldLeft(0): (from, piece) =>
      out ++= marked.substring(from, piece.result.start)
      val start = out.length
      val result = piece.result.in(marked)
      out ++= (if piece.isExpanded then result else asWritten(result))
      moved += piece.copy(result = Span(start, out.length))
      piece.result.end
    out ++= marked.substring(end)
    (out.toString, moved.result())

  private val starts = pieces.map(_.result.start).toArray

  /** Shows `source`, whose text is put back after the last step has looked for lines. */
  private def asWritten(source: String): String =
    val inside = marks.add(Tag("nowiki", "", Vector.empty, Some(source), "</nowiki>"))
    marks.item(s"<span class=\"${CoreTags.NotSupported}\">$inside</span>")

  val whole: Span = Span(0, length)

  /** The call whose result has the character of [[text]] at `at`, or what stands between two calls.
    */
  private def placeAt(at: Int): Span =
    val found = Arrays.binarySearch(starts, at)
    // Of several calls at one place all but the last gave nothing.
    val last =
      if found < 0 then -(found + 1) - 1 else lastAt(found)
    pieces.lift(last) match
      case Some(piece) if at < piece.result.end => piece.call
      case before                               =>
        Span(before.fold(0)(_.call.end), pieces.lift(last + 1).fold(length)(_.call.start))

  private def lastAt(found: Int): Int =
    val next = starts.indexWhere(_ > starts(found), found)
    (if next < 0 then starts.length else next) - 1

  /** Each of `met`, in links of `read`, whose first is the page's one of number `first`, at its
    * place. That is the whole page when a step has taken a `[[` away, since the links are found by
    * their order.
    */
  def of(all: Places.Links, read: String, first: Int): Vector[Problem] =
    val end = first + links(read)
    val met = all.range(first, end).values.flatten.toVector
    if met.isEmpty then Vector.empty
    else
      val links = opens(text)
      val isSure = links.length == end - first
      met
        .map(one => Problem(one.kind, if isSure then placeAt(links(one.link - first)) else whole))
        .distinct

  /** The tags whose text only their extensions read, and what `ofRead` tells of the others. */
  def tags(ofRead: Tag => Vector[Problem.Kind]): Vector[Problem] =
    val known = mutable.HashMap.empty[Tag, Vector[Problem.Kind]]
    marks
      .heldIn(text)
      .flatMap((at, held) => met(held, ofRead, known).map(Problem(_, placeAt(at))))
      .distinct

  /** What `held` has of them, each once. `known` has that of the tags that hold others: one may
    * stand in many places.
    */
  private def met(
      held: Held,
      ofRead: Tag => Vector[Problem.Kind],
      known: mutable.Map[Tag, Vector[Problem.Kind]]
  ): Vector[Problem.Kind] =
    held match
      case _: (Held.OfItem | Held.OfHeading) => Vector.empty
      case Held.OfTag(tag)                   =>
        val name = Attributes.lowered(tag.name)
        val own =
          if isRead(name) then ofRead(tag)
          else Option.unless(CoreTags.isRead(name))(Problem.Kind.NoTag(name)).toVector
        // What is read of such a tag is a text of its own.
        val inside = if isRead(name) then None else tag.content
        inside.filter(_.contains(Marks.Prefix)) match
          case None          => own
          case Some(content) =>
            known.getOrElse(
              tag, {
                val inside = marks.heldIn(content).flatMap((_, one) => met(one, ofRead, known))
                val all = (own ++ inside).distinct
                known(tag) = all
                all
              }
            )

private[html] object Places:

  /** What was met in the links of a page, by their numbers. */
  type Links = TreeMap[Int, Vector[Met]]

  def byLink(all: Vector[Met]): Links = TreeMap.from(all.groupBy(_.link))

  /** How many `[[` `text` has. */
  def links(text: String): Int = opens(text).length

  /** Where each `[[` of `text` stands. */
  private def opens(text: String): Array[Int] =
    Iterator
      .iterate(text.indexOf("[["))(at => text.indexOf("[[", at + "[[".length))
      .takeWhile(_ >= 0)
      .toArray
