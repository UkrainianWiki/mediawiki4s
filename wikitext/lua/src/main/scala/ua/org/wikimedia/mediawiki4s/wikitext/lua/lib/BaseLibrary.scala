package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

/** The functions of `lbaselib.c` that LuaSandbox leaves to a program, with its own `tostring`,
  * `pcall`, `xpcall`, `unpack`, `pairs` and `ipairs`.
  */
private[lua] object BaseLibrary:
  // The numbers of arguments
  // scalafix:off NoMagicNumber

  def open(machine: Machine): Unit =
    def function(body: Arguments => Array[Value]) = LuaFunction.host(machine)(body)
    val next = function(this.next)
    val nextItem = function(this.nextItem)
    machine.walker = Some(next)
    val functions = Vector[(String, Arguments => Array[Value])](
      "assert" -> assert,
      "error" -> error,
      "getfenv" -> getEnvironment,
      "getmetatable" -> getMetatable,
      "pcall" -> protectedCall,
      "rawequal" -> rawEqual,
      "rawget" -> rawGet,
      "rawset" -> rawSet,
      "select" -> select,
      "setfenv" -> setEnvironment,
      "setmetatable" -> setMetatable,
      "tonumber" -> toNumber,
      "tostring" -> (arguments => Array(text(arguments))),
      "type" -> (arguments => Array(Kinds(arguments.any(1).kind))),
      "unpack" -> unpack,
      "xpcall" -> protectedCallWithHandler,
      "pairs" -> (walked(_, Events.Pairs, next, Nil)),
      "ipairs" -> (walked(_, Events.Ipairs, nextItem, Num(0)))
    )
    val globals = machine.globals
    functions.foreach((name, body) => globals.set(LuaString.of(name), function(body)))
    globals.set(LuaString.of("next"), next)
    globals.set(LuaString.of("_G"), globals)
    globals.set(LuaString.of("_VERSION"), LuaString.of("Lua 5.1"))

  /** What `type` gives, one text for each kind as in C. Machines share them, so nobody counts them.
    */
  private val Kinds: Map[String, LuaString] =
    Vector("nil", "boolean", "number", "string", "table", "function")
      .map: kind =>
        val text = LuaString.of(kind)
        text.found = Sized.OfChunk
        kind -> text
      .toMap

  private def none: Array[Value] = Frame.NoValues

  // Errors

  private def assert(arguments: Arguments): Array[Value] =
    if arguments.any(1).isTrue then arguments.values
    else
      arguments.machine.meter.steps(arguments(2) match
        case text: LuaString => text.length / Meter.BytesSearched
        case _               => 0)
      arguments.fail(
        if arguments.isNilOrNone(2) then LuaString.of("assertion failed!")
        else arguments.text(2).untilZero
      )

  private def error(arguments: Arguments): Array[Value] =
    val level = arguments.int(2, 1)
    val value = arguments(1)
    val placed =
      for
        message <- arguments.machine.text(value)
        if level > 0
      yield arguments.machine.joined(
        Array(LuaString.ofRaw(arguments.machine.place(level)), message)
      )
    arguments.machine.raise(placed.getOrElse(value))

  private def protectedCall(arguments: Arguments): Array[Value] =
    val function = arguments.any(1)
    val machine = arguments.machine
    outcome(machine.guarded(None)(machine.invoke(function, arguments.values.drop(1))))

  private def protectedCallWithHandler(arguments: Arguments): Array[Value] =
    arguments.any(2): Unit
    val (function, handler) = (arguments(1), arguments(2))
    val machine = arguments.machine
    val wrapped = LuaFunction.host(machine): error =>
      machine.guarded(None)(machine.invoke(handler, error.values)) match
        case Right(values) => values
        case Left(another) => machine.stop(LuaError(another).getMessage)
    outcome(machine.guarded(Some(wrapped))(machine.invoke(function, none)))

  private def outcome(result: Either[Value, Array[Value]]): Array[Value] = result match
    case Right(values) => Bool.True +: values
    case Left(error)   => Array(Bool.False, error)

  // Tables

  private def next(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    val place = arguments.machine.placeAfter(table, arguments(2))
    if place < 0 then Array(Nil) else Array(table.keyAt(place), table.valueAt(place))

  private def nextItem(arguments: Arguments): Array[Value] =
    val index = arguments.int(2)
    val value = arguments.table(1).get(index + 1)
    if value eq Nil then none else Array(Num(index + 1), value)

  private val WalkedBy = 3

  /** `pairs` or `ipairs`: what a loop needs, by the metamethod `event` if there is one. */
  private def walked(
      arguments: Arguments,
      event: LuaString,
      function: LuaFunction,
      from: Value
  ): Array[Value] =
    arguments.machine.metafield(arguments(1), event) match
      case Nil =>
        val table = arguments.table(1)
        arguments.machine.needRoom()
        Array(function, table, from)
      case handler =>
        arguments.machine.invoke(handler, Array(arguments(1))).take(WalkedBy).padTo(WalkedBy, Nil)

  private def rawEqual(arguments: Arguments): Array[Value] =
    val one = arguments.any(1)
    Array(Bool(arguments.machine.isSame(one, arguments.any(2))))

  private def rawGet(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    Array(table.get(arguments.any(2)))

  private def rawSet(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    val key = arguments.any(2)
    arguments.machine.put(table, key, arguments.any(3))
    Array(table)

  private def getMetatable(arguments: Arguments): Array[Value] =
    val value = arguments.any(1)
    val isHidden = value match
      case table: LuaTable => table.hidesMetatable
      case _               => false
    arguments.machine.metatable(value).filterNot(_ => isHidden) match
      case None        => Array(Nil)
      case Some(table) =>
        val shown = table.get(Events.Metatable)
        Array(if shown eq Nil then table else shown)

  private def setMetatable(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    val metatable = arguments(2) match
      case table: LuaTable             => Some(table)
      case Nil if arguments.isGiven(2) => None
      case _                           => arguments.fail(2, "nil or table expected")
    if arguments.machine.metafield(table, Events.Metatable) ne Nil then
      arguments.fail("cannot change a protected metatable")
    table.metatable = metatable
    table.hidesMetatable = false
    Array(table)

  private def unpack(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    val from = arguments.int(2, 1)
    val to = if arguments.isNilOrNone(3) then table.length else arguments.int(3)
    val count = to.toLong - from + 1
    if count <= 0 then none
    else if count + arguments.length > Machine.MostValues then
      arguments.fail("too many results to unpack")
    else Array.tabulate(count.toInt)(offset => table.get(from + offset))

  private def select(arguments: Arguments): Array[Value] = arguments(1) match
    case text: LuaString if text.length > 0 && text.bytes(0) == '#' =>
      Array(Num(arguments.length - 1))
    case _ =>
      val asked = arguments.int(1)
      val from =
        if asked < 0 then arguments.length + asked else asked.min(arguments.length)
      if from < 1 then arguments.fail(1, "index out of range")
      arguments.values.drop(from)

  // Texts and numbers

  /** What `tostring` gives: of a table or a function only its type, not where it is. */
  private[lib] def text(arguments: Arguments): Value =
    val value = arguments.any(1)
    arguments.machine.metafield(value, Events.Text) match
      case Nil =>
        value match
          case bool: Bool => LuaString.of(bool.value.toString)
          case other      => arguments.machine.text(other).getOrElse(LuaString.of(other.kind))
      case function => arguments.machine.first(arguments.machine.invoke(function, Array(value)))

  private val Decimal = 10

  private def toNumber(arguments: Arguments): Array[Value] =
    val base = arguments.int(2, Decimal)
    val number =
      if base == Decimal then arguments.machine.number(arguments.any(1))
      else
        val text = arguments.text(1)
        if base < 2 || base > Character.MAX_RADIX then arguments.fail(2, "base out of range")
        arguments.machine.meter.steps(Meter.StepsOfNumber + text.length)
        NumberText.readWhole(text, base)
    Array(number.fold(Nil)(Num(_)))

  // Environments

  /** The function at a level of the calls, `None` for one of the host. */
  private def atLevel(arguments: Arguments, level: Int): Option[Closure] =
    if level < 0 then arguments.fail(1, "level must be non-negative")
    arguments.machine.frame(level) match
      case Machine.Level.Running(frame, _) => Option.when(!frame.isHost)(frame.running)
      case Machine.Level.None              => arguments.fail(1, "invalid level")
      case Machine.Level.Gone              =>
        arguments.fail(s"no function environment for tail call at level $level")

  private def getEnvironment(arguments: Arguments): Array[Value] =
    val closure = arguments(1) match
      case closure: Closure => Some(closure)
      case _: LuaFunction   => None
      case _                => atLevel(arguments, arguments.int(1, 1))
    Array(closure.fold(arguments.machine.globals)(_.environment))

  private def setEnvironment(arguments: Arguments): Array[Value] =
    val table = arguments.table(2)
    val closure = arguments(1) match
      case closure: Closure => Some(closure)
      case _: LuaFunction   => None
      case _                => atLevel(arguments, arguments.int(1))
    if arguments.machine.number(arguments(1)).contains(0.0) then
      arguments.machine.globals = table
      none
    else
      closure match
        case Some(changed) =>
          changed.environment = table
          Array(changed)
        case None =>
          arguments.fail("'setfenv' cannot change environment of given object")
