package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.annotation.tailrec

/** The lines of `text` that begin with `=`, read as the pattern `^(={1,6})\s*name\s*\1\s*$` of
  * LabeledSectionTransclusion reads them: blanks may be ends of lines too, and only Latin letters
  * are the same as their capitals. `goesThrough` is told how much is read for each question.
  */
final private[expand] class HeadingLines(text: String, goesThrough: Long => Unit):
  import HeadingLines.*

  private val lines: Vector[Line] =
    Iterator
      .iterate(if text.startsWith("=") then 0 else lineAfter(0))(lineAfter)
      .takeWhile(_ >= 0)
      .map(lineAt)
      .toVector

  /** The start of the first line after `at` that begins with `=`, negative when there is none. */
  private def lineAfter(at: Int): Int =
    val end = text.indexOf("\n=", at)
    if end < 0 then end else end + 1

  private def lineAt(start: Int): Line =
    val signs = signsAt(start, text.length)
    val end = Option(text.indexOf('\n', start)).filter(_ >= 0).getOrElse(text.length)
    @tailrec def withoutBlanks(until: Int): Int =
      if until > start && isSpace(text.charAt(until - 1)) then withoutBlanks(until - 1) else until
    val last = withoutBlanks(end)
    val isClosed =
      last - start >= signs * BothSides && (last - signs until last).forall(text.charAt(_) == '=')
    Line(start, signs, afterBlanks(start + signs), isClosed)

  /** The first heading `name` from the place `from` on. */
  def named(name: String, from: Int): Option[Found] =
    lines.iterator
      .dropWhile: line =>
        goesThrough(Run.Step)
        line.start < from
      .flatMap(heading(_, name))
      .nextOption()

  /** The start of the first line from `from` on that is a heading of `level` or above it. */
  def ofLevel(level: Int, from: Int): Option[Int] =
    lines.iterator
      .find: line =>
        goesThrough(Run.Step)
        line.start >= from && line.signs <= level && line.isClosed
      .map(_.start)

  /** `line` as the heading `name`, with as many signs as it can have. */
  private def heading(line: Line, name: String): Option[Found] =
    Iterator
      .range(line.signs.min(MostSigns), 0, -1)
      .flatMap: level =>
        // Of more signs than are taken the next one belongs to the name.
        val start = if level == line.signs then line.name else line.start + level
        for
          end <- Option.when(hasAt(name, start))(start + name.length)
          closing = readBlanks(end)
          if signsAt(closing, closing + level) == level
          last <- lineEnd(closing + level)
        yield Found(line.start, level, last)
      .nextOption()

  private def hasAt(name: String, at: Int): Boolean =
    val same = (0 until name.length).iterator
      .takeWhile(n => at + n < text.length && isSame(text.charAt(at + n), name.charAt(n)))
      .size
    goesThrough(Run.Step + same)
    same == name.length

  /** How many `=` stand at `at`, before `until`. */
  private def signsAt(at: Int, until: Int): Int =
    @tailrec def from(place: Int): Int =
      if place < until.min(text.length) && text.charAt(place) == '=' then from(place + 1)
      else place - at
    from(at)

  /** The end of the last line that the blanks at `at` reach; `None` when a text is before it. */
  private def lineEnd(at: Int): Option[Int] =
    val next = readBlanks(at)
    if next == text.length then Some(next)
    else Some(text.lastIndexOf('\n', next)).filter(_ >= at)

  private def readBlanks(at: Int): Int =
    val next = afterBlanks(at)
    goesThrough(next - at)
    next

  private def afterBlanks(at: Int): Int =
    @tailrec def from(place: Int): Int =
      if place < text.length && isSpace(text.charAt(place)) then from(place + 1) else place
    from(at)

private[expand] object HeadingLines:

  /** A heading: its first place, how many signs it has on each side, and the end of its line, or of
    * the last one of those without a text after it.
    */
  final case class Found(start: Int, level: Int, end: Int)

  /** @param name
    *   where the text begins after all its signs
    * @param isClosed
    *   whether it ends with as many signs as it begins with
    */
  final private case class Line(start: Int, signs: Int, name: Int, isClosed: Boolean)

  private val MostSigns = 6
  private val BothSides = 2

  private def isSpace(char: Char): Boolean = char == ' ' || (char >= '\t' && char <= '\r')

  private def isSame(one: Char, other: Char): Boolean = small(one) == small(other)

  private def small(char: Char): Char =
    if char >= 'A' && char <= 'Z' then (char - 'A' + 'a').toChar else char
