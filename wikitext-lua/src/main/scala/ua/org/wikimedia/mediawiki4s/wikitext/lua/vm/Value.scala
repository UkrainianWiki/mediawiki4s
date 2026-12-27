package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.lang.Double as JDouble

/** A value of Lua: [[Nil]], a [[Bool]], a [[Num]], a [[LuaString]], a [[LuaTable]] or a
  * [[LuaFunction]].
  */
private[mediawiki4s] abstract class Value:

  /** The name of its type, as `type` gives it. */
  def kind: String

  /** Whether a condition takes it for true: all but `nil` and `false`. */
  def isTrue: Boolean = true

private[mediawiki4s] object Nil extends Value:
  def kind: String = "nil"
  override def isTrue: Boolean = false

private[mediawiki4s] final class Bool private (val value: Boolean) extends Value:
  def kind: String = "boolean"
  override def isTrue: Boolean = value

private[mediawiki4s] object Bool:
  val True: Bool = new Bool(true)
  val False: Bool = new Bool(false)
  def apply(value: Boolean): Bool = if value then True else False

/** A number, equal to another by C's `==`: `-0` is `0`, and a NaN is not even itself. */
private[mediawiki4s] final class Num(val value: Double) extends Value:
  def kind: String = "number"

private[mediawiki4s] object Num:

  /** So many whole numbers from 0 on are made once. */
  private val Kept = 1024
  private val kept = Array.tabulate(Kept)(n => new Num(n.toDouble))

  /** What C gives for `0/0` on the computers of a wiki, written `-nan`: a calculation that has no
    * result must give this one, since Java does not tell which NaN it makes.
    */
  val NegativeNaN: Double = JDouble.longBitsToDouble(0xfff8000000000000L)
  val PositiveNaN: Double = JDouble.longBitsToDouble(0x7ff8000000000000L)

  def apply(value: Double): Num = new Num(value)
  def apply(value: Int): Num =
    if value >= 0 && value < Kept then kept(value) else new Num(value.toDouble)

/** A function, of Lua or of the host. `id` tells when it was made, see [[LuaTable]]. */
private[mediawiki4s] abstract class LuaFunction(val id: Int) extends Sized:
  def kind: String = "function"

  /** Adds its size and what it holds. */
  private[vm] def addTo(live: Live): Unit

  /** Calls it as an instruction of Lua does. Who calls from a function of the host uses
    * [[Machine.invoke]]. Neither side may change an array that the other has.
    */
  def call(arguments: Array[Value]): Array[Value]

private[mediawiki4s] object LuaFunction:
  def host(machine: Machine)(body: Arguments => Array[Value]): LuaFunction =
    HostFunction(machine, Frame.NoValues, body)

  /** A function that holds `values`. */
  def holding(machine: Machine, values: Array[Value])(
      body: Arguments => Array[Value]
  ): LuaFunction = HostFunction(machine, values, body)
