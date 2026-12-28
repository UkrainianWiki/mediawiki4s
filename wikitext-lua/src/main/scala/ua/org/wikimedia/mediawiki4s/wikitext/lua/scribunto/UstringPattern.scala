package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.collection.mutable
import scala.util.control.NoStackTrace

/** A pattern of `mw.ustring`, read once. It is no pattern of `string`: Scribunto makes a regular
  * expression of it (`patternToRegex` of `UstringLibrary.php`), and so it reads some otherwise and
  * has errors of its own.
  *
  * @param isPlace
  *   for each capture whether it gives its place and no text
  */
private[lua] final class UstringPattern(
    val items: Array[UstringPattern.Item],
    val isPlace: Vector[Boolean]
)

private[lua] object UstringPattern:

  enum Repeat:
    case Once, Optional, Most, Some, Fewest

  enum Item:
    case One(set: CharacterSet, repeat: Repeat)

    /** A repeat that gives nothing back ([[KeptRepeats]]). */
    case Kept(set: CharacterSet, repeat: Repeat)
    case Open(capture: Int)
    case Close(capture: Int)
    case Again(capture: Int)
    case Balanced(open: Int, close: Int)

    /** `atEnds` tells whether the set has the character 0, which stands for the ends of the text.
      */
    case Frontier(set: CharacterSet, atEnds: Boolean)
    case Start
    case End

  final class Malformed(message: String) extends RuntimeException(message) with NoStackTrace

  /** Throws [[Malformed]] for one that is none. `hasStart` is whether a `^` at its start stands for
    * the start of the text.
    */
  def read(pattern: String, hasStart: Boolean): UstringPattern =
    UstringPatternReader(pattern.codePoints.toArray, hasStart).read()

private final class UstringPatternReader(pattern: Array[Int], hasStart: Boolean):
  import UstringPattern.*
  import UstringPatternReader.*

  private val items = mutable.ArrayBuffer.empty[Item]

  /** For each capture its place in the pattern and whether it is empty. */
  private val captures = mutable.ArrayBuffer.empty[(Int, Boolean)]
  private val opened = mutable.Stack.empty[Int]

  // scalafix:off DisableSyntax.var
  private var at = 0
  // scalafix:on DisableSyntax.var

  def read(): UstringPattern =
    while at < pattern.length do
      val from = at
      at += 1
      readItem(pattern(from), from)
    opened.lastOption.foreach: capture =>
      val (place, _) = captures(capture)
      fail(s"Unclosed capture beginning at pattern character $place")
    UstringPattern(KeptRepeats.mark(items.toArray), captures.map((_, isEmpty) => isEmpty).toVector)

  private def fail(message: String): Nothing = throw Malformed(message)

  private def has(index: Int, letter: Char): Boolean =
    index < pattern.length && pattern(index) == letter

  private def readItem(letter: Int, from: Int): Unit = letter match
    case '^' if hasStart && from == 0 => items += Item.Start
    // Not at the start it can be repeated
    case '^' if from == 0            => items += once(CharacterSet.Single(letter))
    case '$' if at == pattern.length => items += Item.End
    case '('                         => open(from)
    case ')'                         => close(from)
    case '%'                         => escaped(from)
    case '['                         => repeated(set(from))
    case ']' => fail(s"Unmatched close-bracket at pattern character ${from + 1}")
    case '.' => repeated(CharacterSet.All)
    case _   => repeated(CharacterSet.Single(letter))

  private def once(set: CharacterSet): Item = Item.One(set, Repeat.Once)

  /** `set` with the sign after it that repeats it. */
  private def repeated(set: CharacterSet): Unit =
    val repeat =
      if at < pattern.length then Repeats.getOrElse(pattern(at), Repeat.Once) else Repeat.Once
    if repeat != Repeat.Once then at += 1
    items += Item.One(set, repeat)

  private def open(from: Int): Unit =
    if at >= pattern.length then fail(s"Unmatched open-paren at pattern character ${from + 1}")
    if opened.size >= MostOpened then
      fail(s"Parentheses are too deeply nested at pattern character ${from + 1}")
    opened.push(captures.size)
    items += Item.Open(captures.size)
    captures += (from + 1) -> has(at, ')')

  private def close(from: Int): Unit =
    if opened.isEmpty then fail(s"Unmatched close-paren at pattern character ${from + 1}")
    items += Item.Close(opened.pop())

  private def escaped(from: Int): Unit =
    if at >= pattern.length then fail("malformed pattern (ends with '%')")
    val letter = pattern(at)
    val digits = if letter == 'z' then octalDigits(at + 1) else 0
    at += 1
    CharacterSet.named(letter) match
      case Some(_) if digits > 0 =>
        at += digits
        repeated(CharacterSet.Single(octal(at - digits, at)))
      case Some(set) => repeated(set)
      case None      =>
        letter match
          case 'b' =>
            if at + 1 >= pattern.length then
              fail("malformed pattern (missing arguments to \\'%b\\')")
            items += Item.Balanced(pattern(at), pattern(at + 1))
            at += Pair
          case 'f' =>
            if !has(at, '[') then
              fail(s"missing '[' after %f in pattern at pattern character ${from + 1}")
            at += 1
            val found = set(at - 1)
            items += Item.Frontier(found, found.has(0))
          case digit if digit >= '0' && digit <= '9' =>
            val capture = digit - '1'
            if capture < 0 || capture >= captures.size || opened.contains(capture) then
              fail(
                s"invalid capture index %${digit - '0'} at pattern character ${from + 1}"
              )
            items += Item.Again(capture)
          case _ => repeated(CharacterSet.Single(letter))

  /** How many digits belong to a `%z` before `from`: Scribunto makes `\0` of it, and PCRE reads up
    * to two more octal digits after that as a part of the same number.
    */
  private def octalDigits(from: Int): Int =
    pattern.iterator
      .slice(from, from + Pair)
      .takeWhile(digit => digit >= '0' && digit < '0' + Octal)
      .size

  private def octal(from: Int, until: Int): Int =
    (from until until).foldLeft(0)((all, index) => all * Octal + pattern(index) - '0')

  /** Whether a range begins at `index` in a set. */
  private def isRange(index: Int): Boolean =
    has(index + 1, '-') && index + Pair < pattern.length && !has(index + Pair, ']') &&
      !has(index + Pair, '%')

  /** The part of a set at a `%z` that `count` digits come after; the last may begin a range. */
  private def zero(count: Int): CharacterSet =
    val first = at + 1
    at += count
    if !isRange(at) then CharacterSet.Single(octal(first, at + 1))
    else
      val (digit, last) = (pattern(at), pattern(at + Pair))
      at += Pair
      if digit <= last then CharacterSet.Span(octal(first, first + count), last)
      else CharacterSet.Single(octal(first, first + count - 1))

  /** The set whose bracket is at `from`. */
  private def set(from: Int): CharacterSet =
    val isNot = has(at, '^')
    if isNot then at += 1
    val first = at
    val parts = Vector.newBuilder[CharacterSet]
    while at < pattern.length && (at == first || pattern(at) != ']') do
      val letter = pattern(at)
      if letter == '%' then
        at += 1
        if at < pattern.length then
          val digits = if has(at, 'z') then octalDigits(at + 1) else 0
          parts += (if digits > 0 then zero(digits) else partOf(pattern(at)))
      else if isRange(at) then
        val last = pattern(at + Pair)
        if letter <= last then parts += CharacterSet.Span(letter, last)
        at += Pair
      else parts += CharacterSet.Single(letter)
      at += 1
    if at >= pattern.length then
      fail(
        "Missing close-bracket for character set beginning at pattern character " +
          (from + 1)
      )
    val isSingle = !isNot && at == first + 1
    at += 1
    if isSingle then CharacterSet.Single(pattern(first)) else CharacterSet.of(parts.result(), isNot)

  private def partOf(letter: Int): CharacterSet =
    CharacterSet.named(letter).getOrElse(CharacterSet.Single(letter))

private object UstringPatternReader:
  import UstringPattern.Repeat

  private val Repeats: Map[Int, Repeat] =
    Map('*' -> Repeat.Most, '+' -> Repeat.Some, '?' -> Repeat.Optional, '-' -> Repeat.Fewest)
      .map((sign, repeat) => sign.toInt -> repeat)

  private val MostOpened = 100
  private val Octal = 8

  /** The two characters of `%bxy`, or from the first of a range to its last. */
  private val Pair = 2
