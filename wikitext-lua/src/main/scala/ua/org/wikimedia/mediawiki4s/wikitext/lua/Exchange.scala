package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpNumber
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

/** What passes between Lua and the functions of the host: values, errors and tables of functions
  * (`data_conversion.c` of LuaSandbox and `LibraryBase` of Scribunto).
  */
private[lua] final class Exchange(val machine: Machine):
  import Exchange.*

  // Tables

  def table(entries: (String, Value)*): LuaTable =
    val table = LuaTable(machine.meter, 0, entries.size)
    entries.foreach((name, value) => set(table, name, value))
    table

  def library(functions: (String, Arguments => Array[Value])*): LuaTable =
    val table = LuaTable(machine.meter, 0, functions.size)
    functions.foreach((name, body) => set(table, name, LuaFunction.host(machine)(body)))
    table

  def field(table: LuaTable, name: String): Value = table.get(LuaString.of(name))

  def set(table: LuaTable, name: String, value: Value): Unit =
    table.set(LuaString.of(name), value)

  // Texts and errors

  def text(text: String): LuaString = machine.made(text.getBytes(UTF_8))

  /** An error that a module may catch. */
  def fail(message: String): Nothing = machine.raise(text(message))

  /** `bad argument #1 to 'name' (message)`. */
  def fail(name: String, number: Int, message: String): Nothing =
    fail(s"bad argument #$number to '$name' ($message)")

  def failType(name: String, number: Int, wanted: String, got: Value): Nothing =
    fail(name, number, s"$wanted expected, got ${got.kind}")

  /** An argument that must be a text and no number. */
  def string(name: String, call: Arguments, number: Int): LuaString = call(number) match
    case text: LuaString => text
    case other           => failType(name, number, "string", other)

  /** An argument that may be left out. */
  def number(name: String, call: Arguments, number: Int): Option[Double] = call(number) match
    case Nil         => None
    case number: Num => Some(number.value)
    case other       => failType(name, number, "number", other)

  // Calls

  /** Calls a function that the host was given. An error in it comes without its place, and as
    * another when it is no text.
    */
  def callBack(function: Value, arguments: Array[Value]): Array[Value] =
    try machine.invoke(function, arguments)
    catch case error: LuaError => fail(withoutPlace(error.value))

  private def withoutPlace(error: Value): String = error match
    case text: LuaString =>
      text.utf8 match
        case ScriptRun.Placed(_, _, message) => message
        case message                         => message
    case number: Num => NumberText.written(number.value)
    case _           => "unknown error"

  // Values

  /** `value` as PHP gets it. A table must have no two keys that are one for PHP, and must not stand
    * in it twice.
    */
  def toPhp(value: Value): Php = toPhp(value, java.util.IdentityHashMap())

  private def toPhp(value: Value, seen: Seen): Php = value match
    case text: LuaString   => Php.Text(text)
    case number: Num       => Php.number(number.value)
    case truth: Bool       => Php.Truth(truth eq Bool.True)
    case table: LuaTable   => entries(table, seen)
    case _: LuaFunction    => Php.Callable
    case _                 => Php.Null

  private def entries(table: LuaTable, seen: Seen): Php =
    if Option(seen.put(table, table)).isDefined then
      fail("Cannot pass circular reference to PHP")
    val found = mutable.LinkedHashMap.empty[Php.Key, Php]
    def add(key: Value, value: Value): Unit =
      machine.meter.steps(Meter.StepsOfTable)
      val inner = toPhp(value, seen)
      val name = keyOf(key)
      if found.contains(name) then
        fail(s"Collision for array key ${keyText(name)} when passing data from Lua to PHP")
      found += name -> inner
    pairsOf(table) match
      case Some(pairs) => walk(pairs, table)(add)
      case None        =>
        @tailrec def from(place: Int): Unit =
          if place >= 0 then
            add(table.keyAt(place), table.valueAt(place))
            from(table.after(place))
        from(table.after(-1))
    Php.Entries(found.toVector)

  private def pairsOf(table: LuaTable): Option[Value] =
    table.metatable.map(_.get(Pairs)).filterNot(_ eq Nil)

  /** Goes through `table` by its own `__pairs`. */
  private def walk(pairs: Value, table: LuaTable)(add: (Value, Value) => Unit): Unit =
    val begun = callBack(pairs, Array(table))
    val next = begun.lift(0).getOrElse(Nil)
    val state = begun.lift(1).getOrElse(Nil)
    machine.hold(begun)
    @tailrec def from(last: Value): Unit =
      val found = callBack(next, Array(state, last))
      val key = found.lift(0).getOrElse(Nil)
      if key ne Nil then
        add(key, found.lift(1).getOrElse(Nil))
        from(key)
    from(begun.lift(Third).getOrElse(Nil))
    machine.release()

  private def keyOf(key: Value): Php.Key = key match
    case text: LuaString => Php.keyOf(text)
    case number: Num     =>
      val value = number.value
      if value == math.rint(value) && math.abs(value) < TooLong then value.toLong
      else Php.keyOf(LuaString.of(NumberText.written(value)))
    case other =>
      fail(s"Cannot use ${other.kind} as an array key when passing data from Lua to PHP")

  /** What `value` is in Lua. */
  def toLua(value: Php): Value = value match
    case Php.Null | Php.Callable => Nil
    case Php.Truth(value)        => Bool(value)
    case Php.Whole(value)        => Num(value.toDouble)
    case Php.Real(value)         => Num(value)
    case Php.Text(value)         => machine.made(value.bytes)
    case Php.Entries(all)        =>
      val table = LuaTable(machine.meter, 0, 0)
      machine.hold(table)
      all.foreach((key, value) => table.set(valueOf(key), toLua(value)))
      machine.release()
      table

private[lua] object Exchange:

  private type Seen = java.util.IdentityHashMap[LuaTable, LuaTable]

  private val Pairs = LuaString.of("__pairs")

  private val Third = 2

  /** The first number that is more than a `Long`. */
  private val TooLong = 9223372036854775808.0

  def valueOf(key: Php.Key): Value = key match
    case number: Long    => Num(number.toDouble)
    case name: LuaString => name

  def keyText(key: Php.Key): String = key match
    case number: Long    => number.toString
    case name: LuaString => name.utf8

  /** A number as PHP writes it. */
  def written(number: Double): String = Php.number(number) match
    case Php.Whole(value) => value.toString
    case _                => PhpNumber.text(number)
