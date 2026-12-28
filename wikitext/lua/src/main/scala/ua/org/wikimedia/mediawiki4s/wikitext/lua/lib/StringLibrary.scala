package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Num, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, Events, LuaTable, Machine, Meter}

/** LuaSandbox's `luasandbox_lstrlib.c`. */
private[lib] object StringLibrary:
  // The numbers of arguments
  // scalafix:off NoMagicNumber

  def open(machine: Machine): Unit =
    val library = Libraries.table(machine, "string")(
      "byte" -> byte,
      "char" -> char,
      "find" -> (Patterns.find(_)),
      "format" -> Formats.format,
      "gfind" -> (Patterns.walk(_)),
      "gmatch" -> (Patterns.walk(_)),
      "gsub" -> (Patterns.replace(_)),
      "len" -> (arguments => Array(Num(arguments.text(1).length))),
      "lower" -> (changed(_, letter => if isIn(letter, 'A', 'Z') then letter + Case else letter)),
      "match" -> (Patterns.matched(_)),
      "rep" -> repeated,
      "reverse" -> reversed,
      "sub" -> part,
      "upper" -> (changed(_, letter => if isIn(letter, 'a', 'z') then letter - Case else letter))
    )
    library.set(LuaString.of("gfind"), library.get(LuaString.of("gmatch")))
    val metatable = LuaTable(machine.meter, 0, 1)
    metatable.set(Events.Index, library)
    machine.texts = Some(metatable)

  private val Case = 'a' - 'A'
  private val ByteMask = 0xff

  private def isIn(letter: Int, first: Char, last: Char): Boolean =
    letter >= first && letter <= last

  private def made(arguments: Arguments, bytes: Array[Byte]): Array[Value] =
    Array(arguments.machine.made(bytes))

  private def changed(arguments: Arguments, change: Int => Int): Array[Value] =
    each(arguments, (bytes, index) => change(bytes(index)))

  private def reversed(arguments: Arguments): Array[Value] =
    each(arguments, (bytes, index) => bytes(bytes.length - 1 - index))

  // scalafix:off DisableSyntax.var
  /** A text as long as the first argument. */
  private def each(arguments: Arguments, byte: (Array[Byte], Int) => Int): Array[Value] =
    val bytes = arguments.text(1).bytes
    arguments.machine.meter.steps(bytes.length / Meter.BytesEach)
    val result = new Array[Byte](bytes.length)
    var index = 0
    while index < bytes.length do
      result(index) = byte(bytes, index).toByte
      index += 1
    made(arguments, result)

  /** A place in a text, which from the end is negative. */
  private[lib] def place(asked: Long, length: Int): Long =
    (if asked < 0 then asked + length + 1 else asked).max(0)

  private def part(arguments: Arguments): Array[Value] =
    val text = arguments.text(1)
    val from = place(arguments.long(2), text.length).max(1)
    val to = place(arguments.long(3, -1), text.length).min(text.length)
    if from > to then Array(LuaString.Empty)
    else if from == 1 && to == text.length then Array(text)
    else Array(arguments.machine.cut(text.bytes, from.toInt - 1, to.toInt))

  private def repeated(arguments: Arguments): Array[Value] =
    val text = arguments.text(1)
    val times = arguments.int(2).max(0)
    if times == 0 || text.length == 0 then Array(LuaString.Empty)
    else
      val meter = arguments.machine.meter
      val length = text.length.toLong * times
      meter.take(length)
      meter.steps(times / Meter.BytesEach + length / Meter.BytesOfStep)
      val bytes = new Array[Byte](Math.toIntExact(length))
      System.arraycopy(text.bytes, 0, bytes, 0, text.length)
      var done = text.length
      while done < bytes.length do
        System.arraycopy(bytes, 0, bytes, done, done.min(bytes.length - done))
        done += done.min(bytes.length - done)
      Array(LuaString(bytes))
  // scalafix:on DisableSyntax.var

  private def byte(arguments: Arguments): Array[Value] =
    val text = arguments.text(1)
    val first = place(arguments.long(2, 1), text.length)
    val from = first.max(1)
    val to = place(arguments.long(3, first), text.length).min(text.length)
    if from > to then Libraries.None
    else
      if to - from + 1 + arguments.length > Machine.MostValues then
        arguments.fail("stack overflow (string slice too long)")
      Array.tabulate((to - from + 1).toInt): offset =>
        Num(text.bytes(from.toInt - 1 + offset) & ByteMask)

  private def char(arguments: Arguments): Array[Value] =
    val bytes = Array.tabulate(arguments.length): index =>
      val code = arguments.int(index + 1)
      if (code & ByteMask) != code then arguments.fail(index + 1, "invalid value")
      code.toByte
    made(arguments, bytes)
