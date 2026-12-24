package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec
import scala.util.matching.Regex

/** How often a pattern of `java.util.regex` may repeat. One that repeats the empty text a great
  * many times reads no character while it does, so the limit of a rule's time never stops it.
  */
private[rule] object Repetitions:

  /** The largest count, such as the 5 of `{2,5}`. */
  val MostTimes: Int = 1000

  /** The largest product of a count and the counts inside what it repeats. */
  val MostNested: Int = 100000

  private val Count: Regex = """\{([0-9]+)(?:,([0-9]*))?\}""".r

  /** Turns on the flag under which blanks and comments may stand inside a count. */
  private val Commented: Regex = """\(\?[a-zA-Z]*x""".r

  private val CountStart = '{'
  private val CountEnd = '}'

  private val QuoteStart = 'Q'
  private val QuoteEnd = "\\E"

  /** `\c` takes the character after it too. */
  private val Control = 'c'

  /** How a class of all but its characters starts. */
  private val Negated = "[^"

  /** The escapes that may name something in braces, as `\x{61}` does. */
  private val Braced = Set('x', 'p', 'P', 'N')

  private val EscapeLength = 2
  private val ControlLength = 3

  /** Why `pattern`, which `java.util.regex` compiles, repeats too often. `*` and `+` are no counts,
    * nor is what stands in a character class, in a quoted part or as an escape.
    */
  def refused(pattern: String): Option[String] =
    // The place after `mark`, looked for from `at`.
    def after(mark: String, at: Int): Int =
      val found = pattern.indexOf(mark, at)
      if found < 0 then pattern.length else found + mark.length

    def afterEscape(at: Int): Int =
      pattern.lift(at + 1) match
        case Some(QuoteStart) => after(QuoteEnd, at + EscapeLength)
        case Some(Control)    => at + ControlLength
        case Some(c) if Braced(c) && pattern.lift(at + EscapeLength).contains(CountStart) =>
          after(CountEnd.toString, at)
        case _ => at + EscapeLength

    // A `]` that stands first in a class is one of its characters.
    def insideClass(at: Int): Int =
      val first = if pattern.startsWith(Negated, at) then at + Negated.length else at + 1
      if pattern.lift(first).contains(']') then first + 1 else first

    @tailrec def afterClass(at: Int, depth: Int): Int =
      if depth == 0 || at >= pattern.length then at
      else
        pattern.charAt(at) match
          case '\\' => afterClass(afterEscape(at), depth)
          case '['  => afterClass(insideClass(at), depth + 1)
          case ']'  => afterClass(at + 1, depth - 1)
          case _    => afterClass(at + 1, depth)

    // `last` is how often the innermost part of what stands before `at` is repeated, `most` the
    // same for the whole open group, `outer` for the groups around it.
    @tailrec def from(at: Int, last: Long, most: Long, outer: List[Long]): Option[String] =
      if at >= pattern.length then None
      else
        pattern.charAt(at) match
          case '\\' => from(afterEscape(at), 1, most, outer)
          case '['  => from(afterClass(insideClass(at), 1), 1, most, outer)
          case '('  =>
            val rest = pattern.substring(at)
            if Commented.findPrefixOf(rest).isDefined && rest.contains(CountStart) then
              Some("has a `{` under the flag `x`, where a count cannot be told")
            else from(at + 1, 1, 1, most :: outer)
          case ')' =>
            outer match
              case around :: others => from(at + 1, most, math.max(most, around), others)
              case Nil              => from(at + 1, 1, most, Nil)
          case '*' | '+' | '?' => from(at + 1, last, most, outer)
          case CountStart      =>
            Count.findPrefixMatchOf(pattern.substring(at)) match
              case None        => from(at + 1, 1, most, outer)
              case Some(count) =>
                val times = largest(count)
                val nested = last * times.min(MostTimes).toLong
                if times > MostTimes then
                  Some(s"repeats something more than ${MostTimes.toString} times")
                else if nested > MostNested then
                  Some(
                    "has counts inside each other that come to more than " +
                      s"${MostNested.toString} times"
                  )
                else from(at + count.end, nested, math.max(most, nested), outer)
          case _ => from(at + 1, 1, most, outer)

    from(0, 1, 1, Nil)

  /** The larger number of a count, at least 1. */
  private def largest(count: Regex.Match): BigInt =
    count.subgroups
      .flatMap(Option(_))
      .filter(_.nonEmpty)
      .map(BigInt(_))
      .foldLeft(BigInt(1))(_ max _)
