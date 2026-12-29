package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import java.lang.StringBuilder as Written
import java.util.regex.Matcher

import scala.annotation.tailrec
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.{CharacterReferences, Escapes}

/** Lets through only the styles that load nothing and run nothing. */
private[wikitext] object StyleFilter:

  /** `css`, or a comment that says why it is not let through (`Sanitizer::checkCss`). */
  def checked(css: String): String =
    val normal = normalized(css)
    if normal.exists(isControl) || normal.contains(Escapes.Unreadable) then
      "/* invalid control char */"
    else if Insecure.findFirstIn(normal).isDefined || hasAddressOfAttribute(normal) then
      "/* insecure input */"
    else normal

  private def isControl(char: Char): Boolean =
    (char < ' ' && !"\t\n\f\r".contains(char)) || char == '\u007f'

  private val Insecure =
    ("(?i)expression|accelerator\\s*+:|-o-link\\s*+:|-o-link-source\\s*+:|-o-replace\\s*+:" +
      "|url\\s*+\\(|src\\s*+\\(|image\\s*+\\(|image-set\\s*+\\(").r

  /** Whether `attr(…)` has a blank or a comma and then `url`, with something before them. */
  private def hasAddressOfAttribute(css: String): Boolean =
    css.contains('(') && css
      .split(')')
      .exists: piece =>
        AttributeCall
          .findFirstMatchIn(piece)
          .exists(call => Address.findFirstIn(piece.substring(call.end)).isDefined)

  private val AttributeCall = "(?i)attr\\s*+\\(".r
  private val Address = "(?i)(?s:.)[\\s,]url".r

  /** `css` without codes, escapes and comments (`Sanitizer::normalizeCss`). */
  private def normalized(css: String): String =
    val plain = unescaped(CharacterReferences.decoded(css))
    if plain.indexOf(Open) < 0 || OnlyComment.matches(plain) then plain
    else
      val open = withoutComments(plain)
      val left = open.indexOf(Open)
      if left < 0 then open else open.substring(0, left)

  private val OnlyComment = "\\s*+/\\*[^*/]*+\\*/\\s*+".r

  private val Open = "/*"
  private val Close = "*/"

  /** `css` with each comment that is closed as a blank. */
  private def withoutComments(css: String): String =
    @tailrec def from(copied: Int, at: Int, out: Written): String =
      val open = css.indexOf(Open, at)
      val stray = css.indexOf(Close, at)
      // An end without a beginning is passed over whole: `*/*` begins no comment.
      if open >= 0 && stray >= 0 && stray < open then from(copied, stray + Close.length, out)
      else
        val close = if open < 0 then -1 else css.indexOf(Close, open + Open.length)
        if close < 0 then out.append(css, copied, css.length).toString
        else
          val next = close + Close.length
          from(next, next, out.append(css, copied, open).append(' '))
    from(0, 0, Written(css.length))

  /** `css` with its escapes read: `\65` is `e`. */
  private def unescaped(css: String): String =
    if css.indexOf('\\') < 0 then css
    else Escape.replaceAllIn(css, found => Matcher.quoteReplacement(meaning(found)))

  private val Escape =
    "(?s)\\\\(?:(\\n|\\r\\n|\\r|\\f)|([0-9A-Fa-f]{1,6})[ \\t\\r\\n\\f]?|(.)|)".r

  private def meaning(escape: Regex.Match): String =
    val char = escape match
      case Escape(line, _, _) if Option(line).isDefined     => ""
      case Escape(_, digits, _) if Option(digits).isDefined =>
        CharacterReferences.decoded(s"&#x$digits;")
      case Escape(_, _, itself) => Option(itself).getOrElse("\\")
    char match
      case "\n" | "\"" | "'" | "\\" => s"\\${char.head.toInt.toHexString} "
      case _                        => char
