package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.text.Normalizer
import java.util.Locale
import scala.collection.mutable.ArrayBuffer

/** Finds sensitive patterns in text, tolerant of case, punctuation, spacing, invisible characters
  * and Cyrillic look-alikes. Spans point into the original text. Shows no pattern in its text.
  */
final class Matcher private (
    needles: Vector[String],
    words: Vector[String],
    conservative: Boolean
):

  def matches(text: String): Boolean = spans(text).nonEmpty

  /** Offsets `(start, end)` in `text`, sorted, overlapping and touching matches merged. */
  def spans(text: String): Vector[(Int, Int)] =
    if needles.isEmpty then Vector.empty
    else
      val n = Matcher.Normalised.of(text)
      val found = for
        needle <- needles
        i <- Matcher.occurrences(n.text, needle)
      yield (n.starts(i), n.ends(i + needle.length - 1))
      Matcher.merge(found.sorted)

  /** The text with each matched passage replaced by the placeholder. */
  def redact(text: String, placeholder: String = "[removed]"): String =
    val sb = new StringBuilder
    var at = 0
    for (s, e) <- spans(text) do
      sb.append(text.substring(at, s)).append(placeholder)
      at = e
    sb.append(text.substring(at)).toString

  /** True when any changed line holds a word of 4 or more characters of a pattern, and always when
    * a pattern has no such word, so the diff test stays conservative.
    */
  def fragmentHit(lines: Seq[String]): Boolean =
    lines.exists { line =>
      conservative || {
        val t = Matcher.Normalised.of(line).text
        words.exists(t.contains)
      }
    }

  override def toString: String = "Matcher(<redacted>)"

object Matcher:

  def apply(patterns: Seq[String]): Matcher =
    val forms = patterns.map(normalised).distinct
    val words = forms.flatMap(_.split(' ')).filter(_.length >= WordLength).distinct
    val wordless = forms.exists(p => !p.split(' ').exists(_.length >= WordLength))
    new Matcher(forms.filter(_.nonEmpty).toVector, words.toVector, wordless)

  /** The length of a word that `fragmentHit` looks for. */
  private val WordLength = 4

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

  private def occurrences(text: String, needle: String): Vector[Int] =
    val out = Vector.newBuilder[Int]
    var i = text.indexOf(needle)
    while i >= 0 do
      val end = i + needle.length
      val before = i == 0 || !Character.isLetterOrDigit(text.codePointBefore(i))
      val after = end == text.length || !Character.isLetterOrDigit(text.codePointAt(end))
      if before && after then out += i
      i = text.indexOf(needle, i + 1)
    out.result()

  private def merge(sorted: Vector[(Int, Int)]): Vector[(Int, Int)] =
    sorted.foldLeft(Vector.empty[(Int, Int)]) { (acc, span) =>
      acc.lastOption match
        case Some((s, e)) if span._1 <= e => acc.init :+ ((s, math.max(e, span._2)))
        case _                            => acc :+ span
    }

  /** A normalised text with, for each of its characters, the original range it came from. */
  private final class Normalised(val text: String, val starts: Array[Int], val ends: Array[Int])

  private object Normalised:
    private def isMark(cp: Int): Boolean =
      Character.getType(cp) match
        case Character.NON_SPACING_MARK | Character.ENCLOSING_MARK |
            Character.COMBINING_SPACING_MARK =>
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
      var i = 0
      while i < s.length do
        val from = i
        i += Character.charCount(s.codePointAt(i))
        while i < s.length && isMark(s.codePointAt(i)) do i += Character.charCount(s.codePointAt(i))
        Normalizer
          .normalize(s.substring(from, i), Normalizer.Form.NFKC)
          .toUpperCase(Locale.ROOT)
          .toLowerCase(Locale.ROOT)
          .codePoints
          .forEach { cp =>
            if Character.getType(cp) == Character.FORMAT || isMark(cp) then ()
            else if Character.isLetterOrDigit(cp) then
              LookAlikes.get(cp) match
                case Some(latin) => emit(latin, from, i)
                case None        => Character.toChars(cp).foreach(emit(_, from, i))
            else emit(' ', from, i)
          }
      if chars.nonEmpty && chars.last == ' ' then
        chars.dropRightInPlace(1); starts.dropRightInPlace(1); ends.dropRightInPlace(1)
      new Normalised(chars.mkString, starts.toArray, ends.toArray)
