package ua.org.wikimedia.mediawiki4s.wikitext.lua.lib

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Nil, Num, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{
  Arguments,
  Buffer,
  LuaFunction,
  LuaTable,
  Machine
}

/** `ltablib.c`. */
private[lib] object TableLibrary:
  // The numbers of arguments
  // scalafix:off NoMagicNumber

  def open(machine: Machine): Unit =
    Libraries.table(machine, "table")(
      "concat" -> concat,
      "foreach" -> foreach,
      "foreachi" -> foreachItem,
      "getn" -> (arguments => Array(Num(arguments.table(1).length))),
      "maxn" -> largestIndex,
      "insert" -> insert,
      "remove" -> remove,
      "setn" -> setLength,
      "sort" -> sort
    ): Unit

  // scalafix:off DisableSyntax.var
  private def concat(arguments: Arguments): Array[Value] =
    val separator = if arguments.isNilOrNone(2) then LuaString.Empty else arguments.text(2)
    val table = arguments.table(1)
    val from = arguments.int(3, 1)
    val to = if arguments.isNilOrNone(4) then table.length else arguments.int(4)
    val joined = Buffer(arguments.machine)
    // The last may be the largest number there is
    var index = from.toLong
    while index <= to do
      joined.write(item(arguments, table, index.toInt))
      if index != to then joined.write(separator)
      index += 1
    Array(joined.text)
  // scalafix:on DisableSyntax.var

  private def item(arguments: Arguments, table: LuaTable, index: Int): LuaString =
    val machine = arguments.machine
    machine.meter.step()
    val value = table.get(index)
    machine
      .text(value)
      .getOrElse(
        arguments.fail(s"invalid value (${value.kind}) at index $index in table for 'concat'")
      )

  private def function(arguments: Arguments): LuaFunction = arguments(2) match
    case function: LuaFunction => function
    case _                     => arguments.failType(2, "function")

  /** The first result that is not nil ends the walk. */
  private def walked(results: Iterator[Value]): Array[Value] =
    results.find(_ ne Nil).fold(Libraries.None)(Array(_))

  private def foreach(arguments: Arguments): Array[Value] =
    val machine = arguments.machine
    val table = arguments.table(1)
    val body = function(arguments)
    walked:
      Iterator
        .unfold[Value, Value](Nil): key =>
          val place = machine.placeAfter(table, key)
          Option.when(place >= 0):
            val next = table.keyAt(place)
            (machine.first(machine.invoke(body, Array(next, table.valueAt(place)))), next)

  private def foreachItem(arguments: Arguments): Array[Value] =
    val machine = arguments.machine
    val table = arguments.table(1)
    val length = table.length
    val body = function(arguments)
    walked:
      Iterator
        .range(1, length + 1)
        .map(index => machine.first(machine.invoke(body, Array(Num(index), table.get(index)))))

  // scalafix:off DisableSyntax.var
  private def largestIndex(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    var largest = 0.0
    var place = table.after(-1)
    while place >= 0 do
      arguments.machine.meter.step()
      table.keyAt(place) match
        case number: Num if number.value > largest => largest = number.value
        case _                                     => ()
      place = table.after(place)
    Array(Num(largest))
  // scalafix:on DisableSyntax.var

  private def setLength(arguments: Arguments): Array[Value] =
    arguments.table(1): Unit
    arguments.fail("'setn' is obsolete")

  private def insert(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    val end = table.length + 1
    arguments.length match
      case 2 => table.set(end, arguments(2))
      case 3 =>
        val index = arguments.int(2)
        Iterator
          .range(end.max(index), index, -1)
          .foreach: to =>
            arguments.machine.meter.step()
            table.set(to, table.get(to - 1))
        table.set(index, arguments(3))
      case _ => arguments.fail("wrong number of arguments to 'insert'")
    Libraries.None

  private def remove(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    val end = table.length
    val index = arguments.int(2, end)
    if index < 1 || index > end then Libraries.None
    else
      val removed = table.get(index)
      Iterator
        .range(index, end)
        .foreach: to =>
          arguments.machine.meter.step()
          table.set(to, table.get(to + 1))
      table.set(end, Nil)
      Array(removed)

  private def sort(arguments: Arguments): Array[Value] =
    val table = arguments.table(1)
    val length = table.length
    val machine = arguments.machine
    val isBefore: (Value, Value) => Boolean =
      if arguments.isNilOrNone(2) then machine.isLess
      else
        val order = function(arguments)
        (one, other) => machine.first(machine.invoke(order, Array(one, other))).isTrue
    Sort(table, isBefore, arguments).sort(1, length)
    Libraries.None

/** `auxsort` step by step: where the order contradicts itself or calls tell what they were asked,
  * another way of sorting would give another table.
  */
private final class Sort(
    table: LuaTable,
    isBefore: (Value, Value) => Boolean,
    arguments: Arguments
):
  import Sort.*

  private def before(one: Value, other: Value): Boolean =
    arguments.machine.meter.step()
    isBefore(one, other)

  /** Puts the values at two places in order. */
  private def order(low: Int, high: Int): Unit =
    val (first, last) = (table.get(low), table.get(high))
    if before(last, first) then swap(low, last, high, first)

  private def swap(low: Int, forLow: Value, high: Int, forHigh: Value): Unit =
    table.set(low, forLow)
    table.set(high, forHigh)

  // scalafix:off DisableSyntax.var
  def sort(from: Int, until: Int): Unit =
    var (low, high) = (from, until)
    while low < high do
      order(low, high)
      if high - low == 1 then low = high
      else
        val middle = (low + high) >>> 1
        val (value, first) = (table.get(middle), table.get(low))
        if before(value, first) then swap(middle, first, low, value)
        else order(middle, high)
        if high - low == Three then low = high
        else
          val pivot = table.get(middle)
          swap(middle, table.get(high - 1), high - 1, pivot)
          val parted = part(low, high, pivot)
          swap(high - 1, table.get(parted), parted, table.get(high - 1))
          // The smaller part first, so that few calls are in one another
          if parted - low < high - parted then
            sort(low, parted - 1)
            low = parted + 1
          else
            sort(parted + 1, high)
            high = parted - 1

  /** Where the pivot has its place, with no larger value before and no smaller one after it. */
  private def part(low: Int, high: Int, pivot: Value): Int =
    var (up, down) = (low, high - 1)
    var isParted = false
    while !isParted do
      up += 1
      var left = table.get(up)
      while before(left, pivot) do
        if up > high then failOrder()
        up += 1
        left = table.get(up)
      down -= 1
      var right = table.get(down)
      while before(pivot, right) do
        if down < low then failOrder()
        down -= 1
        right = table.get(down)
      if down < up then isParted = true else swap(up, right, down, left)
    up
  // scalafix:on DisableSyntax.var

  private def failOrder(): Nothing = arguments.fail("invalid order function for sorting")

private object Sort:
  /** The distance of the first and the last of three. */
  private val Three = 2
