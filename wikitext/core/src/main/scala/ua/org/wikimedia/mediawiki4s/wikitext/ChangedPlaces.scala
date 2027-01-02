package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import ChangedPlaces.*

/** Where the places of a page stand after `changes`, which are in the order of the text and share
  * no character. Those at `rows` put whole rows there, and nothing else. Each question is answered
  * in a time that hardly grows with their number.
  */
private[wikitext] final class ChangedPlaces(
    changes: Vector[Edit.Change],
    rows: Set[Int] = Set.empty
):

  private val starts = changes.map(_.span.start).toArray
  private val ends = changes.map(_.span.end).toArray

  /** By how much the page has grown after so many changes. */
  private val grown = changes
    .scanLeft(0)((sum, change) => sum + change.text.length - change.span.end + change.span.start)
    .toArray

  /** The places of the texts that are replaced, and those of the new ones. */
  val replaced: Vector[Span] = changes.map(_.span)
  val written: Vector[Span] = changes
    .zip(grown)
    .map: (change, by) =>
      Span(change.span.start + by, change.span.start + by + change.text.length)

  private val newStarts = written.map(_.start).toArray
  private val newEnds = written.map(_.end).toArray

  /** `place` behind all that changes before it, and behind what is put in right there. */
  def behind(place: Int): Int = place + grown(countUpTo(ends, place))

  /** `place` behind all that changes before it, and before what is put in right there. */
  def before(place: Int): Int =
    place + grown(math.min(countUpTo(ends, place), countUpTo(starts, place - 1)))

  /** Whether rows are put in right at `place`: what ends there does not take them in, and what
    * begins there stands behind them.
    */
  def hasRowsAt(place: Int): Boolean = rows(place)

  /** Whether `place` stands inside of a text that is replaced. */
  def isCut(place: Int): Boolean =
    val n = countUpTo(starts, place - 1) - 1
    n >= 0 && ends(n) > place

  /** Whether all of `span` is in a text that is replaced. */
  def isReplaced(span: Span): Boolean = isInside(span, starts, ends)

  /** Whether all of `span`, a piece of the changed page, is in a new text. */
  def isNew(span: Span): Boolean = isInside(span, newStarts, newEnds)

  /** Whether `span` has a character of a text that is replaced, or a text is put into it. */
  def isTouched(span: Span): Boolean = touches(span, starts, ends)

  /** Whether `span`, a piece of the changed page, has a character of a new text, or stands around
    * the place of one that is gone.
    */
  def hasNew(span: Span): Boolean = touches(span, newStarts, newEnds)

  /** Whether a change is in `span`, one right at its end too. */
  def isHolder(span: Span): Boolean =
    val n = countUpTo(starts, span.start - 1)
    n < ends.length && ends(n) <= span.end

private object ChangedPlaces:

  private def isInside(span: Span, starts: Array[Int], ends: Array[Int]): Boolean =
    val n = countUpTo(starts, span.start) - 1
    n >= 0 && span.end <= ends(n)

  private def touches(span: Span, starts: Array[Int], ends: Array[Int]): Boolean =
    val n = countUpTo(starts, span.end - 1) - 1
    n >= 0 && ends(n) > span.start

  /** How many of `places`, which never fall, are not after `place`. */
  private def countUpTo(places: Array[Int], place: Int): Int =
    @tailrec def between(from: Int, until: Int): Int =
      if from >= until then from
      else
        val middle = (from + until) >>> 1
        if places(middle) <= place then between(middle + 1, until) else between(from, middle)
    between(0, places.length)
