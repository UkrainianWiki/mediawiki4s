package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.lang.StringBuilder as Written
import java.util.Arrays

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes.lowered
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.CssKind.*

/** The tokens of a style sheet, the last one its end, and what could not be read, each with the
  * number of the token at which it was found.
  */
final private[styles] case class CssTokens(
    tokens: Vector[CssToken],
    errors: Vector[(Int, StyleError)]
)

/** Cuts a style sheet into tokens as the standard says and css-sanitizer does it
  * (`DataSourceTokenizer`).
  */
private[styles] object CssTokens:

  def of(css: String): CssTokens = Reader(chars(css)).all

  /** The characters as they are read: no NUL and one kind of line end. */
  private def chars(css: String): Array[Int] =
    css
      .replace("\r\n", "\n")
      .codePoints
      .map:
        case '\r' | '\f'                                              => '\n'
        case 0                                                        => Unreadable
        case char if char <= Char.MaxValue && char.toChar.isSurrogate => Unreadable
        case char                                                     => char
      .toArray

  private val Unreadable = 0xfffd
  private val EndOfSheet = -1
  private val MostHexDigits = 6
  private val HexRadix = 16
  private val FirstOther = 0x80

  def isHex(char: Int): Boolean =
    isDigit(char) || (char >= 'a' && char <= 'f') || (char >= 'A' && char <= 'F')

  def isNameChar(char: Int): Boolean = isNameStart(char) || isDigit(char) || char == '-'

  private def isNameStart(char: Int): Boolean =
    (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z') || char == '_' ||
      char >= FirstOther

  private def isDigit(char: Int): Boolean = char >= '0' && char <= '9'
  private def isSpace(char: Int): Boolean = char == ' ' || char == '\n' || char == '\t'

  private def isUnprintable(char: Int): Boolean =
    (char >= 0 && char < ' ' && !isSpace(char)) || char == '\u007f'

  /** A `\` at the very end is an escape too. */
  private def isEscape(first: Int, second: Int): Boolean = first == '\\' && second != '\n'

  final private class Reader(chars: Array[Int]):

    private val lineStarts: Array[Int] =
      0 +: chars.indices.filter(chars(_) == '\n').map(_ + 1).toArray
    private val tokens = Vector.newBuilder[CssToken]
    private val errors = mutable.ArrayBuffer.empty[(Int, StyleError)]
    private var count = 0 // scalafix:ok DisableSyntax.var

    def all: CssTokens =
      @tailrec def from(at: Int): Unit =
        if at >= chars.length then add(End, chars.length)
        else from(one(at))
      from(0)
      CssTokens(tokens.result(), errors.toVector)

    private def char(at: Int): Int = if at < chars.length then chars(at) else EndOfSheet

    private def place(at: Int): CssPlace =
      val found = Arrays.binarySearch(lineStarts, at)
      val line = if found >= 0 then found else -found - Pair
      CssPlace(line + 1, at - lineStarts(line) + 1)

    private def error(key: String, at: Int): Unit = errors += count -> StyleError(key, place(at))

    private def add(
        kind: CssKind,
        start: Int,
        value: String = "",
        number: String = "",
        isId: Boolean = false
    ): Unit =
      tokens += CssToken(kind, value, number, isId, place(start), count)
      count += 1

    /** Reads the token or the comment at `at`, and tells where the next one begins. */
    private def one(at: Int): Int = chars(at) match
      case ' ' | '\n' | '\t' =>
        add(Space, at)
        spacesFrom(at)
      case quote @ ('"' | '\'')       => textFrom(at, quote)
      case '#'                        => hashFrom(at)
      case '/' if char(at + 1) == '*' => commentFrom(at)
      case '<' if follows(at, "<!--") => single(CommentOpen, at, "<!--".length)
      case '-' if startsNumber(at)    => numberFrom(at)
      case '-' if follows(at, "-->")  => single(CommentClose, at, "-->".length)
      case '@' if startsIdent(at + 1) =>
        val (name, end) = nameFrom(at + 1)
        add(AtKeyword, at, name)
        end
      case _ if startsNumber(at) => numberFrom(at)
      case _ if startsIdent(at)  => identFrom(at)
      case other                 =>
        Option.when(other < FirstOther)(other.toChar).flatMap(Singles.get) match
          case Some(kind) => single(kind, at, 1)
          case None       =>
            if other == '\\' then error("bad-escape", at)
            add(Delim, at, Character.toString(other))
            at + 1

    private def single(kind: CssKind, at: Int, length: Int): Int =
      add(kind, at)
      at + length

    private def follows(at: Int, text: String): Boolean =
      text.indices.forall(n => char(at + n) == text.charAt(n))

    @tailrec private def spacesFrom(at: Int): Int =
      if isSpace(char(at)) then spacesFrom(at + 1) else at

    private def startsNumber(at: Int): Boolean =
      val sign = if char(at) == '+' || char(at) == '-' then 1 else 0
      isDigit(char(at + sign)) || (char(at + sign) == '.' && isDigit(char(at + sign + 1)))

    private def startsIdent(at: Int): Boolean = char(at) match
      case '-' =>
        isNameStart(char(at + 1)) || char(at + 1) == '-' || isEscape(char(at + 1), char(at + Pair))
      case '\\'  => isEscape('\\', char(at + 1))
      case other => isNameStart(other)

    private def commentFrom(at: Int): Int =
      @tailrec def end(from: Int): Int =
        if from >= chars.length then
          error("unclosed-comment", at)
          chars.length
        else if chars(from) == '*' && char(from + 1) == '/' then from + Pair
        else end(from + 1)
      end(at + "/*".length)

    private def hashFrom(at: Int): Int =
      if isNameChar(char(at + 1)) || isEscape(char(at + 1), char(at + Pair)) then
        val (name, end) = nameFrom(at + 1)
        add(Hash, at, name, isId = startsIdent(at + 1))
        end
      else
        add(Delim, at, "#")
        at + 1

    private def nameFrom(at: Int): (String, Int) =
      val name = Written()
      @tailrec def from(at: Int): Int =
        if isNameChar(char(at)) then
          name.appendCodePoint(char(at))
          from(at + 1)
        else if isEscape(char(at), char(at + 1)) then from(escapeFrom(at, name))
        else at
      val end = from(at)
      (name.toString, end)

    /** Reads the escape whose `\` is at `at` into `out`, and tells where it ends. */
    private def escapeFrom(at: Int, out: Written): Int =
      val first = at + 1
      if first >= chars.length then
        error("bad-escape", at)
        out.appendCodePoint(Unreadable)
        first
      else if !isHex(chars(first)) then
        out.appendCodePoint(chars(first))
        first + 1
      else
        val digits = chars.slice(first, first + MostHexDigits).takeWhile(isHex)
        val code = Integer.parseInt(digits.map(_.toChar).mkString, HexRadix)
        val isChar = code != 0 && code <= Character.MAX_CODE_POINT &&
          !(code <= Char.MaxValue && code.toChar.isSurrogate)
        out.appendCodePoint(if isChar then code else Unreadable)
        val end = first + digits.length
        if isSpace(char(end)) then end + 1 else end

    private def numberFrom(at: Int): Int =
      val end = endOfNumber(at)
      val number = String(chars, at, end - at)
      def kind(kind: CssKind) = if isHeld(number) then kind else BadNumber
      if startsIdent(end) then
        val (unit, after) = nameFrom(end)
        add(kind(Dimension), at, unit, number)
        after
      else if char(end) == '%' then
        add(kind(Percentage), at, number = number)
        end + 1
      else
        add(kind(Number), at, number = number)
        end

    /** Whether PHP can hold the number: MediaWiki does not show a sheet with any other. */
    private def isHeld(number: String): Boolean =
      val value = number.toDouble
      val isWhole = !number.exists(".eE".contains(_))
      value.abs <= (if isWhole then Long.MaxValue.toDouble else Double.MaxValue)

    private def endOfNumber(at: Int): Int =
      val whole = digitsFrom(if char(at) == '+' || char(at) == '-' then at + 1 else at)
      val part =
        if char(whole) == '.' && isDigit(char(whole + 1)) then digitsFrom(whole + 1) else whole
      val sign = if char(part + 1) == '+' || char(part + 1) == '-' then 1 else 0
      val isExponent = (char(part) == 'e' || char(part) == 'E') && isDigit(char(part + 1 + sign))
      if isExponent then digitsFrom(part + 1 + sign) else part

    @tailrec private def digitsFrom(at: Int): Int =
      if isDigit(char(at)) then digitsFrom(at + 1) else at

    private def identFrom(at: Int): Int =
      val (name, end) = nameFrom(at)
      if char(end) != '(' then
        add(Ident, at, name)
        end
      else if lowered(name) != "url" then
        add(Function, at, name)
        end + 1
      else
        val inside = spacesFrom(end + 1)
        if char(inside) == '"' || char(inside) == '\'' then
          add(Function, at, name)
          // One white space of those before the text stays.
          if inside == end + 1 then inside else inside - 1
        else urlFrom(at, inside)

    private def textFrom(start: Int, quote: Int): Int =
      val text = Written()
      @tailrec def from(at: Int): Int = char(at) match
        case EndOfSheet =>
          error("unclosed-string", start)
          add(Text, start, text.toString)
          at
        case `quote` =>
          add(Text, start, text.toString)
          at + 1
        case '\n' =>
          error("newline-in-string", at)
          add(BadText, start)
          at
        case '\\' =>
          char(at + 1) match
            case EndOfSheet => from(at + 1)
            case '\n'       => from(at + Pair)
            case _          => from(escapeFrom(at, text))
        case other =>
          text.appendCodePoint(other)
          from(at + 1)
      from(start + 1)

    /** The address of the `url(` at `start`, without quotes, whose first character is at `at`. */
    private def urlFrom(start: Int, at: Int): Int =
      val url = Written()
      def bad(at: Int): Int =
        val end = endOfBadUrl(at)
        add(BadUrl, start)
        end
      @tailrec def from(at: Int): Int = char(at) match
        case EndOfSheet =>
          error("unclosed-url", start)
          add(Url, start, url.toString)
          at
        case ')' =>
          add(Url, start, url.toString)
          at + 1
        case space if isSpace(space) =>
          val next = spacesFrom(at)
          if char(next) == ')' || next >= chars.length then from(next) else bad(next)
        case '\\' if isEscape('\\', char(at + 1)) => from(escapeFrom(at, url))
        case other if other == '\\' || isUnprintable(other) || "\"'(".indexOf(other) >= 0 =>
          error(if other == '\\' then "bad-escape" else "bad-character-in-url", at)
          bad(at + 1)
        case other =>
          url.appendCodePoint(other)
          from(at + 1)
      from(at)

    @tailrec private def endOfBadUrl(at: Int): Int = char(at) match
      case EndOfSheet                           => at
      case ')'                                  => at + 1
      case '\\' if isEscape('\\', char(at + 1)) => endOfBadUrl(escapeFrom(at, Written()))
      case _                                    => endOfBadUrl(at + 1)

  /** The length of what two characters make: an escape, the end of a comment. */
  private val Pair = 2

  private val Singles = Map[Char, CssKind](
    '(' -> RoundOpen,
    ')' -> RoundClose,
    '[' -> SquareOpen,
    ']' -> SquareClose,
    '{' -> CurlyOpen,
    '}' -> CurlyClose,
    ':' -> Colon,
    ';' -> Semicolon,
    ',' -> Comma
  )
