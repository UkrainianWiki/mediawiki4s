package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.Escapes

/** The value of `style` as MediaWiki lets it through (`Sanitizer::checkCss`). */
private[lua] object StyleText:

  /** `value` with its codes read and its comments as blanks, or a comment that tells why not;
    * `None` for one that would take long.
    */
  def checked(value: String): Option[String] = Option.when(value.length <= Longest)(read(value))

  val Longest: Int = 10000

  private def read(value: String): String =
    val read = withoutComments(withoutEscapes(Escapes.referencesDecoded(value)))
    if Control.findFirstIn(read).isDefined then "/* invalid control char */"
    else if Insecure.findFirstIn(read).isDefined then "/* insecure input */"
    else read

  /** `\75 rl` as `url`. */
  private def withoutEscapes(value: String): String =
    Escape.replaceAllIn(
      value,
      escape =>
        def group(name: String) = Option(escape.group(name))
        val character = group("line")
          .map(_ => "")
          .orElse(group("code").map(code => Escapes.referencesDecoded(s"&#x$code;")))
          .orElse(group("sign"))
          .getOrElse("\\")
        Regex.quoteReplacement(
          if Quoted.contains(character) then s"\\${character.head.toInt.toHexString} "
          else character
        )
    )

  private def withoutComments(value: String): String =
    if OneComment.matches(value) then value
    else
      val rest = Comment.replaceAllIn(value, " ")
      val open = rest.indexOf("/*")
      if open < 0 then rest else rest.substring(0, open)

  /** A line that goes on, a character by its number, or one that means nothing special; at the end
    * of the text none of them.
    */
  private val Escape =
    "\\\\(?:(?<line>\n|\r\n|\r|\f)|(?<code>[0-9A-Fa-f]{1,6})[ \t\r\n\f]?|(?<sign>[^\n])|)".r

  /** These stay codes. */
  private val Quoted = Set("\n", "\"", "'", "\\")

  private val OneComment = "\\s*/\\*[^*\\\\/]*\\*/\\s*".r
  private val Comment = "(?s)/\\*.*?\\*/".r
  private val Control = "[\\x00-\\x08\\x0b\\x0e-\\x1f\\x7f\\ufffd]".r

  // MediaWiki has `[\s,]+url` at the end, which finds the same and takes far longer
  private val Insecure =
    ("(?i)expression|accelerator\\s*:|-o-link\\s*:|-o-link-source\\s*:|-o-replace\\s*:|url\\s*\\(|" +
      "src\\s*\\(|image\\s*\\(|image-set\\s*\\(|attr\\s*\\([^)]+[\\s,]url").r
