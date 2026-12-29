package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.MarkupWords

/** Finds switches such as `__NOTOC__` in a text: those of the names `ids` that `words` has words
  * for.
  */
private[wikitext] final class SwitchWords(words: MarkupWords, val ids: Set[String]):

  import SwitchWords.*

  /** MediaWiki takes the switches out of a page one kind after another
    * (`Parser::handleDoubleUnderscore`): `__TOC__`, those in any case, those whose case matters. So
    * of two with the same underscores it is not always the first that counts.
    */
  private val passes: Vector[Pass] =
    val all =
      for
        id <- ids.toVector.sorted
        word <- words.others.getOrElse(id, Set.empty)
        if word.text.nonEmpty
      yield Switch(id, word)
    val (contents, others) = all.partition(_.id == Contents)
    val (exact, anyCase) = others.partition(_.word.caseSensitive)
    Vector(Pass(contents, PlaceOfContents), Pass(anyCase, ""), Pass(exact, ""))

  /** The names of the switches in the part `span` of `source`. */
  def in(source: String, span: Span): Set[String] =
    if !passes.exists(_.isIn(source, span)) then Set.empty
    else
      val (_, found) = passes.foldLeft((span.in(source), Set.empty[String])):
        case ((text, before), pass) =>
          val (left, ids) = pass.taken(text)
          (left, before ++ ids)
      found

private object SwitchWords:

  /** The switch that shows the contents box in its place. */
  private val Contents = "toc"

  /** Stands for that place, which is no part of another switch. */
  private val PlaceOfContents = "\u0000"

  private final case class Switch(id: String, word: MarkupWords.Word):

    def standsAt(source: String, at: Int, end: Int): Boolean =
      at + word.text.length <= end &&
        source.regionMatches(!word.caseSensitive, at, word.text, 0, word.text.length)

  /** Takes `switches` out of a text at one go; `inPlace` stands for each. */
  private final class Pass(switches: Vector[Switch], inPlace: String):

    /** The switches by each character that one may begin with, the longest first. */
    private val byFirst: Map[Char, Vector[Switch]] =
      val all =
        for
          switch <- switches
          first = switch.word.text.charAt(0)
          begin <-
            if switch.word.caseSensitive then Set(first) else Set(first.toLower, first.toUpper)
        yield begin -> switch
      all
        .groupMap((begin, _) => begin)((_, switch) => switch)
        .map((begin, some) => begin -> some.sortBy(-_.word.text.length))

    def isIn(source: String, span: Span): Boolean =
      next(source, span.start, span.end).isDefined

    /** `text` without the switches, and their names. */
    def taken(text: String): (String, Set[String]) =
      val left = StringBuilder()
      @tailrec
      def from(at: Int, found: Set[String]): Set[String] =
        next(text, at, text.length) match
          case Some((switch, start)) =>
            left ++= text.substring(at, start) + inPlace
            from(start + switch.word.text.length, found + switch.id)
          case None =>
            left ++= text.substring(at)
            found
      val found = from(0, Set.empty)
      (left.result(), found)

    /** The first switch from `at` on, and where it stands. */
    @tailrec
    private def next(source: String, at: Int, end: Int): Option[(Switch, Int)] =
      if at >= end || byFirst.isEmpty then None
      else
        byFirst.get(source.charAt(at)).flatMap(_.find(_.standsAt(source, at, end))) match
          case Some(switch) => Some(switch -> at)
          case None         => next(source, at + 1, end)
