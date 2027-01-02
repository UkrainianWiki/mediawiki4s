package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.regex.Pattern

import OpenWebLinks.*

/** Where a link in brackets to the web has begun and not ended in `page`. MediaWiki looks for its
  * `]` up to the end of the line, also behind the end of a cell in HTML, which
  * [[Document.webLinks]] does not tell. Comments, links and tags of extensions are gone by then,
  * and what stands in such a tag is a text of its own.
  */
private final class OpenWebLinks(page: Document):

  private val hidden = page.all.collect {
    case node: (Node.Comment | Node.Ignored | Node.Link | Node.Extension) => node
  }.toVector

  private val starts = hidden.map(_.span.start).toArray

  /** The pieces of the page that MediaWiki sees, those of one text after another. */
  private val pieces: Vector[Piece] =
    val inTags = hidden.collect { case Node.Extension(_, _, Some(content), children) =>
      Option.when(children.nonEmpty)(content)
    }.flatten
    (Span(0, page.source.length) +: inTags).flatMap(piecesOf)

  private def piecesOf(text: Span): Vector[Piece] =
    val from = NodeRow.lastUpTo(starts, text.start - 1) + 1
    val until = NodeRow.lastUpTo(starts, text.end - 1) + 1
    val isGone = hidden
      .slice(from, until)
      .collect { case node: (Node.Comment | Node.Ignored) =>
        node.span
      }
      .toSet
    val apart = TableReader.apart(hidden.slice(from, until).map(_.span))
    val begins = text.start +: apart.map(_.end)
    val ends = apart.map(span => span.start -> (if isGone(span) then "" else Marker)) :+
      (text.end -> TextEnd)
    begins.zip(ends).map { case (start, (end, behind)) => Piece(Span(start, end), behind) }

  /** All that MediaWiki sees, each text with the end of a line behind it. */
  private val seen = pieces.iterator.map(one => page.text(one.span) + one.behind).mkString

  /** The pieces in the order of the page, each with its place in [[seen]]. */
  private val places: Vector[(Span, Int)] =
    val at = pieces.scanLeft(0)((at, one) => at + one.span.end - one.span.start + one.behind.length)
    pieces.map(_.span).zip(at).sortBy((span, at) => (span.start, at))

  private val pieceStarts = places.map((span, _) => span.start).toArray

  /** Where `place` of the page is in [[seen]]. */
  private def inSeen(place: Int): Int =
    val (span, at) = places(NodeRow.lastUpTo(pieceStarts, place))
    at + place.min(span.end) - span.start

  private val begins =
    Pattern
      .compile(s"\\[(?i:${AnyOf(page.syntax.protocols)})")
      .matcher(seen)
      .results
      .mapToInt(_.start)
      .toArray
  private val ends = placesOf(']')
  private val lines = placesOf('\n')

  private def placesOf(char: Char): Array[Int] = Iterator
    .iterate(seen.indexOf(char))(at => seen.indexOf(char, at + 1))
    .takeWhile(_ >= 0)
    .toArray

  /** Whether one that begins before `place` is still open there. */
  def isOpen(place: Int): Boolean =
    val at = inSeen(place)
    val begin = lastBefore(begins, at)
    begin >= 0 && begin > lastBefore(ends, at) && begin > lastBefore(lines, at)

  def hasEndIn(span: Span): Boolean =
    firstFrom(ends, inSeen(span.start)).exists(_ < inSeen(span.end))

  /** Whether a `]` stands behind `place` in its line. */
  def hasEndBehind(place: Int): Boolean =
    val at = inSeen(place)
    firstFrom(ends, at).exists(end => firstFrom(lines, at).forall(end < _))

private object OpenWebLinks:

  /** A part of the page and what MediaWiki sees behind it. */
  private final case class Piece(span: Span, behind: String)

  /** What a link or a tag is for it. */
  private val Marker = Siblings.Marker.toString

  private val TextEnd = "\n"

  private def firstFrom(places: Array[Int], place: Int): Option[Int] =
    places.lift(NodeRow.lastUpTo(places, place - 1) + 1)

  /** The last of `places` before `place`, -1 for none. */
  private def lastBefore(places: Array[Int], place: Int): Int =
    val n = NodeRow.lastUpTo(places, place - 1)
    if n < 0 then n else places(n)
