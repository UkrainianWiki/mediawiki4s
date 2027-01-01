package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec
import scala.util.matching.Regex

/** How much a pattern of `java.util.regex` may try without reading a character. The limit of a
  * rule's time counts what is read, so it never stops a pattern that repeats the empty text a great
  * many times, or that tries many parts that may match nothing in every combination.
  */
private[rule] object Repetitions:

  /** The largest count, such as the 5 of `{2,5}`. */
  val MostTimes: Int = 1000

  /** The largest product of a count and the counts inside what it repeats. */
  val MostNested: Int = 100000

  /** The most ways of matching nothing that may stand in a pattern: one for each alternative of a
    * group that may match nothing, one more when that group, a boundary or a back-reference has a
    * quantifier, all of them as often as a count around them says.
    */
  val MostEmpty: Int = 20

  private val Count: Regex = """\{([0-9]+)(?:,([0-9]*))?\}""".r

  /** What a group starts with: flags alone, whose group is no part of the pattern; or `(` and what
    * says of which kind it is.
    */
  private val FlagsAlone: Regex = """\(\?([a-zA-Z-]*)\)""".r
  private val Start: Regex = """\((?:\?(?:<?[=!]|>|<[a-zA-Z][a-zA-Z0-9]*>|([a-zA-Z-]*):))?""".r

  private val Lookarounds = Set("(?=", "(?!", "(?<=", "(?<!")

  /** The flag under which blanks and comments may stand inside a count and before a quantifier. */
  private val Comments = 'x'

  /** The escapes that read no character: boundaries, and what a group matched, maybe nothing. */
  private val Empty = "bBAGzZk".toSet ++ ('1' to '9')

  /** The part of a pattern that a quantifier would repeat.
    *
    * @param times
    *   how often its innermost part is repeated by counts
    * @param ways
    *   its ways of matching nothing, as [[MostEmpty]] counts them
    * @param empty
    *   whether it may match nothing
    */
  private final case class Part(times: Long, ways: Long, empty: Boolean):

    /** The part with a quantifier of at most `most` times, 1 for one that is no count. */
    def repeated(most: Long, optional: Boolean): Part =
      Part(times * most, (ways + (if empty then 1 else 0)) * most, empty || optional)

  private val Character = Part(1, 0, false)
  private val Nothing = Part(1, 0, true)

  /** A group that is open.
    *
    * @param empties
    *   how many of its alternatives before this one may match nothing
    * @param empty
    *   whether what this alternative has so far may match nothing
    */
  private final case class Open(
      times: Long,
      ways: Long,
      empties: Int,
      empty: Boolean,
      lookaround: Boolean
  ):
    def and(part: Part): Open =
      copy(
        times = math.max(times, part.times),
        ways = ways + part.ways,
        empty = empty && part.empty
      )

    def alternative: Open = copy(empties = empties + (if empty then 1 else 0), empty = true)

    def closed: Part =
      val all = alternative
      Part(times, ways + all.empties, lookaround || all.empties > 0)

  private def open(lookaround: Boolean): Open = Open(1, 0, 0, true, lookaround)

  /** Why `pattern`, which `java.util.regex` compiles, may try too much. What stands in a character
    * class, in a quoted part or as an escape is no count and no group.
    */
  def refused(pattern: String): Option[String] =
    val text = RegexText(pattern)

    // `last` is the part right before `at`, which the group it is in does not have yet.
    @tailrec def from(at: Int, last: Part, group: Open, around: List[Open]): Option[String] =
      if last.times > MostNested then
        Some(s"has counts inside each other that come to more than ${MostNested.toString} times")
      else if group.and(last).ways > MostEmpty then
        Some(s"has more than ${MostEmpty.toString} ways of matching nothing")
      else if at >= pattern.length then None
      else
        pattern.charAt(at) match
          case '\\' =>
            val end = text.afterEscape(at)
            val nothing = pattern.lift(at + 1).exists(Empty) ||
              pattern.startsWith(RegexText.EmptyQuote, at)
            from(end, if nothing then Nothing else Character, group.and(last), around)
          case '['       => from(text.afterClass(at), Character, group.and(last), around)
          case '^' | '$' => from(at + 1, Nothing, group.and(last), around)
          case '|'       => from(at + 1, Nothing, group.and(last).alternative, around)
          case '('       =>
            val rest = pattern.substring(at)
            val alone = FlagsAlone.findPrefixMatchOf(rest)
            val start = alone.orElse(Start.findPrefixMatchOf(rest))
            val head = start.fold("(")(_.matched)
            val flags = start.flatMap(found => Option(found.group(1))).getOrElse("")
            if flags.takeWhile(_ != '-').contains(Comments) then
              Some("has the flag `x`, under which its counts and quantifiers cannot be told")
            else if alone.isDefined then from(at + head.length, Nothing, group.and(last), around)
            else
              from(
                at + head.length,
                Nothing,
                open(Lookarounds(head)),
                group.and(last) :: around
              )
          case ')' =>
            around match
              case outer :: others => from(at + 1, group.and(last).closed, outer, others)
              case Nil             => from(at + 1, Character, group.and(last), Nil)
          case '*' | '?' => from(modified(pattern, at + 1), last.repeated(1, true), group, around)
          case '+'       => from(modified(pattern, at + 1), last.repeated(1, false), group, around)
          case '{'       =>
            Count.findPrefixMatchOf(pattern.substring(at)) match
              case None        => from(at + 1, Character, group.and(last), around)
              case Some(count) =>
                val numbers = count.subgroups.flatMap(Option(_)).filter(_.nonEmpty).map(BigInt(_))
                if numbers.exists(_ > MostTimes) then
                  Some(s"repeats something more than ${MostTimes.toString} times")
                else
                  val most = math.max(numbers.max.toLong, 1)
                  val end = modified(pattern, at + count.end)
                  from(end, last.repeated(most, numbers.contains(BigInt(0))), group, around)
          case _ => from(at + 1, Character, group.and(last), around)

    from(0, Nothing, open(false), Nil)

  /** The place after the `?` or `+` that may say how a quantifier before `at` goes on. */
  private def modified(pattern: String, at: Int): Int =
    if pattern.lift(at).exists(c => c == '?' || c == '+') then at + 1 else at
