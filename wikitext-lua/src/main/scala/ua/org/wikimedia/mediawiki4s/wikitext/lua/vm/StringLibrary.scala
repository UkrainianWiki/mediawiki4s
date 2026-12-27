package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

/** LuaSandbox's `luasandbox_lstrlib.c`. */
private[vm] object StringLibrary:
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
      "reverse" -> (arguments => made(arguments, arguments.text(1).bytes.reverse)),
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
    made(arguments, arguments.text(1).bytes.map(byte => change(byte).toByte))

  /** A place in a text, which from the end is negative. */
  private[vm] def place(asked: Long, length: Int): Long =
    (if asked < 0 then asked + length + 1 else asked).max(0)

  private def part(arguments: Arguments): Array[Value] =
    val text = arguments.text(1)
    val from = place(arguments.long(2), text.length).max(1)
    val to = place(arguments.long(3, -1), text.length).min(text.length)
    if from > to then Array(LuaString.Empty)
    else if from == 1 && to == text.length then Array(text)
    else made(arguments, text.bytes.slice(from.toInt - 1, to.toInt))

  private def repeated(arguments: Arguments): Array[Value] =
    val text = arguments.text(1)
    val times = arguments.int(2).max(0)
    if times == 0 || text.length == 0 then Array(LuaString.Empty)
    else
      val meter = arguments.machine.meter
      val length = text.length.toLong * times
      meter.take(length)
      meter.steps(length / Meter.BytesOfStep)
      val bytes = new Array[Byte](Math.toIntExact(length))
      Iterator
        .range(0, bytes.length, text.length)
        .foreach(at => text.bytes.copyToArray(bytes, at))
      Array(LuaString(bytes))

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
