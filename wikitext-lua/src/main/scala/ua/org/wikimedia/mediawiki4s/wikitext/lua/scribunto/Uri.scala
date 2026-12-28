package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.lang.Byte as JByte

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Nil, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Buffer, LuaTable}

import Uri.*

/** What `mw.uri` asks of the host (`UriLibrary.php`). */
private[lua] final class Uri(page: ScriptPage, exchange: Exchange):

  import exchange.{machine, text}

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "anchorEncode" -> (call => Array(text(page.anchor(parsed(call.text(1)))))),
    "localUrl" -> address("localurl"),
    "fullUrl" -> address("fullurl"),
    "canonicalUrl" -> address("canonicalurl")
  )

  def options: LuaTable = exchange.table("defaultUrl" -> text(page.ownAddress))

  private def address(function: String)(call: Arguments): Array[Value] =
    Array(
      page
        .address(function, parsed(call.text(1)), parsed(query(call(Second))))
        .fold[Value](Nil)(text(_))
    )

  /** The query that `value` is, or that the table `value` makes. */
  def query(value: Value): LuaString = exchange.toPhp(value) match
    case Php.Entries(all) =>
      val out = Buffer(machine)
      writeQuery(all, None, out)
      out.text
    case other => written(other)

  private def parsed(text: LuaString): String =
    exchange.parsing(text)
    Utf8.repaired(text)

private[lua] object Uri:
  private val Second = 2

  /** Writes the entries of an array as the query of an address (`wfArrayToCgi`), which stand in the
    * one called `outer` when it is given.
    */
  private def writeQuery(
      entries: Vector[(Php.Key, Php)],
      outer: Option[String],
      out: Buffer
  ): Unit =
    val start = out.length
    entries.foreach: (key, value) =>
      if !isLeftOut(value) then
        if out.length > start then out.write('&')
        val name = nameIn(outer, key)
        value match
          case Php.Entries(inner) =>
            inner.iterator.zipWithIndex.foreach: (entry, index) =>
              val (key, value) = entry
              if index > 0 then out.write('&')
              value match
                case Php.Entries(all) => writeQuery(all, Some(nameIn(Some(name), key)), out)
                case _                => writePair(nameIn(Some(name), key), value, out)
          case _ => writePair(name, value, out)

  private def isLeftOut(value: Php): Boolean =
    value == Php.Null || value == Php.Truth(false)

  private def nameIn(outer: Option[String], key: Php.Key): String =
    val name = Exchange.keyText(key)
    outer.fold(name)(outer => s"$outer[$name]")

  private def writePair(name: String, value: Php, out: Buffer): Unit =
    writeEncoded(LuaString.of(name), out)
    out.write('=')
    writeEncoded(written(value), out)

  /** `value` as PHP makes a text of it. */
  private def written(value: Php): LuaString = value match
    case Php.Text(value)               => value
    case Php.Whole(value)              => LuaString.of(value.toString)
    case Php.Real(value)               => LuaString.of(Exchange.written(value))
    case Php.Truth(true)               => LuaString.of("1")
    case Php.Null | Php.Truth(false)   => LuaString.Empty
    case Php.Callable | Php.Entries(_) => throw Unsupported(Kind.NoLuaFunction("mw.uri"))

  /** `urlencode`. */
  private def writeEncoded(text: LuaString, out: Buffer): Unit =
    text.bytes.foreach: byte =>
      val char = JByte.toUnsignedInt(byte).toChar
      if char < Latin && char.isLetterOrDigit || Kept.indexOf(char) >= 0 then out.write(char)
      else if char == ' ' then out.write('+')
      else out.write(f"%%${char.toInt}%02X")

  /** The first character that is no ASCII. */
  private val Latin = 0x80
  private val Kept = "-_."
