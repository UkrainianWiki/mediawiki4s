package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.util.regex.Matcher

/** Reads the token lists of mwparserfromhell's tests, which are Python:
  * `[Text(text="a"), HeadingStart(level=2), …]`.
  */
object PythonTokens:

  /** A token by its `name`, with its arguments as texts: `True` is `"True"`, `2` is `"2"`. */
  final case class Token(name: String, arguments: Map[String, String]):

    def argument(key: String): Option[String] = arguments.get(key)

    def text(key: String): String = arguments.getOrElse(key, "")

    def flag(key: String): Boolean = argument(key).contains("True")

  def read(list: String): Vector[Token] =
    val between = TokenPattern.replaceAllIn(list, "")
    require(between.forall("[, ]".contains(_)), s"not only tokens: $between")
    TokenPattern
      .findAllMatchIn(list)
      .map(token => Token(token.group("name"), arguments(token.group("arguments"))))
      .toVector

  private def arguments(list: String): Map[String, String] =
    ArgumentPattern
      .findAllMatchIn(list)
      .map(argument => argument.group("key") -> value(argument.group("value")))
      .toMap

  private def value(written: String): String =
    if written.startsWith("\"") || written.startsWith("'") then
      unescaped(written.substring(1, written.length - 1))
    else written

  /** The text that a Python string means, without its quotes. */
  def unescaped(text: String): String =
    Escape.replaceAllIn(
      text,
      escape =>
        Matcher.quoteReplacement(
          escape.group(1) match
            case "n"                        => "\n"
            case "t"                        => "\t"
            case mark @ ("\\" | "\"" | "'") => mark
            case code if code.length > 1    =>
              Character.toString(Integer.parseInt(code.drop(1), Hexadecimal))
            case other => sys.error(s"an unknown escape: \\$other")
        )
    )

  private val Hexadecimal = 16

  private val Escape = """(?s)\\(x[0-9a-fA-F]{2}|u[0-9a-fA-F]{4}|.)""".r

  private val Value = """"[^"\\]*+(?:\\.[^"\\]*+)*+"|'[^'\\]*+(?:\\.[^'\\]*+)*+'|\w++"""
  private val Argument = s"""(?<key>\\w++)=(?<value>$Value)"""
  private val ArgumentPattern = Argument.r
  private val TokenPattern =
    s"""(?<name>\\w++)\\((?<arguments>(?:\\w++=(?:$Value)(?:, )?)*+)\\)""".r
