package ua.org.wikimedia.mediawiki4s.wikitext

import OpenWebLinks.*

/** Where a link in brackets to the web has begun and not ended in `page`. MediaWiki looks for its
  * `]` up to the end of the line, also behind the end of a cell in HTML, which
  * [[Document.webLinks]] does not tell. Comments, links and tags of extensions are gone by then.
  */
private final class OpenWebLinks(page: Document):

  private val hidden = Places:
    TableReader.apart:
      page.all.collect { case node: (Node.Comment | Node.Ignored | Node.Link | Node.Extension) =>
        node.span
      }.toVector

  private val begins = shown(Begin.findAllMatchIn(page.source).map(_.start))
  private val ends = shown(placesOf(']'))
  private val lines = shown(placesOf('\n'))

  private def placesOf(char: Char): Iterator[Int] = Iterator
    .iterate(page.source.indexOf(char))(at => page.source.indexOf(char, at + 1))
    .takeWhile(_ >= 0)

  private def shown(places: Iterator[Int]): Array[Int] =
    places.filterNot(at => hidden.hold(Span(at, at + 1))).toArray

  /** Whether one that begins before `place` is still open there. */
  def isOpen(place: Int): Boolean =
    val begin = lastBefore(begins, place)
    begin >= 0 && begin > lastBefore(ends, place) && begin > lastBefore(lines, place)

  /** Whether a `]` stands behind `place` in its line. */
  def hasEndBehind(place: Int): Boolean =
    def next(places: Array[Int]): Option[Int] = places.lift(NodeRow.lastUpTo(places, place - 1) + 1)
    next(ends).exists(end => next(lines).forall(end < _))

private object OpenWebLinks:

  private val Begin = "(?i)\\[(?:[a-z][a-z0-9+.-]*+:|//)".r

  /** The last of `places` before `place`, -1 for none. */
  private def lastBefore(places: Array[Int], place: Int): Int =
    val n = NodeRow.lastUpTo(places, place - 1)
    if n < 0 then n else places(n)
