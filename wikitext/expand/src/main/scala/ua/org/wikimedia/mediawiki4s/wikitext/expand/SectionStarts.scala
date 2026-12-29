package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Node}

/** Where the sections of a page begin in its text, in characters as MediaWiki counts them (code
  * points): `byNumber`, and the `length` of the whole text.
  */
private[wikitext] final case class SectionStarts(byNumber: Map[Int, Int], length: Int)

private[expand] object SectionStarts:

  def of(document: Document): SectionStarts =
    val text = document.source
    val starts = mutable.HashMap.empty[Int, Int]
    // Counted on from one to the next, so that the text is gone over once.
    val (at, before) = document.nodesWithoutLinks.foldLeft((0, 0)):
      case ((at, before), Node.Heading(span, _, Some(number), _)) =>
        val start = before + text.codePointCount(at, span.start)
        starts(number) = start
        (span.start, start)
      case (counted, _) => counted
    SectionStarts(starts.toMap, before + text.codePointCount(at, text.length))
