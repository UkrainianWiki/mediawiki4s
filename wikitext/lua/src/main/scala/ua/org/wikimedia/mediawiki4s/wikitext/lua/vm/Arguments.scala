package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Arithmetic, LuaString, Nil, Value}

/** The arguments of a function of the host, numbered from 1, with the messages of `lauxlib.c` for
  * those that it cannot take.
  */
private[mediawiki4s] final class Arguments(val machine: Machine, val values: Array[Value]):

  def length: Int = values.length

  /** The argument, or nil when there is none. */
  def apply(number: Int): Value = if number <= values.length then values(number - 1) else Nil

  def isGiven(number: Int): Boolean = number <= values.length
  def isNilOrNone(number: Int): Boolean = apply(number) eq Nil

  /** Those from the one after `count` on, numbered from 1 again. */
  def after(count: Int): Arguments = Arguments(machine, values.drop(count))

  def any(number: Int): Value =
    if !isGiven(number) then fail(number, "value expected")
    apply(number)

  def table(number: Int): LuaTable = apply(number) match
    case table: LuaTable => table
    case _               => failType(number, "table")

  def number(number: Int): Double =
    machine.number(apply(number)).getOrElse(failType(number, "number"))

  def number(number: Int, otherwise: Double): Double =
    if isNilOrNone(number) then otherwise else this.number(number)

  def int(number: Int): Int = Arithmetic.toInt(this.number(number))
  def int(number: Int, otherwise: Int): Int = if isNilOrNone(number) then otherwise else int(number)

  def long(number: Int): Long = Arithmetic.toLong(this.number(number))
  def long(number: Int, otherwise: Long): Long =
    if isNilOrNone(number) then otherwise else long(number)

  def text(number: Int): LuaString =
    machine.text(apply(number)).getOrElse(failType(number, "string"))

  // Errors

  /** An error with the place of the call. */
  def fail(message: String): Nothing =
    machine.raise(machine.madeOf(machine.place(1) + message))

  def fail(message: LuaString): Nothing =
    machine.raise(machine.joined(Array(LuaString.ofRaw(machine.place(1)), message)))

  /** `bad argument #1 to 'name' (message)`. */
  def fail(number: Int, message: String): Nothing =
    val called = machine.calledAs
    val name = called.fold("?")(_.text)
    // The subject of a method is no argument for who wrote the call
    val shown = if called.exists(_.isMethod) then number - 1 else number
    if shown == 0 then fail(s"calling '$name' on bad self ($message)")
    else fail(s"bad argument #$shown to '$name' ($message)")

  def failType(number: Int, wanted: String): Nothing =
    val got = if isGiven(number) then apply(number).kind else "no value"
    fail(number, s"$wanted expected, got $got")

/** A function of the host. */
private[mediawiki4s] final class HostFunction private[vm] (
    machine: Machine,
    held: Array[Value],
    body: Arguments => Array[Value]
) extends LuaFunction(machine.meter.newId()):
  machine.meter.take(HostFunction.Bytes)

  private[vm] def addTo(live: Live): Unit =
    live.add(HostFunction.Bytes)
    live.add(held)

  def call(arguments: Array[Value]): Array[Value] =
    machine.enter(Frame.Host)
    machine.meter.steps(Meter.StepsOfHost + arguments.length / Meter.BytesEach)
    val before = machine.holding
    machine.hold(this)
    machine.hold(arguments)
    if arguments.length > Frame.Many then machine.meter.take(Live.ValueBytes * arguments.length)
    val results = body(Arguments(machine, arguments))
    machine.meter.steps(results.length)
    machine.release(before)
    machine.leave()
    results

private object HostFunction:
  private val Bytes = 40L
