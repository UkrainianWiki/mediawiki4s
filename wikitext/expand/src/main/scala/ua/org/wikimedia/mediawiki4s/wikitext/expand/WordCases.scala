package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Pattern

import WordCases.{Changed, Rule}

/** The rules by which a language puts words in its cases (`Language::convertGrammar`), by the names
  * of the cases.
  *
  * @param isCode
  *   whether MediaWiki has a program for the language in place of rules
  */
final private[expand] class WordCases(rules: Map[String, Vector[Rule]], isCode: Boolean):

  /** `word` in the case `name`, by the first of its rules that is for such a word. */
  def inCase(word: String, name: String): Changed =
    if isCode then Changed.NotHere
    else
      val found = rules.getOrElse(name, Vector.empty).iterator.flatMap(_.changed(word)).nextOption()
      Changed.To(found.getOrElse(word))

private[expand] object WordCases:

  /** What becomes of a word: some languages are not for these rules. */
  enum Changed:
    case To(word: String)
    case NotHere

  final class Rule(pattern: Pattern, to: String):
    def changed(word: String): Option[String] =
      val matcher = pattern.matcher(word)
      Option.when(matcher.find())(matcher.replaceAll(to))

  /** A letter is one of any language, and only `\n` ends a line, as in PHP's patterns. */
  private val Flags = Pattern.UNICODE_CHARACTER_CLASS | Pattern.UNIX_LINES

  /** `pattern` so that it reads a long text once. What begins with any characters begins where a
    * line does, or nowhere, and need not be looked for at each character; and of the spaces of a
    * line the first will do.
    */
  private def readOnce(pattern: String): String =
    val once = pattern.replace("^(.* .*", "^([^ \\n]* .*")
    if once.startsWith("(.+") then s"(?:^|(?<=\\n))$once" else once

  /** What stands for the pattern of a case that is another name of one. */
  private val SameAs = "="

  /** The case, a pattern and what stands for what it finds. */
  private val TextsOfRule = 3

  /** Reads what [[RulesTable]] has, three texts for each rule: the case, a pattern and what stands
    * for what it finds.
    */
  def read(texts: Vector[String], isCode: Boolean): WordCases =
    val lines = texts
      .grouped(TextsOfRule)
      .toVector
      .collect:
        case Vector(name, pattern, to) => (name, pattern, to)
    val (others, own) = lines.partition((_, pattern, _) => pattern == SameAs)
    val rules = own.groupMap((name, _, _) => name): (_, pattern, to) =>
      Rule(Pattern.compile(readOnce(pattern), Flags), to)
    WordCases(rules ++ others.flatMap((name, _, of) => rules.get(of).map(name -> _)), isCode)
