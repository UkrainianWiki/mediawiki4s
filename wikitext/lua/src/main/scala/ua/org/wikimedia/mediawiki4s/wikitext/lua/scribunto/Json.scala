package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.collection.mutable
import scala.util.control.NoStackTrace
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson.Fault
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PhpJson, PhpJsonReader, PhpNumber}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Nil, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Buffer

/** JSON as PHP reads and writes it (`json_decode` and `json_encode`). */
private[lua] object Json:

  def read(text: LuaString, held: Exchange.Holding): Either[Fault, Php] =
    val valid = Utf8.validPart(text)
    val isWhole = LuaString.of(valid).length == text.length
    JsonReader(valid, isWhole, held).read()

  /** `text` read, and when its syntax is wrong once more without the commas that end a list
    * (`FormatJson::parse` with `TRY_FIXING`).
    */
  def readFixing(text: LuaString, held: Exchange.Holding): Either[Fault, Php] =
    read(text, held) match
      case Left(Fault.Syntax) =>
        // Only ASCII is looked for
        read(LuaString.ofRaw(PhpJson.withoutLastCommas(text.raw)), held).left.map(_ => Fault.Syntax)
      case other => other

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
      if depth >= PhpJson.MostDepth then throw NoJson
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

/** Reads one text of a module, whose arrays `held` counts. */
private final class JsonReader(text: String, isWhole: Boolean, held: Exchange.Holding)
    extends PhpJsonReader[Php.Key, Php](text, isWhole):

  protected def nothing: Php = Php.Null
  protected def truth(is: Boolean): Php = Php.Truth(is)
  protected def whole(number: Long): Php = Php.Whole(number)
  protected def real(number: Double): Php = Php.Real(number)
  protected def words(text: String): Php = Php.Text(LuaString.of(text))
  protected def key(name: String): Php.Key = Php.keyOf(LuaString.of(name))

  protected def items(all: Vector[Php]): Php =
    Php.Entries(all.zipWithIndex.map((value, index) => index.toLong -> value))
  protected def record(all: mutable.LinkedHashMap[Php.Key, Php]): Php = Php.Entries(all.toVector)

  override protected def readItem(index: Int, value: Php): Unit = readField(index.toLong, value)
  override protected def readField(key: Php.Key, value: Php): Unit =
    held.add(Exchange.valueOf(key), textOf(value))

  private def textOf(value: Php): Value = value match
    case Php.Text(text) => text
    case _              => Nil
