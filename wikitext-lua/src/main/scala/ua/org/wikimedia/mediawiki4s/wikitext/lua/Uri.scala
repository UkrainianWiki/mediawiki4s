package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.lang.Byte as JByte

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

import Uri.*

/** What `mw.uri` asks of the host (`UriLibrary.php`). */
private[lua] final class Uri(page: ScriptPage, exchange: Exchange):

  import exchange.text

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "anchorEncode" -> (call => Array(text(page.anchor(Utf8.repaired(call.text(1)))))),
    "localUrl" -> address("localurl"),
    "fullUrl" -> address("fullurl"),
    "canonicalUrl" -> address("canonicalurl")
  )

  def options: LuaTable = exchange.table("defaultUrl" -> text(page.ownAddress))

  private def address(function: String)(call: Arguments): Array[Value] =
    val query = exchange.toPhp(call(Second)) match
      case Php.Entries(all) => queryOf(all, None)
      case other            => written(other).utf8
    Array(
      page.address(function, Utf8.repaired(call.text(1)), query).fold[Value](Nil)(text(_))
    )

private[lua] object Uri:
  private val Second = 2

  /** The entries of an array as the query of an address (`wfArrayToCgi`), which stand in the one
    * called `outer` when it is given.
    */
  private def queryOf(entries: Vector[(Php.Key, Php)], outer: Option[String]): String =
    val out = StringBuilder()
    entries.foreach: (key, value) =>
      if !isLeftOut(value) then
        if out.nonEmpty then out += '&'
        val name = nameIn(outer, key)
        value match
          case Php.Entries(inner) => out ++= inner.map(inside(name)).mkString("&")
          case _                  => out ++= pair(name, value)
    out.toString

  /** An entry of the array called `outer`. */
  private def inside(outer: String)(key: Php.Key, value: Php): String =
    val name = nameIn(Some(outer), key)
    value match
      case Php.Entries(all) => queryOf(all, Some(name))
      case _                => pair(name, value)

  private def isLeftOut(value: Php): Boolean =
    value == Php.Null || value == Php.Truth(false)

  private def nameIn(outer: Option[String], key: Php.Key): String =
    val name = Exchange.keyText(key)
    outer.fold(name)(outer => s"$outer[$name]")

  private def pair(name: String, value: Php): String =
    s"${encoded(LuaString.of(name))}=${encoded(written(value))}"

  /** `value` as PHP makes a text of it. */
  private def written(value: Php): LuaString = value match
    case Php.Text(value)               => value
    case Php.Whole(value)              => LuaString.of(value.toString)
    case Php.Real(value)               => LuaString.of(Exchange.written(value))
    case Php.Truth(true)               => LuaString.of("1")
    case Php.Null | Php.Truth(false)   => LuaString.Empty
    case Php.Callable | Php.Entries(_) => throw Unsupported(Kind.NoLuaFunction("mw.uri"))

  /** `urlencode`. */
  private def encoded(text: LuaString): String =
    val out = StringBuilder()
    text.bytes.foreach: byte =>
      val char = JByte.toUnsignedInt(byte).toChar
      if char < Latin && char.isLetterOrDigit || Kept.indexOf(char) >= 0 then out += char
      else if char == ' ' then out += '+'
      else out ++= f"%%${char.toInt}%02X"
    out.toString

  /** The first character that is no ASCII. */
  private val Latin = 0x80
  private val Kept = "-_."
