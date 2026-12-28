package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Sized, Value}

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
