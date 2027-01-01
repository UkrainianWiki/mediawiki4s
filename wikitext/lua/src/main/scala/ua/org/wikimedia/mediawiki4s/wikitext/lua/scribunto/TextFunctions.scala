package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.Escapes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PhpNumber, ScriptPage}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Bool, LuaString, Nil, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Buffer, LuaTable, Meter}

import TextFunctions.*

/** What `mw.text` asks of the host (`TextLibrary.php`). */
private[lua] final class TextFunctions(page: ScriptPage, exchange: Exchange):

  import exchange.{fail, machine, text}

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "unstrip" -> changed("unstrip")(marked => page.withoutTags(page.withEveryNowiki(marked))),
    "unstripNoWiki" -> (call =>
      val change: String => String =
        if isTrue(call(Second)) then page.withEveryNowiki else page.withNowiki(_)(shown)
      changed("unstripNoWiki")(change)(call)
    ),
    "killMarkers" -> changed("killMarkers")(page.withoutTags),
    "getEntityTable" -> (_ => Array(namedCharacters)),
    "jsonEncode" -> encode,
    "jsonDecode" -> decode
  )

  /** The messages are asked for when they are used, so that a page without `mw.text.listToText`
    * needs none.
    */
  def options: LuaTable =
    val table = exchange.table("nowiki_protocols" -> protocols)
    table.metatable = Some(
      exchange.library("__index" -> (call => Array(option(call(Second)))))
    )
    table

  private def option(name: Value): Value = name match
    case name: LuaString =>
      name.raw match
        case "comma"    => text(page.message("comma-separator"))
        case "and"      => text(page.message("and") + page.message("word-separator"))
        case "ellipsis" => text(page.message("ellipsis"))
        case _          => Nil
    case _ => Nil

  /** Patterns for the protocols that a link can begin with, such as `mailto:`. */
  private def protocols: LuaTable =
    val found = page.site.syntax.protocols
      .filter(_.endsWith(":"))
      .map: protocol =>
        val letters = protocol
          .stripSuffix(":")
          .map: char =>
            if char.isLetter then s"[${char.toUpper}${char.toLower}]"
            else if Signs.contains(char) then s"%$char"
            else char.toString
        s"(${letters.mkString}):" -> LuaString.of("%1&#58;")
    exchange.table(found*)

  private def isTrue(value: Value): Boolean = value match
    case Nil | Bool.False => false
    case _                => true

  /** A function that changes a text, whose bytes stay when they are not UTF-8 and hold no mark. */
  private def changed(name: String)(change: String => String)(call: Arguments): Array[Value] =
    val source = exchange.string(name, call, 1)
    machine.meter.steps(source.length.toLong)
    // A character for each byte: marks are ASCII, and so may be what is no UTF-8 beside them
    if source.indexOf(Delete) < 0 then Array(source)
    else
      exchange.parsing(source)
      Utf8.valid(source) match
        case Some(valid) => Array(text(change(valid)))
        case None        => Array(machine.madeOf(page.withoutTags(source.raw)))

  /** What a `<nowiki>` holds, as a page shows it. */
  private def shown(tag: String): String =
    val content = NowikiTag.replaceAllIn(tag, "")
    if content == "0" then "" else Shown.replaceAllIn(content, found => Entities(found.matched))

  private def namedCharacters: LuaTable =
    val all = Escapes.namedCharacters
    machine.meter.steps(all.size.toLong * Meter.StepsOfTable)
    val table = LuaTable(machine.meter, 0, all.size)
    all.foreach((name, characters) => exchange.set(table, s"$name;", LuaString.of(characters)))
    table

  // JSON

  private def flags(name: String, call: Arguments): Int =
    exchange.number(name, call, Second).fold(0)(_.toInt)

  private def encode(call: Arguments): Array[Value] =
    val value = exchange.toPhp(call(1))
    val flags = this.flags("mw.text.jsonEncode", call)
    val out = Buffer(machine)
    val ordered = if (flags & PreserveKeys) == 0 then forWriting(value) else value
    if !Json.write(ordered, (flags & Pretty) != 0, out) then
      fail("mw.text.jsonEncode: Unable to encode value")
    Array(out.text)

  private def decode(call: Arguments): Array[Value] =
    val source = exchange.string("mw.text.jsonDecode", call, 1)
    val flags = this.flags("mw.text.jsonDecode", call)
    exchange.parsing(source)
    val held = exchange.holding()
    val read =
      if (flags & TryFixing) == 0 then Json.read(source, held) else Json.readFixing(source, held)
    read match
      case Left(fault)  => fail(s"mw.text.jsonDecode: ${page.message(fault.message)}")
      case Right(value) =>
        Array(exchange.toLua(if (flags & PreserveKeys) == 0 then forLua(value) else value))

private[lua] object TextFunctions:
  private val Second = 2

  /** What stands before and after a mark. */
  private val Delete = 0x7f

  private val Signs = "()^$%.[]*+?-"

  private val PreserveKeys = 1
  private val TryFixing = 2
  private val Pretty = 4

  private val NowikiTag: Regex = "(?i)</?nowiki[^>]*>".r
  private val Entities =
    Map("-{" -> "-&#123;", "}-" -> "&#125;-", "<" -> "&lt;", ">" -> "&gt;")
  private val Shown: Regex = "-\\{|\\}-|<|>".r

  /** What JSON has as a list, with the numbers from 1 on as in Lua. */
  def forLua(value: Php): Php = value match
    case Php.Entries(all) =>
      val inner = all.map((key, value) => key -> forLua(value))
      Php.Entries(
        if Json.isList(all) then
          inner.zipWithIndex.map: (entry, index) =>
            val (_, value) = entry
            (index + 1L) -> value
        else inner
      )
    case other => other

  /** A table of Lua in the order of its numbers, as a list when they go from 1 on. */
  def forWriting(value: Php): Php = value match
    case Php.Entries(all) =>
      val sorted =
        all.sortBy((key, _) => orderOf(key)).map((key, value) => key -> forWriting(value))
      val isSequence = sorted.iterator.zipWithIndex.forall((entry, index) =>
        val (key, _) = entry
        wholeOf(key).contains(index + 1L)
      )
      Php.Entries(
        if isSequence then
          sorted.zipWithIndex.map: (entry, index) =>
            val (_, value) = entry
            index.toLong -> value
        else sorted
      )
    case other => other

  /** A text counts as the number that it begins with, or as 0. */
  private def orderOf(key: Php.Key): Double = key match
    case number: Long    => number.toDouble
    case name: LuaString => PhpNumber.number(name.utf8)

  private def wholeOf(key: Php.Key): Option[Long] = key match
    case number: Long    => Some(number)
    case name: LuaString =>
      Option.when(name.length > 0 && name.bytes.forall(byte => byte >= '0' && byte <= '9'))(
        PhpNumber.whole(name.raw)
      )
