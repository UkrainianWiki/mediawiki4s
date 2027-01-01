package ua.org.wikimedia.mediawiki4s.wikitext

import OpenWebLinks.*

/** Where a link in brackets to the web has begun and not ended in `source`. MediaWiki looks for its
  * `]` up to the end of the line, also behind the end of a cell in HTML, which
  * [[Document.webLinks]] does not tell.
  */
private final class OpenWebLinks(source: String):

  private val begins = placesOf(Begin.findAllMatchIn(source).map(_.start))
  private val ends = placesOf(
    Iterator.iterate(source.indexOf(']'))(at => source.indexOf(']', at + 1))
  )
  private val lines =
    placesOf(Iterator.iterate(source.indexOf('\n'))(at => source.indexOf('\n', at + 1)))

  /** Whether one that begins before `place` is still open there. */
  def isOpen(place: Int): Boolean =
    val begin = lastBefore(begins, place)
    begin >= 0 && begin > lastBefore(ends, place) && begin > lastBefore(lines, place)

  /** Whether a `]` stands behind `place` in its line. */
  def hasEndBehind(place: Int): Boolean =
    val end = source.indexOf(']', place)
    end >= 0 && lastBefore(lines, end) < place

private object OpenWebLinks:

  private val Begin = "(?i)\\[(?:[a-z][a-z0-9+.-]*+:|//)".r

  private def placesOf(found: Iterator[Int]): Array[Int] = found.takeWhile(_ >= 0).toArray

  /** The last of `places` before `place`, -1 for none. */
  private def lastBefore(places: Array[Int], place: Int): Int =
    val n = NodeRow.lastUpTo(places, place - 1)
    if n < 0 then n else places(n)
