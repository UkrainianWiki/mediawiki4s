package ua.org.wikimedia.mediawiki4s.wikitext.api

import scala.util.matching.Regex

/** Writes the words of links that have none after their `|` (`Parser::pstPass2`): `[[A (b)|]]` is
  * kept as `[[A (b)|A]]`. MediaWiki finds them by expressions that try each way to divide a link;
  * here each link is read a fixed number of times, however long it is.
  */
private[api] object PipeWords:

  /** `text`, which stands on the page `name`, its title without the namespace. */
  def written(text: String, name: String): String =
    val withWords = WithoutWords.replaceAllIn(
      text,
      link => Regex.quoteReplacement(s"[[${link.group(1)}|${wordsOf(link.group(1))}]]")
    )
    if !withWords.contains("[[|") then withWords
    else
      val (before, after) = name match
        case PageInBrackets(prefix, end) => (prefix, end)
        case PageWithComma(prefix, end)  => (prefix, end)
        case _                           => ("", "")
      OnlyWords.replaceAllIn(
        withWords,
        link =>
          val words = link.group(1)
          val whole =
            if before.isEmpty && after.isEmpty then s"[[$words]]"
            else s"[[$before$words$after|$words]]"
          Regex.quoteReplacement(whole)
      )

  /** What of `target` is shown: neither its namespace nor what stands in brackets at its end, else
    * nor what follows a comma.
    */
  private def wordsOf(target: String): String =
    val rests = withoutPrefix(target)
    rests
      .flatMap(rest => inBrackets(rest, '(', ')'))
      .headOption
      .orElse(rests.flatMap(rest => inBrackets(rest, '（', '）')).headOption)
      .orElse(rests.find(_.nonEmpty).map(beforeComma))
      .getOrElse(target)

  /** What may follow the namespace in `target`, the likeliest first. */
  private def withoutPrefix(target: String): Vector[String] =
    val start = if target.startsWith(":") then 1 else 0
    val end = target.indexWhere(char => !isOfName(char), start)
    val named = Option.when(end > start && target(end) == ':')(target.substring(end + 1))
    named.toVector ++ Option.when(start > 0)(target.substring(start)) :+ target

  /** What stands before the first bracket of `rest`, when it ends with one that closes. */
  private def inBrackets(rest: String, open: Char, close: Char): Option[String] =
    val bracket = rest.indexOf(open.toInt, 1)
    Option.when(bracket > 0 && bracket + 1 < rest.length - 1 && rest.last == close):
      rest.substring(0, withSpace(rest, bracket))

  /** What stands before the first bracket that closes at the end or at a comma, or before a comma,
    * whichever is first; all of `rest` without them.
    */
  private def beforeComma(rest: String): String =
    def isComma(at: Int) =
      Commas.exists(comma => rest.startsWith(comma, at) && at + comma.length < rest.length)
    val closing = rest.indices.reverseIterator.find: at =>
      rest(at) == ')' && (at == rest.length - 1 || isComma(at + 1))
    val bracket = Some(rest.indexOf('('.toInt, 1))
      .filter(open => open > 0 && closing.exists(_ > open + 1))
      .map(withSpace(rest, _))
    val end = (rest.indices.drop(1).find(isComma) ++ bracket).minOption
    end.fold(rest)(rest.substring(0, _))

  /** The place of the bracket at `at`, or of the space before it when something precedes that. */
  private def withSpace(rest: String, at: Int): Int =
    if at > 1 && rest(at - 1) == ' ' then at - 1 else at

  private val Commas = Vector(", ", "，", "، ")

  private val FirstOfOtherLetters = '\u0080'

  /** Whether `char` may stand in the name of a namespace. */
  private def isOfName(char: Char): Boolean =
    char >= FirstOfOtherLetters || char == ' ' || char == '_' || char == '-' ||
      (char >= '0' && char <= '9') || (char >= 'A' && char <= 'Z') || (char >= 'a' && char <= 'z')

  // `Any` may stand in a title, `Prefix` in the name of a namespace.
  private val Any = """[ %!"$&'()*,\-./0-9:;=?@A-Z\\^_`a-z~+\x{80}-\x{10ffff}]"""
  private val Prefix = """[ _0-9A-Za-z\x{80}-\x{10ffff}-]"""

  private val WithoutWords = s"""\\[\\[($Any++)\\|]]""".r
  private val OnlyWords = s"""\\[\\[\\|($Any++)]]""".r

  // Titles are short, so these need no care.
  private val PageInBrackets = s"""($Prefix+:|)$Any+?( \\($Any+\\))""".r
  private val PageWithComma = s"""($Prefix+:|)$Any+?(, $Any+|)""".r
