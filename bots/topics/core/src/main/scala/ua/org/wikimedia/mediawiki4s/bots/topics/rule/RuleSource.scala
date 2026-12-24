package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.regex.Pattern

import scala.util.matching.Regex

/** The text of a rule's file, for the line of a word of it. A word is looked for outside comments
  * and strings.
  */
private[rule] final class RuleSource(val text: String):

  // Comments and strings blanked, line breaks kept. IRIs are matched too, so that a `#` in one is
  // no comment, and stay.
  private val Token: Regex =
    ("""#[^\n]*+|<[^<>"{}|^`\\\x00-\x20]*+>""" +
      "|\"\"\"(?:\"{0,2}(?:[^\"\\\\]|\\\\.))*+\"\"\"|'''(?:'{0,2}(?:[^'\\\\]|\\\\.))*+'''" +
      "|\"(?:[^\"\\\\\\n]|\\\\.)*+\"|'(?:[^'\\\\\\n]|\\\\.)*+'").r

  private val code: Vector[String] =
    Token
      .replaceAllIn(
        text,
        found =>
          val token = found.matched
          val kept = if token.startsWith("<") then token else token.replaceAll("[^\n]", " ")
          Regex.quoteReplacement(kept)
      )
      .split("\n", -1)
      .toVector

  /** The number of lines of the file, a final line break not counted. */
  val lines: Int = math.max(1, text.stripSuffix("\n").count(_ == '\n') + 1)

  /** The line of the first `word`: for what is refused wherever it stands. */
  def first(word: String): Option[Int] = found(pattern(word)).headOption

  /** The line of `word` when all of it is on one line: for a word that may also stand where it is
    * right.
    */
  def only(word: String): Option[Int] = onlyOf(pattern(word))

  /** The one line that matches `regex`. */
  def onlyOf(regex: Pattern): Option[Int] =
    found(regex).distinct match
      case Vector(line) => Some(line)
      case _            => None

  private def found(regex: Pattern): Vector[Int] =
    code.zipWithIndex.collect {
      case (line, at) if regex.matcher(line).find() => at + 1
    }

  // A word does not stand inside a longer one. A variable or a prefixed name is matched as
  // written, a keyword in any case.
  private def pattern(word: String): Pattern =
    val named = "(?<![\\w:?$])"
    val before = if word.headOption.exists(c => c.isLetterOrDigit || c == '?') then named else ""
    val after = if word.lastOption.exists(_.isLetterOrDigit) then "(?![\\w:])" else ""
    val exact = word.startsWith("?") || word.contains(':')
    val flags =
      if exact then Pattern.UNICODE_CHARACTER_CLASS
      else Pattern.UNICODE_CHARACTER_CLASS | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    Pattern.compile(before + Pattern.quote(word) + after, flags)
