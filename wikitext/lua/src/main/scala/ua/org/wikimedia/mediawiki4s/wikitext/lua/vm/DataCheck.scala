package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Bool, LuaString, Num, Value}

import DataCheck.*

/** Looks through the data of `mw.loadData` as Scribunto's `validateData` does, in the same order,
  * with the same table of those seen and for the same work. It is done here since nearly every page
  * loads tables of thousands of values.
  */
private[lua] final class DataCheck private (machine: Machine, seen: LuaTable, globals: LuaTable):

  private val meter = machine.meter

  // Lua finds these anew each time
  private val stepsOfType = stepsToFind("type")
  private val stepsOfNew = StepsOfNew + stepsToFind("getmetatable") + stepsToFind("pairs")

  private def stepsToFind(name: String): Long =
    val before = meter.count
    globals.get(LuaString.of(name)): Unit
    meter.count - before

  private def isPlain(value: Value, depth: Int): Boolean =
    meter.steps(StepsOfValue + stepsOfType)
    value match
      case table: LuaTable             => isPlainTable(table, depth)
      case _: (LuaString | Num | Bool) => true
      case _                           => false

  private def isPlainTable(table: LuaTable, depth: Int): Boolean =
    meter.steps(StepsOfTable)
    if seen.get(table) eq Bool.True then true
    else if depth == MostDepth || table.metatable.isDefined then false
    else
      seen.set(table, Bool.True)
      meter.steps(stepsOfNew)
      // scalafix:off DisableSyntax.var
      var place = table.after(-1)
      var isPlainSoFar = true
      while isPlainSoFar && place >= 0 do
        meter.steps(StepsOfPass + stepsOfType)
        val key = table.keyAt(place)
        isPlainSoFar = !key.isInstanceOf[LuaTable] && isPlain(key, depth) &&
          isPlain(table.valueAt(place), depth + 1)
        if isPlainSoFar then place = machine.placeAfter(table, key)
      // scalafix:on DisableSyntax.var
      isPlainSoFar

private[lua] object DataCheck:

  /** Whether nothing is wrong with `data`. What is wrong, or a table that lies too deep, is for Lua
    * to look at.
    */
  def isPlain(data: Value, globals: LuaTable, machine: Machine): Boolean =
    val seen = LuaTable(machine.meter, 0, 0)
    machine.hold(seen)
    val isPlain = DataCheck(machine, seen, globals).isPlain(data, 0)
    machine.release()
    isPlain

  /** The variable of `mw.loadData` that has Scribunto's own. */
  val Name: LuaString = LuaString.of("validateData")

  private val MostDepth = 100

  // What Lua's own counts, beside what it takes to find the global functions
  private val StepsOfValue = 21
  private val StepsOfPass = 26
  private val StepsOfTable = 10

  /** Of a table that it has not seen. */
  private val StepsOfNew = 22
