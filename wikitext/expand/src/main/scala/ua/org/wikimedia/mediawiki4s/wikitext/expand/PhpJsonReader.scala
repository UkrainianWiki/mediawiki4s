package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable
import scala.util.matching.Regex

import PhpJson.{Fault, MostDepth}

/** Reads one text as `json_decode` does, into values `V` whose fields are named by a `K`.
  *
  * @param isWhole
  *   whether the text ends where `text` does, and not at what is no UTF-8
  */
abstract private[wikitext] class PhpJsonReader[K, V](text: String, isWhole: Boolean):
  protected def nothing: V
  protected def truth(is: Boolean): V
  protected def whole(number: Long): V
  protected def real(number: Double): V
  protected def words(text: String): V
  protected def key(name: String): K
  protected def items(all: Vector[V]): V

  /** Of a key that is there twice, its first place and its last value. */
  protected def record(all: mutable.LinkedHashMap[K, V]): V

  /** Told of each item of a list once it is read. */
  protected def readItem(index: Int, value: V): Unit = ()

  /** Told of each field of an object once it is read. It may throw a [[PhpJson.Fault]]. */
  protected def readField(key: K, value: V): Unit = ()

  final def read(): Either[Fault, V] =
    try Right(whole())
    catch case fault: Fault => Left(fault)

  // scalafix:off DisableSyntax.var
  private var at = 0
  private var depth = 0
  // scalafix:on DisableSyntax.var

  private def whole(): V =
    val value = this.value()
    skipBlanks()
    if at < text.length then throw faultOf(text.charAt(at))
    if !isWhole then throw Fault.Utf8
    value

  /** The next character, for the end of the text the one that `ending` tells. */
  private def next(ending: Fault): Char =
    if at < text.length then text.charAt(at) else throw if isWhole then ending else Fault.Utf8

  private def peek: Char = next(Fault.Syntax)

  /** What is wrong at a character that cannot stand where it does. */
  private def faultOf(char: Char): Fault = if char < ' ' then Fault.Control else Fault.Syntax

  private def skipBlanks(): Unit =
    while at < text.length && PhpJsonReader.Blanks.indexOf(text.charAt(at)) >= 0 do at += 1

  private def value(): V =
    skipBlanks()
    peek match
      case '{' => within('}')(fields())
      case '[' => within(']')(list())
      case '"' => words(quoted())
      case _   => word()

  private def within(close: Char)(entries: => V): V =
    depth += 1
    if depth >= MostDepth then throw Fault.Depth
    at += 1
    skipBlanks()
    val found = entries
    if !isClosed(close) then throw faultOf(peek)
    at += 1
    depth -= 1
    found

  private def list(): V =
    val found = Vector.newBuilder[V]
    each(']'): index =>
      val value = this.value()
      readItem(index, value)
      found += value
    items(found.result())

  private def fields(): V =
    val found = mutable.LinkedHashMap.empty[K, V]
    each('}'): _ =>
      val (key, value) = field()
      readField(key, value)
      found += key -> value
    record(found)

  /** Reads what stands before `close`, with a comma between two. */
  private def each(close: Char)(entry: Int => Unit): Unit =
    // scalafix:off DisableSyntax.var
    var index = 0
    var goesOn = !isClosed(close)
    // scalafix:on DisableSyntax.var
    while goesOn do
      entry(index)
      index += 1
      skipBlanks()
      goesOn = peek == ','
      if goesOn then at += 1

  private def isClosed(close: Char): Boolean =
    if peek == (if close == ']' then '}' else ']') then throw Fault.Mismatch
    peek == close

  private def field(): (K, V) =
    skipBlanks()
    if peek != '"' then throw faultOf(peek)
    val name = key(quoted())
    skipBlanks()
    if peek != ':' then throw faultOf(peek)
    at += 1
    name -> value()

  private def word(): V = here(PhpJsonReader.Word) match
    case Some(word) =>
      at += word.length
      word match
        case "null" => nothing
        case other  => truth(other == "true")
    case None => number()

  private def number(): V =
    val written = here(PhpJsonReader.Number).getOrElse(throw faultOf(peek))
    at += written.length
    // PHP reads -0 as a whole number, of which there is only one
    written.toLongOption.fold(real(written.toDouble))(whole(_))

  /** What matches `pattern` from here on. */
  private def here(pattern: Regex): Option[String] =
    val matcher = pattern.pattern.matcher(text).region(at, text.length)
    Option.when(matcher.lookingAt())(matcher.group)

  private def quoted(): String =
    val out = StringBuilder()
    at += 1
    while next(Fault.Control) != '"' do
      val char = text.charAt(at)
      at += 1
      if char < ' ' then throw Fault.Control
      else if char == '\\' then escaped(out)
      else out += char
    at += 1
    out.toString

  private def escaped(out: StringBuilder): Unit =
    val char = peek
    at += 1
    if char == 'u' then
      val unit = hexadecimal()
      if Character.isLowSurrogate(unit) then throw Fault.Utf16
      out += unit
      if Character.isHighSurrogate(unit) then
        if !text.startsWith(PhpJsonReader.Unit, at) then throw Fault.Utf16
        at += PhpJsonReader.Unit.length
        val low = hexadecimal()
        if !Character.isLowSurrogate(low) then throw Fault.Utf16
        out += low
    else
      val index = PhpJsonReader.Escapes.indexOf(char)
      if index < 0 then throw Fault.Syntax
      out += PhpJsonReader.Escaped.charAt(index)

  private def hexadecimal(): Char =
    val digits = here(PhpJsonReader.Digits).getOrElse(throw Fault.Syntax)
    at += digits.length
    Integer.parseInt(digits, PhpJsonReader.Hexadecimal).toChar

private object PhpJsonReader:
  private val Blanks = " \t\n\r"
  private val Escapes = "\"\\/bfnrt"
  private val Escaped = "\"\\/\b\f\n\r\t"
  private val Hexadecimal = 16

  /** What begins a unit of UTF-16. */
  private val Unit = "\\u"

  private val Word = "null|true|false".r
  private val Number = "-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?".r
  private val Digits = "[0-9A-Fa-f]{4}".r
