package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.util.IdentityHashMap

import scala.annotation.tailrec
import scala.util.control.NoStackTrace

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.Nil

import TableCopy.*

/** Copies a table with all that is in it as Scribunto's `mw.clone` does, step by step, so that the
  * copy has the same order. It is done here since each `{{#invoke}}` copies all global tables.
  */
private[lua] final class TableCopy private (meter: Meter) extends Holder:

  private val copies = IdentityHashMap[LuaTable, LuaTable](Expected)

  /** The copies that are there so far; what they hold beside one another is the program's. */
  private[lua] def addTo(live: Live): Unit = copies.values.forEach(live.add(_))

  private def copied(table: LuaTable, depth: Int): LuaTable =
    if depth > MostDepth then throw NotPlain
    val copy = LuaTable(meter, 0, 0)
    copies.put(table, copy)
    table.metatable.foreach: metatable =>
      if Watched.exists(event => metatable.get(event) ne Nil) then throw NotPlain
      copy.metatable = Some(ofTable(metatable, depth))
      copy.hidesMetatable = table.hidesMetatable
    val layout = table.layout()
    copy.begin(layout)
    @tailrec def walk(place: Int): Unit =
      if place >= 0 then
        val value = table.valueAt(place) match
          case inner: LuaTable => ofTable(inner, depth)
          case other           => other
        copy.fill(layout(place), value)
        walk(table.after(place))
    walk(table.after(-1))
    copy

  private def ofTable(table: LuaTable, depth: Int): LuaTable =
    Option(copies.get(table)).getOrElse(copied(table, depth + 1))

private[lua] object TableCopy:

  /** `table` copied, or `None` for one that Lua must copy itself: with metamethods that have a say
    * in it, or with more tables in one another than there is room for.
    */
  def of(table: LuaTable, machine: Machine): Option[LuaTable] =
    val copy = TableCopy(machine.meter)
    machine.hold(copy)
    val made =
      try Some(copy.copied(table, 0))
      catch case NotPlain => None
    machine.release()
    made

  private val Watched = Vector(Events.Pairs, Events.NewIndex, Events.Metatable)
  private val MostDepth = 100

  /** The global tables are about 80. */
  private val Expected = 128

  private object NotPlain extends RuntimeException with NoStackTrace
