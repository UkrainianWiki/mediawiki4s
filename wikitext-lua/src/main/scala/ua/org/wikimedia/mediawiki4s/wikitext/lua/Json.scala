package ua.org.wikimedia.mediawiki4s.wikitext.lua

import scala.collection.mutable
import scala.util.control.NoStackTrace

import ua.org.wikimedia.mediawiki4s.wikitext.lua.PhpArray.Key

/** A value of JSON as PHP has it: a list and an object are the same array. */
private[lua] enum Json:
  case Null
  case Truth(value: Boolean)
  case Number(value: Double)
  case Text(value: String)
  case Entries(all: Vector[(Key, Json)])

private[lua] object Json:

  /** `text` read as `json_decode` does, `None` when it is no JSON. */
  def read(text: String): Option[Json] =
    try Some(JsonReader(text).whole)
    catch case NoJson => None

  private[lua] object NoJson extends RuntimeException with NoStackTrace

/** Reads one text. */
private final class JsonReader(text: String):
  import Json.*

  // scalafix:off DisableSyntax.var
  private var at = 0
  private var depth = 0
  // scalafix:on DisableSyntax.var

  def whole: Json =
    val value = this.value()
    skipBlanks()
    if at < text.length then throw NoJson
    value

  private def peek: Char = if at < text.length then text.charAt(at) else throw NoJson

  private def skipBlanks(): Unit =
    while at < text.length && JsonReader.Blanks.indexOf(text.charAt(at)) >= 0 do at += 1

  private def value(): Json =
    skipBlanks()
    peek match
      case '{' => entries('}')(_ => entry())
      case '[' => entries(']')(index => index.toLong -> value())
      case '"' => Text(quoted())
      case _   => word()

  /** What stands between a bracket and its `close`. */
  private def entries(close: Char)(entry: Int => (Key, Json)): Json =
    depth += 1
    if depth > JsonReader.MostDepth then throw NoJson
    at += 1
    val found = mutable.LinkedHashMap.empty[Key, Json]
    skipBlanks()
    if peek == close then at += 1
    else
      // scalafix:off DisableSyntax.var
      var goesOn = true
      // scalafix:on DisableSyntax.var
      while goesOn do
        found += entry(found.size)
        skipBlanks()
        goesOn = peek == ','
        if !goesOn && peek != close then throw NoJson
        at += 1
    depth -= 1
    Entries(found.toVector)

  private def entry(): (Key, Json) =
    skipBlanks()
    if peek != '"' then throw NoJson
    val name = PhpArray.key(quoted())
    skipBlanks()
    if peek != ':' then throw NoJson
    at += 1
    name -> value()

  private def word(): Json =
    val found = JsonReader.Word.findPrefixOf(text.substring(at, (at + 5).min(text.length)))
    found match
      case Some(word) =>
        at += word.length
        word.toLowerCase(java.util.Locale.ROOT) match
          case "null" => Null
          case other  => Truth(other == "true")
      case None => number()

  private def number(): Json =
    val matcher = JsonReader.Number.pattern.matcher(text).region(at, text.length)
    if !matcher.lookingAt() then throw NoJson
    at = matcher.end
    val written = matcher.group.toDouble
    // PHP reads -0 as a whole number, of which there is only one
    Number(if written == 0 && matcher.group == "-0" then 0 else written)

  private def quoted(): String =
    val out = StringBuilder()
    at += 1
    while peek != '"' do
      val char = peek
      at += 1
      if char < ' ' then throw NoJson
      else if char == '\\' then escaped(out)
      else out += char
    at += 1
    out.toString

  private def escaped(out: StringBuilder): Unit =
    val char = peek
    at += 1
    if char == 'u' then
      val unit = hexadecimal()
      if Character.isLowSurrogate(unit) then throw NoJson
      out += unit
      if Character.isHighSurrogate(unit) then
        if !text.startsWith("\\u", at) then throw NoJson
        at += 2
        val low = hexadecimal()
        if !Character.isLowSurrogate(low) then throw NoJson
        out += low
    else
      val index = JsonReader.Escapes.indexOf(char)
      if index < 0 then throw NoJson
      out += JsonReader.Escaped.charAt(index)

  private def hexadecimal(): Char =
    val digits = JsonReader.Digits.findPrefixOf(text.substring(at, (at + 4).min(text.length)))
    at += 4
    digits.fold(throw NoJson)(Integer.parseInt(_, 16).toChar)

private object JsonReader:
  private val Blanks = " \t\n\r"
  private val Escapes = "\"\\/bfnrt"
  private val Escaped = "\"\\/\b\f\n\r\t"
  private val MostDepth = 512

  private val Word = "(?i)(?:null|true|false)".r
  private val Number = "-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?".r
  private val Digits = "[0-9A-Fa-f]{4}".r
