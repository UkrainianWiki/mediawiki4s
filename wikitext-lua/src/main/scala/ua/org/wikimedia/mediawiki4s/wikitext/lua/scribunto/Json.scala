package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.control.NoStackTrace
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpNumber
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Nil, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Buffer

/** JSON as PHP reads and writes it (`json_decode` and `json_encode`). */
private[lua] object Json:

  /** What is wrong with a text, by the message of MediaWiki that tells it. */
  enum Fault(val message: String) extends RuntimeException(message) with NoStackTrace:
    case Depth extends Fault("json-error-depth")
    case Mismatch extends Fault("json-error-state-mismatch")
    case Control extends Fault("json-error-ctrl-char")
    case Syntax extends Fault("json-error-syntax")
    case Utf8 extends Fault("json-error-utf8")
    case Utf16 extends Fault("json-error-utf16")

  def read(text: LuaString, held: Exchange.Holding): Either[Fault, Php] =
    val valid = Utf8.validPart(text)
    val isWhole = LuaString.of(valid).length == text.length
    try Right(JsonReader(valid, isWhole, held).whole)
    catch case fault: Fault => Left(fault)

  /** `text` read, and when its syntax is wrong once more without the commas that end a list
    * (`FormatJson::parse` with `TRY_FIXING`).
    */
  def readFixing(text: LuaString, held: Exchange.Holding): Either[Fault, Php] =
    read(text, held) match
      case Left(Fault.Syntax) =>
        // Only ASCII is looked for
        read(LuaString.ofRaw(withoutLastCommas(text.raw)), held).left.map(_ => Fault.Syntax)
      case other => other

  /** `text` without each comma before a bracket that ends a line, with no quote after it there, or
    * that begins one.
    */
  private[lua] def withoutLastCommas(text: String): String =
    val out = StringBuilder()
    val end = text.length
    def after(from: Int, blanks: String): Int =
      val found = text.indexWhere(blanks.indexOf(_) < 0, from)
      if found < 0 then end else found
    def isBracket(at: Int) = at < end && (text.charAt(at) == '}' || text.charAt(at) == ']')
    def isLineEnd(at: Int) = at < end && (text.charAt(at) == '\n' || text.charAt(at) == '\r')
    // The next quote or end of a line is looked for only once
    @tailrec def from(copied: Int, at: Int, known: Int): Unit =
      val comma = text.indexOf(',', at)
      if comma < 0 then out ++= text.substring(copied): Unit
      else
        val next = after(comma + 1, " \t")
        if isBracket(next) then
          val stop = if known > next then known else endOfPart(text, next)
          if stop < end && text.charAt(stop) == '"' then from(copied, comma + 1, stop)
          else
            out ++= text.substring(copied, comma)
            from(comma + 1, (stop + 1).min(end), stop)
        else if isLineEnd(next) then
          val last = after(next, " \t\r\n")
          if isBracket(last) then
            out ++= text.substring(copied, comma)
            from(comma + 1, last + 1, known)
          else from(copied, last, known)
        else from(copied, comma + 1, known)
    from(0, 0, -1)
    out.toString

  /** The first quote or end of a line from `from` on, else the end of `text`. */
  private def endOfPart(text: String, from: Int): Int =
    val found = text.indexWhere("\"\r\n".indexOf(_) >= 0, from)
    if found < 0 then text.length else found

  private[lua] val MostDepth = 512

  /** A list has the numbers from 0 on as its keys. */
  def isList(all: Vector[(Php.Key, Php)]): Boolean =
    all.iterator.zipWithIndex.forall:
      case ((key: Long, _), index) => key == index
      case _                       => false

  /** Writes `value` to `out`, with a line for each entry when `isPretty`. `false` when it cannot be
    * written.
    */
  def write(value: Php, isPretty: Boolean, out: Buffer): Boolean =
    try
      JsonWriter(isPretty, out).write(value, 0)
      true
    catch case NoJson => false

  private[lua] object NoJson extends RuntimeException with NoStackTrace

private final class JsonWriter(isPretty: Boolean, out: Buffer):
  import Json.*
  import JsonWriter.*

  def write(value: Php, depth: Int): Unit = value match
    case Php.Null         => out.write("null")
    case Php.Truth(value) => out.write(value.toString)
    case Php.Whole(value) => out.write(value.toString)
    case Php.Real(value)  =>
      if value.isNaN || value.isInfinite then throw NoJson
      out.write(PhpNumber.exact(value))
    case Php.Text(value)  => quoted(value)
    case Php.Entries(all) =>
      if depth >= MostDepth then throw NoJson
      if isList(all) then within('[', ']', all, depth)((_, value) => write(value, depth + 1))
      else
        within('{', '}', all, depth): (key, value) =>
          key match
            case number: Long    => out.write(s"\"$number\"")
            case name: LuaString => quoted(name)
          out.write(if isPretty then ": " else ":")
          write(value, depth + 1)
    case Php.Callable => out.write("{}")

  private def within(open: Char, close: Char, all: Vector[(Php.Key, Php)], depth: Int)(
      entry: (Php.Key, Php) => Unit
  ): Unit =
    out.write(open)
    all.iterator.zipWithIndex.foreach: (next, index) =>
      if index > 0 then out.write(',')
      newLine(depth + 1)
      entry.tupled(next)
    if all.nonEmpty then newLine(depth)
    out.write(close)

  private def newLine(depth: Int): Unit =
    if isPretty then
      out.write("\n")
      (0 until depth).foreach(_ => out.write("    "))

  private def quoted(text: LuaString): Unit =
    out.step(text.length)
    if !Utf8.isValid(text) then throw NoJson
    out.write('"')
    // Only ASCII and two characters, by their bytes, are written otherwise
    val written = Escaped.replaceAllIn(
      text.raw,
      found => Regex.quoteReplacement(Escapes.getOrElse(found.matched, unit(found.matched)))
    )
    out.write(written)
    out.write('"')

  private def unit(control: String): String = f"\\u${control.charAt(0).toInt}%04x"

private object JsonWriter:
  private val Escapes = Map(
    "\"" -> "\\\"",
    "\\" -> "\\\\",
    "\b" -> "\\b",
    "\f" -> "\\f",
    "\n" -> "\\n",
    "\r" -> "\\r",
    "\t" -> "\\t",
    "\u00e2\u0080\u00a8" -> "\\u2028",
    "\u00e2\u0080\u00a9" -> "\\u2029"
  )
  private val Escaped = "[\"\\\\\u0000-\u001f]|\u00e2\u0080[\u00a8\u00a9]".r

/** Reads one text.
  *
  * @param isWhole
  *   whether the text ends where `text` does, and not at what is no UTF-8
  */
private final class JsonReader(text: String, isWhole: Boolean, held: Exchange.Holding):
  import Json.*

  // scalafix:off DisableSyntax.var
  private var at = 0
  private var depth = 0
  // scalafix:on DisableSyntax.var

  def whole: Php =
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
    while at < text.length && JsonReader.Blanks.indexOf(text.charAt(at)) >= 0 do at += 1

  private def value(): Php =
    skipBlanks()
    peek match
      case '{' => entries('}')(_ => entry())
      case '[' => entries(']')(index => index.toLong -> value())
      case '"' => Php.Text(LuaString.of(quoted()))
      case _   => word()

  /** What stands between a bracket and its `close`. */
  private def entries(close: Char)(entry: Int => (Php.Key, Php)): Php =
    depth += 1
    if depth >= MostDepth then throw Fault.Depth
    at += 1
    val found = mutable.LinkedHashMap.empty[Php.Key, Php]
    skipBlanks()
    if isClosed(close) then at += 1
    else
      // scalafix:off DisableSyntax.var
      var goesOn = true
      // scalafix:on DisableSyntax.var
      while goesOn do
        val (key, value) = entry(found.size)
        held.add(Exchange.valueOf(key), textOf(value))
        found += key -> value
        skipBlanks()
        goesOn = peek == ','
        if !goesOn && !isClosed(close) then throw faultOf(peek)
        at += 1
    depth -= 1
    Php.Entries(found.toVector)

  private def textOf(value: Php): Value = value match
    case Php.Text(text) => text
    case _              => Nil

  private def isClosed(close: Char): Boolean =
    if peek == (if close == ']' then '}' else ']') then throw Fault.Mismatch
    peek == close

  private def entry(): (Php.Key, Php) =
    skipBlanks()
    if peek != '"' then throw faultOf(peek)
    val name = Php.keyOf(LuaString.of(quoted()))
    skipBlanks()
    if peek != ':' then throw faultOf(peek)
    at += 1
    name -> value()

  private def word(): Php = here(JsonReader.Word) match
    case Some(word) =>
      at += word.length
      word match
        case "null" => Php.Null
        case other  => Php.Truth(other == "true")
    case None => number()

  private def number(): Php =
    val written = here(JsonReader.Number).getOrElse(throw faultOf(peek))
    at += written.length
    // PHP reads -0 as a whole number, of which there is only one
    written.toLongOption.fold(Php.Real(written.toDouble))(Php.Whole(_))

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
        if !text.startsWith(JsonReader.Unit, at) then throw Fault.Utf16
        at += JsonReader.Unit.length
        val low = hexadecimal()
        if !Character.isLowSurrogate(low) then throw Fault.Utf16
        out += low
    else
      val index = JsonReader.Escapes.indexOf(char)
      if index < 0 then throw Fault.Syntax
      out += JsonReader.Escaped.charAt(index)

  private def hexadecimal(): Char =
    val digits = here(JsonReader.Digits).getOrElse(throw Fault.Syntax)
    at += digits.length
    Integer.parseInt(digits, JsonReader.Hexadecimal).toChar

private object JsonReader:
  private val Blanks = " \t\n\r"
  private val Escapes = "\"\\/bfnrt"
  private val Escaped = "\"\\/\b\f\n\r\t"
  private val Hexadecimal = 16

  /** What begins a unit of UTF-16. */
  private val Unit = "\\u"

  private val Word = "null|true|false".r
  private val Number = "-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?".r
  private val Digits = "[0-9A-Fa-f]{4}".r
