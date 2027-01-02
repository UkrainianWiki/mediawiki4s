package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

/** The contents of tags such as `<ref>` in `page`, each of which MediaWiki reads as a text of its
  * own.
  */
private final class TagTexts(page: Document):

  /** In the order of the page, one before those in it. */
  val spans: Vector[Span] = page.all.collect {
    case Node.Extension(_, _, Some(content), children) if children.nonEmpty => content
  }.toVector

  private val starts = spans.map(_.start).toArray

  /** The one around each. */
  private val outer = Array.fill(spans.size)(TagTexts.Page)
  spans.indices.drop(1).foreach(n => outer(n) = around(spans(n).start, n - 1))

  /** The number of the innermost one with `place` in it, [[TagTexts.Page]] for none. */
  def at(place: Int): Int = around(place, NodeRow.lastUpTo(starts, place))

  /** The same where the one `n` is the last that begins up to `place`. */
  @tailrec private def around(place: Int, n: Int): Int =
    if n == TagTexts.Page || place < spans(n).end then n else around(place, outer(n))

private object TagTexts:

  /** The number of the page's own text. */
  val Page: Int = -1
