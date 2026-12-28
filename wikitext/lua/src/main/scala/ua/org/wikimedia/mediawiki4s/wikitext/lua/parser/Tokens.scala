package ua.org.wikimedia.mediawiki4s.wikitext.lua.parser

import java.io.ByteArrayOutputStream

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*

import Tokens.*

private[lua] enum Token(val text: String):
  case And extends Token("and")
  case Break extends Token("break")
  case Do extends Token("do")
  case Else extends Token("else")
  case ElseIf extends Token("elseif")
  case EndWord extends Token("end")
  case False extends Token("false")
  case For extends Token("for")
  case Function extends Token("function")
  case If extends Token("if")
  case In extends Token("in")
  case Local extends Token("local")
  case NilWord extends Token("nil")
  case Not extends Token("not")
  case Or extends Token("or")
  case Repeat extends Token("repeat")
  case Return extends Token("return")
  case Then extends Token("then")
  case True extends Token("true")
  case Until extends Token("until")
  case While extends Token("while")
  case Plus extends Token("+")
  case Minus extends Token("-")
  case Times extends Token("*")
  case Divide extends Token("/")
  case Percent extends Token("%")
  case Power extends Token("^")
  case Length extends Token("#")
  case Assign extends Token("=")
  case Equal extends Token("==")
  case Unequal extends Token("~=")
  case Less extends Token("<")
  case AtMost extends Token("<=")
  case Greater extends Token(">")
  case AtLeast extends Token(">=")
  case Open extends Token("(")
  case Close extends Token(")")
  case OpenBrace extends Token("{")
  case CloseBrace extends Token("}")
  case OpenBracket extends Token("[")
  case CloseBracket extends Token("]")
  case Semicolon extends Token(";")
  case Colon extends Token(":")
  case Comma extends Token(",")
  case Dot extends Token(".")
  case Concat extends Token("..")
  case Dots extends Token("...")
  case Name extends Token("<name>")
  case Text extends Token("<string>")
  case Number extends Token("<number>")
  case End extends Token("<eof>")

  /** A character that Lua does not know; [[Tokens.unknown]] tells which. */
  case Unknown extends Token("")

/** The tokens of a chunk, one after another, as `llex.c` reads them. The line numbers and the text
  * near an error are its own, down to which of two tokens they are of.
  */
private[lua] final class Tokens(source: Array[Byte], chunk: ChunkName):

  // scalafix:off DisableSyntax.var
  /** The token now, and the value of a name, a text or a number. */
  var token: Token = Token.End
  var text: LuaString = LuaString.Empty
  var number: Double = 0

  /** The line that was read last: of `token` or of the one after it, see [[peek]]. */
  var line: Int = 1

  /** The line of the token before. */
  var lastLine: Int = 1

  /** The character of [[Token.Unknown]]. */
  private var unknown = 0

  private var at = 0
  private var ahead: Option[Token] = None
  private var aheadText = LuaString.Empty

  /** What an error shows of the last name, text or number. */
  private var shown = Raw.Empty
  // scalafix:on DisableSyntax.var

  private val names = mutable.HashMap[LuaString, LuaString]()

  /** One object for equal texts, so that most comparisons need no look at the bytes. */
  private def kept(text: LuaString): LuaString =
    text.found = Sized.OfChunk
    names.getOrElseUpdate(text, text)

  def next(): Unit =
    lastLine = line
    ahead match
      case Some(waiting) =>
        token = waiting
        text = aheadText
        ahead = None
      case None => token = scan()

  /** The token after `token`, which is a name. */
  def peek(): Token =
    val name = text
    val after = scan()
    aheadText = text
    text = name
    ahead = Some(after)
    after

  // Errors

  /** At the line read last, near `token`. */
  def fail(message: String): Nothing = fail(message, token)

  def fail(message: String, near: Token): Nothing =
    val text = near match
      case Token.Name | Token.Text | Token.Number              => Raw.cString(shown)
      case Token.Unknown if unknown < ' ' || unknown == Delete => s"char($unknown)"
      case Token.Unknown                                       => unknown.toChar.toString
      case _                                                   => near.text
    failPlain(s"$message near '$text'")

  def failPlain(message: String): Nothing =
    throw LuaError(LuaString.ofRaw(s"${chunk.inSyntaxErrors}:$line: $message"))

  // Characters

  private def current: Int = byte(at)
  private def byte(index: Int): Int =
    if index < source.length then source(index) & ByteMask else End
  private def isNewline: Boolean = current == '\n' || current == '\r'

  /** Past a line's end, of which `\r\n` and `\n\r` are one. */
  private def nextLine(): Unit =
    val first = current
    at += 1
    if isNewline && current != first then at += 1
    line += 1

  private def raw(from: Int): String = Raw.of(source, from, at)

  // scalafix:off DisableSyntax.var
  private def scan(): Token =
    var found = Option.empty[Token]
    while found.isEmpty do found = scanned()
    found.getOrElse(Token.End)
  // scalafix:on DisableSyntax.var

  /** A token, or `None` for what is passed over: blanks, line ends and comments. */
  private def scanned(): Option[Token] = current match
    case End                          => Some(Token.End)
    case '\n' | '\r'                  => skip(nextLine())
    case ' ' | '\t' | '\u000b' | '\f' => skip(at += 1)
    case '-' if byte(at + 1) == '-'   => skip(comment())
    case '['                          => Some(bracket())
    case '"' | '\''                   => Some(quoted())
    case '.' if isDigit(byte(at + 1)) => Some(numeral(at))
    case '.'                          => Some(dots())
    case '=' | '<' | '>' | '~'        => Some(comparison())
    case digit if isDigit(digit)      => Some(numeral(at))
    case letter if isNamePart(letter) => Some(name())
    case other                        =>
      at += 1
      if other < Single.length && Single(other).isDefined then Single(other)
      else
        unknown = other
        Some(Token.Unknown)

  private def skip(done: Unit): Option[Token] = None

  private def dots(): Token =
    at += 1
    if current != '.' then Token.Dot
    else
      at += 1
      if current != '.' then Token.Concat
      else
        at += 1
        Token.Dots

  private def comparison(): Token =
    val first = current
    at += 1
    val isPair = current == '='
    if isPair then at += 1
    first match
      case '=' => if isPair then Token.Equal else Token.Assign
      case '<' => if isPair then Token.AtMost else Token.Less
      case '>' => if isPair then Token.AtLeast else Token.Greater
      case _   =>
        if isPair then Token.Unequal
        else
          unknown = first
          Token.Unknown

  private def name(): Token =
    val from = at
    while isNamePart(current) do at += 1
    val read = LuaString(source.slice(from, at))
    Words.getOrElse(
      read, {
        text = kept(read)
        shown = raw(from)
        Token.Name
      }
    )

  private def numeral(from: Int): Token =
    at += 1
    while isDigit(current) || current == '.' do at += 1
    if current == 'e' || current == 'E' then
      at += 1
      if current == '+' || current == '-' then at += 1
    while isNamePart(current) do at += 1
    shown = raw(from)
    NumberText.read(LuaString(source.slice(from, at))) match
      case Some(value) => number = value
      case None        => fail("malformed number", Token.Number)
    Token.Number

  // Texts

  private def quoted(): Token =
    val quote = current
    val read = ByteArrayOutputStream()
    def soFar = quote.toChar.toString + Raw.of(read.toByteArray)
    at += 1
    while current != quote do
      current match
        case End         => fail("unfinished string", Token.End)
        case '\n' | '\r' =>
          shown = soFar
          fail("unfinished string", Token.Text)
        case '\\' =>
          at += 1
          escape(read, () => soFar)
        case other =>
          read.write(other)
          at += 1
    at += 1
    text = kept(LuaString(read.toByteArray))
    shown = soFar + quote.toChar
    Token.Text

  /** What comes after a backslash. */
  private def escape(read: ByteArrayOutputStream, soFar: () => String): Unit = current match
    case End         => ()
    case '\n' | '\r' =>
      read.write('\n')
      nextLine()
    case digit if isDigit(digit) =>
      val digits =
        Iterator.iterate(at)(_ + 1).take(CodeDigits).takeWhile(n => isDigit(byte(n))).size
      val code = Raw.of(source, at, at + digits).toInt
      at += digits
      if code > ByteMask then
        shown = soFar()
        fail("escape sequence too large", Token.Text)
      read.write(code)
    case other =>
      read.write(Escapes.getOrElse(other.toChar, other.toChar).toInt)
      at += 1

  /** How many `=` a long bracket at `from` has between its two brackets, or `None`. */
  private def level(from: Int): Option[Int] =
    val after = from + 1 + Iterator.from(from + 1).takeWhile(byte(_) == '=').size
    Option.when(byte(after) == byte(from))(after - from - 1)

  private def bracket(): Token = level(at) match
    case Some(equals) =>
      text = kept(long(equals, "unfinished long string"))
      Token.Text
    case None if byte(at + 1) == '=' =>
      val from = at
      at += 1
      while current == '=' do at += 1
      shown = raw(from)
      fail("invalid long string delimiter", Token.Text)
    case None =>
      at += 1
      Token.OpenBracket

  private def comment(): Unit =
    at += Marks
    val long = if current == '[' then level(at) else None
    long match
      case Some(equals) => this.long(equals, "unfinished long comment"): Unit
      case None         => while current != End && !isNewline do at += 1

  /** The text of a long bracket, with a line's end as `\n` and without one at the start. */
  private def long(equals: Int, unfinished: String): LuaString =
    val read = ByteArrayOutputStream()
    at += equals + Marks
    if isNewline then nextLine()
    while !(current == ']' && level(at).contains(equals)) do
      current match
        case End                                              => fail(unfinished, Token.End)
        case '[' if equals == 0 && level(at).contains(equals) =>
          fail("nesting of [[...]] is deprecated", Token.OpenBracket)
        case '\n' | '\r' =>
          read.write('\n')
          nextLine()
        case other =>
          read.write(other)
          at += 1
    at += equals + Marks
    val text = LuaString(read.toByteArray)
    val marks = "=" * equals
    shown = s"[$marks[${text.raw}]$marks]"
    text

private[lua] object Tokens:

  /** No character is left. */
  private val End = -1
  private val ByteMask = 0xff
  private val Delete = 127
  private val CodeDigits = 3

  /** The length of `--`, and of the brackets of `[=[` without its `=`. */
  private val Marks = 2

  private val Words: Map[LuaString, Token] =
    Token.values.iterator
      .takeWhile(_ != Token.Plus)
      .map(token => LuaString.of(token.text) -> token)
      .toMap

  /** The tokens of one character that begin no longer one. */
  private val Single: Array[Option[Token]] =
    val table = Array.fill(Delete + 1)(Option.empty[Token])
    Token.values.foreach(token => if token.text.length == 1 then table(token.text(0)) = Some(token))
    table

  private val Escapes =
    Map('a' -> '\u0007', 'b' -> '\b', 'f' -> '\f', 'n' -> '\n', 'r' -> '\r', 't' -> '\t') +
      ('v' -> '\u000b')

  private def isDigit(byte: Int): Boolean = byte >= '0' && byte <= '9'

  private def isNamePart(byte: Int): Boolean =
    byte >= 'a' && byte <= 'z' || byte >= 'A' && byte <= 'Z' || byte == '_' || isDigit(byte)
