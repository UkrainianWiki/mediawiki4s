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

  private val Comment = "#"
  private val Iri = "<"
  private val LongQuotes = Vector("\"\"\"", "'''")

  /** The strings of the file, each as Jena reads it, with its line. */
  private val strings: Vector[(String, Int)] =
    tokens
      .filterNot(token => token.matched.startsWith(Comment) || token.matched.startsWith(Iri))
      .map { token =>
        val found = token.matched
        val quotes = LongQuotes.find(found.startsWith).fold(1)(_.length)
        RuleSource.unescaped(found.drop(quotes).dropRight(quotes)) -> line(token.start)
      }

  /** The IRIs of the file as written, without their brackets, with their lines. */
  val iris: Vector[(String, Int)] =
    tokens
      .filter(_.matched.startsWith(Iri))
      .map(token => token.matched.drop(1).dropRight(1) -> line(token.start))

  private def tokens: Vector[Regex.Match] = Token.findAllMatchIn(text).toVector

  private def line(at: Int): Int = text.take(at).count(_ == '\n') + 1

  /** The line of the string `value` when it stands on one line only. */
  def textLine(value: String): Option[Int] =
    strings.collect { case (`value`, line) => line }.distinct match
      case Vector(line) => Some(line)
      case _            => None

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

  /** The line of the first `word`: for what is refused wherever it stands. A prefixed name is also
    * found where it is written as a whole IRI, here and in [[only]].
    */
  def first(word: String): Option[Int] = places(word).minOption

  /** The line of `word` when all of it is on one line: for a word that may also stand where it is
    * right.
    */
  def only(word: String): Option[Int] = one(places(word))

  /** The one line that matches `regex`. */
  def onlyOf(regex: Pattern): Option[Int] = one(found(regex))

  private def one(lines: Vector[Int]): Option[Int] =
    lines.distinct match
      case Vector(line) => Some(line)
      case _            => None

  private def places(word: String): Vector[Int] =
    (word +: RuleVocabulary.whole(word).toVector).flatMap(spelling => found(pattern(spelling)))

  private def found(regex: Pattern): Vector[Int] =
    code.zipWithIndex.collect {
      case (line, at) if regex.matcher(line).find() => at + 1
    }

  /** The first line that names the property `id`, outside comments and strings. */
  def property(id: String): Option[Int] = first(s"wdt:$id")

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
    val written = word.split(" ").map(Pattern.quote).mkString("\\s+")
    Pattern.compile(before + written + after, flags)

private[rule] object RuleSource:

  /** What a backslash and a letter write in a string; any other character stands for itself. */
  private val Escaped = Map('t' -> '\t', 'b' -> '\b', 'n' -> '\n', 'r' -> '\r', 'f' -> '\f')

  private val Escape: Regex = """(?s)\\(.)""".r

  /** The text that a string of a rule writes; it has no `\u` escape ([[RuleParser]]). */
  private def unescaped(written: String): String =
    Escape.replaceAllIn(
      written,
      found =>
        val letter = found.group(1).charAt(0)
        Regex.quoteReplacement(Escaped.getOrElse(letter, letter).toString)
    )
