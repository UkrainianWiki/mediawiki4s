package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.MarkupWords

/** Finds switches such as `__NOTOC__` in a text: those of the names `ids` that `words` has words
  * for.
  */
private[wikitext] final class SwitchWords(words: MarkupWords, ids: Set[String]):

  import SwitchWords.*

  /** The words by each character that one may begin with, the longest first. */
  private val byFirst: Map[Char, Vector[Switch]] =
    val all =
      for
        id <- ids.toVector.sorted
        word <- words.others.getOrElse(id, Set.empty)
        first <- word.text.headOption.toVector
        begin <- if word.caseSensitive then Set(first) else Set(first.toLower, first.toUpper)
      yield begin -> Switch(id, word)
    all
      .groupMap((begin, _) => begin)((_, switch) => switch)
      .map: (begin, switches) =>
        begin -> switches.sortBy(-_.word.text.length)

  /** The names of the switches in the part `span` of `source`. What one has taken is no part of
    * another.
    */
  def in(source: String, span: Span): Set[String] =
    @tailrec
    def from(at: Int, found: Set[String]): Set[String] =
      if at >= span.end then found
      else
        byFirst.get(source.charAt(at)).flatMap(_.find(_.standsAt(source, at, span.end))) match
          case Some(switch) => from(at + switch.word.text.length, found + switch.id)
          case None         => from(at + 1, found)
    if byFirst.isEmpty then Set.empty else from(span.start, Set.empty)

private object SwitchWords:

  final case class Switch(id: String, word: MarkupWords.Word):

    def standsAt(source: String, at: Int, end: Int): Boolean =
      at + word.text.length <= end &&
        source.regionMatches(!word.caseSensitive, at, word.text, 0, word.text.length)
