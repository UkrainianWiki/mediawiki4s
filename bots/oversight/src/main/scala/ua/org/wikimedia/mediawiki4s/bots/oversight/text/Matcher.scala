package ua.org.wikimedia.mediawiki4s.bots.oversight.text

import java.text.Normalizer
import java.util.Locale

import scala.collection.mutable.ArrayBuffer

import ua.org.wikimedia.mediawiki4s.cli.Span

/** Finds sensitive patterns in text, tolerant of case, punctuation, spacing, invisible characters
  * and Cyrillic look-alikes. Spans point into the original text. Shows no pattern in its text.
  */
final class Matcher private (
    needles: Vector[String],
    words: Vector[String]
):

  def matches(text: String): Boolean = spans(text).nonEmpty

  /** The matched spans of `text`, sorted, overlapping and touching matches merged. */
  def spans(text: String): Vector[Span] =
    if needles.isEmpty then Vector.empty
    else
      val n = Matcher.Normalised.of(text)
      val found = for
        needle <- needles
        i <- Matcher.occurrences(n.text, needle)
      yield Span(n.starts(i), n.ends(i + needle.length - 1))
      Span.merge(found)

  /** The occurrences of a pattern in `text` that do not match because a letter, digit or mark is
    * right before or after them (`x1 Example Street`, `ExampleVandal2`), outside every whole match.
    * They are counted, never matched: such a copy may or may not be the string, so a person reads
    * it.
    */
  def nearMisses(text: String): Int =
    if needles.isEmpty then 0
    else
      val n = Matcher.Normalised.of(text).text
      val whole = for
        needle <- needles
        i <- Matcher.occurrences(n, needle)
      yield Span(i, i + needle.length)
      val near = for
        needle <- needles
        i <- Matcher.occurrences(n, needle, bounded = false)
        span = Span(i, i + needle.length)
        if !whole.exists(w => w.from <= span.from && span.until <= w.until)
      yield span
      near.distinct.size

  /** The text with each matched passage replaced by [[Matcher.Removed]]. */
  def redact(text: String): String = redact(text, Matcher.Removed)

  /** The text with each matched passage replaced by `placeholder`. */
  def redact(text: String, placeholder: String): String =
    val found = spans(text)
    val kept = (0 +: found.map(_.until)).zip(found.map(_.from) :+ text.length)
    kept.map((from, until) => text.substring(from, until)).mkString(placeholder)

  /** The conservative diff test for presence tracking: true when some line, normalised, holds a
    * whole normalised word (of any length, on word boundaries) of some pattern. A match that
    * straddles lines, or is split across changed and unchanged lines, shows at least one such word.
    */
  def fragmentHit(lines: Seq[String]): Boolean =
    lines.exists { line =>
      val lineWords = Matcher.Normalised.of(line).text.split(' ').toSet
      words.exists(lineWords)
    }

  override def toString: String = "Matcher(<redacted>)"

object Matcher:

  /** What [[Matcher.redact]] puts in place of a matched passage by default. */
  val Removed: String = "[removed]"

  def apply(patterns: Seq[String]): Matcher =
    val forms = patterns.map(normalised).distinct
    val words = forms.flatMap(_.split(' ')).filter(_.nonEmpty).distinct
    new Matcher(forms.filter(_.nonEmpty).toVector, words.toVector)

  private[oversight] def normalised(s: String): String = Normalised.of(s).text

  /** Cyrillic letters (lower case; capitals fold to lower case first) that look like Latin ones,
    * mapped to those. The only such table: extend it here.
    */
  private val LookAlikes: Map[Int, Char] = Map(
    'а' -> 'a',
    'в' -> 'b',
    'е' -> 'e',
    'ё' -> 'e',
    'і' -> 'i',
    'ї' -> 'i',
    'ј' -> 'j',
    'к' -> 'k',
    'м' -> 'm',
    'н' -> 'h',
    'о' -> 'o',
    'р' -> 'p',
    'с' -> 'c',
    'ѕ' -> 's',
    'т' -> 't',
    'у' -> 'y',
    'х' -> 'x',
    'ԁ' -> 'd',
    'ԛ' -> 'q',
    'ԝ' -> 'w',
    'һ' -> 'h',
    'ѵ' -> 'v',
    'ӏ' -> 'l'
  ).map((k, v) => k.toInt -> v)

  /** The starts of `needle` in `text` on word boundaries (`bounded`), or, with `bounded = false`,
    * those that miss a boundary on either side.
    */
  private def occurrences(text: String, needle: String, bounded: Boolean = true): Vector[Int] =
    def onBoundaries(i: Int): Boolean =
      val end = i + needle.length
      val before = i == 0 || !isWordChar(text.codePointBefore(i))
      val after = end == text.length || !isWordChar(text.codePointAt(end))
      before && after
    Iterator
      .iterate(text.indexOf(needle))(i => text.indexOf(needle, i + 1))
      .takeWhile(_ >= 0)
      .filter(onBoundaries(_) == bounded)
      .toVector

  private def isWordChar(cp: Int): Boolean =
    Character.isLetterOrDigit(cp) || Normalised.isMark(cp)

  /** A normalised text with, for each of its characters, the original range it came from. */
  private final class Normalised(val text: String, val starts: Array[Int], val ends: Array[Int])

  private object Normalised:
    def isMark(cp: Int): Boolean =
      Character.getType(cp) match
        case Character.NON_SPACING_MARK | Character.ENCLOSING_MARK |
            Character.COMBINING_SPACING_MARK =>
          true
        case _ => false

    /** Marks are dropped only after a Latin, Cyrillic or Greek base letter; elsewhere they belong
      * to the word.
      */
    def dropsMarks(base: Int): Boolean =
      Character.UnicodeScript.of(base) match
        case Character.UnicodeScript.LATIN | Character.UnicodeScript.CYRILLIC |
            Character.UnicodeScript.GREEK =>
          true
        case _ => false

    /** NFKC, format characters and combining marks removed, case folded, look-alikes folded, every
      * run of other characters one space, trimmed. NFKC runs on a base character with its marks, so
      * a character that expands or contracts keeps its original range.
      */
    def of(s: String): Normalised =
      val chars = ArrayBuffer.empty[Char]
      val starts = ArrayBuffer.empty[Int]
      val ends = ArrayBuffer.empty[Int]
      def emit(c: Char, from: Int, to: Int): Unit =
        if c != ' ' then
          chars += c; starts += from; ends += to
        else if chars.nonEmpty && chars.last != ' ' then
          chars += c; starts += from; ends += to
      // A scan by code point, every text the search reads passing through it.
      var i = 0 // scalafix:ok DisableSyntax.var
      while i < s.length do
        val from = i
        val dropMarks = Normalised.dropsMarks(s.codePointAt(i))
        i += Character.charCount(s.codePointAt(i))
        while i < s.length && isMark(s.codePointAt(i)) do i += Character.charCount(s.codePointAt(i))
        Normalizer
          .normalize(s.substring(from, i), Normalizer.Form.NFKC)
          .toUpperCase(Locale.ROOT)
          .toLowerCase(Locale.ROOT)
          .codePoints
          .forEach { cp =>
            if Character.getType(cp) == Character.FORMAT then ()
            else if isMark(cp) then
              if !dropMarks then Character.toChars(cp).foreach(emit(_, from, i))
            else if Character.isLetterOrDigit(cp) then
              LookAlikes.get(cp) match
                case Some(latin) => emit(latin, from, i)
                case None        => Character.toChars(cp).foreach(emit(_, from, i))
            else emit(' ', from, i)
          }
      if chars.nonEmpty && chars.last == ' ' then
        chars.dropRightInPlace(1); starts.dropRightInPlace(1); ends.dropRightInPlace(1)
      new Normalised(chars.mkString, starts.toArray, ends.toArray)
