package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{
  Arguments,
  Frame,
  LuaFunction,
  LuaTable,
  Machine
}

/** What LuaSandbox leaves of Lua's libraries: no files, no programs, no code from a text and
  * nothing that tells about the computer.
  */
private[mediawiki4s] object Libraries:

  /** Sets the global variables of `machine`; `now` is the time for `os`. */
  def open(machine: Machine, now: () => Instant): Unit =
    BaseLibrary.open(machine)
    TableLibrary.open(machine)
    MathLibrary.open(machine)
    StringLibrary.open(machine)
    OsLibrary.open(machine, now)
    TraceLibrary.open(machine)

  /** A global table of functions, in the order of C, by which `pairs` goes. */
  private[lib] def table(machine: Machine, name: String)(
      functions: (String, Arguments => Array[Value])*
  ): LuaTable =
    val made = LuaTable(machine.meter, 0, functions.length)
    functions.foreach: (key, body) =>
      made.set(LuaString.of(key), LuaFunction.host(machine)(body))
    machine.globals.set(LuaString.of(name), made)
    made

  private[lib] val None: Array[Value] = Frame.NoValues
