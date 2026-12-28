package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.lang.Double as JDouble
import java.util.Arrays

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*

import LuaTable.*

/** A table with the layout of Lua 5.1's `ltable.c`, step by step, so that `pairs` and `#` give what
  * they give in MediaWiki: a list in `array` and the other keys in nodes, each node a key, a value
  * and the next node of its chain. A key keeps its node when its value becomes nil.
  *
  * A table or a function as a key goes by its address in C, which changes there from run to run.
  * Here it goes by when it was made.
  *
  * It begins with a place for `inArray` values and for at least `inHash` other keys.
  */
private[mediawiki4s] final class LuaTable(meter: Meter, inArray: Int, inHash: Int) extends Sized:

  // scalafix:off DisableSyntax.var
  var metatable: Option[LuaTable] = None

  /** Whether Lua's `getmetatable` tells of none: one that MediaWiki's table does not have. */
  var hidesMetatable: Boolean = false

  private var array = NoValues
  private var keys = NoValues
  private var values = NoValues
  private var nexts = NoNodes

  /** No node from this one on is free. */
  private var free = 0

  /** Whether `keys` and `nexts` are those of a [[Layout]], which nobody may write to. */
  private var isShared = false

  /** That of its copies, until it gets a new key. */
  private var copied: Option[Layout] = None
  // scalafix:on DisableSyntax.var

  private[vm] def addTo(live: Live): Unit =
    live.add(bytes)
    metatable.foreach(live.add)
    array.foreach(live.add)
    keys.foreach(live.add)
    values.foreach(live.add)

  /** Tells when it was made. */
  val id: Int = meter.newId()

  meter.take(TableBytes)
  meter.steps(Meter.StepsOfTable)
  if inArray > 0 then growArray(inArray)
  if inHash > 0 then newNodes(inHash)

  def kind: String = "table"

  /** What it takes in C. */
  def bytes: Long = TableBytes + ValueBytes * array.length + NodeBytes * keys.length

  // Reading

  def get(key: Value): Value = key match
    case name: LuaString => get(name)
    case number: Num     =>
      val index = number.value.toInt
      if index >= 1 && index <= array.length && index == number.value then array(index - 1)
      else valueOf(find(number))
    case Nil => Nil
    case _   => valueOf(find(key))

  // scalafix:off DisableSyntax.var
  def get(name: LuaString): Value =
    var node = if keys.length == 0 then NoNode else name.hash & (keys.length - 1)
    while node != NoNode && !((keys(node) eq name) || isText(keys(node), name)) do
      meter.step()
      node = nexts(node)
    valueOf(node)
  // scalafix:on DisableSyntax.var

  def get(index: Int): Value =
    if index >= 1 && index <= array.length then array(index - 1)
    else if keys.length == 0 then Nil
    else valueOf(find(Num(index)))

  private def valueOf(node: Int): Value = if node == NoNode then Nil else values(node)

  /** The node of `key`, which is not nil. */
  // scalafix:off DisableSyntax.var
  private def find(key: Value): Int =
    var node = if keys.length == 0 then NoNode else mainNode(key)
    while node != NoNode && !isSame(keys(node), key) do
      meter.step()
      node = nexts(node)
    node
  // scalafix:on DisableSyntax.var

  /** Whether they are the same key, by `rawequal`. */
  private def isSame(one: Value, other: Value): Boolean =
    (one eq other) || (one match
      case number: Num =>
        other match
          case same: Num => same.value == number.value
          case _         => false
      case name: LuaString => isText(other, name)
      case _               => false)

  private def isText(key: Value, name: LuaString): Boolean = key match
    case text: LuaString if text.hash == name.hash && text.length == name.length =>
      if name.length > Meter.BytesOfStep then meter.steps(name.length / Meter.BytesOfStep)
      text == name
    case _ => false

  /** The node where `key` belongs, if it is not taken. */
  private def mainNode(key: Value): Int = key match
    case name: LuaString => name.hash & (keys.length - 1)
    case number: Num     =>
      if number.value == 0 then 0
      else
        val bits = JDouble.doubleToRawLongBits(number.value)
        byRemainder(bits.toInt + (bits >>> Integer.SIZE).toInt)
    case bool: Bool            => if bool.value then 1 & (keys.length - 1) else 0
    case table: LuaTable       => byRemainder(table.id)
    case function: LuaFunction => byRemainder(function.id)
    case _                     => 0

  private def byRemainder(hash: Int): Int =
    Integer.remainderUnsigned(hash, (keys.length - 1) | 1)

  // Writing

  /** `key` must be neither nil nor a NaN. */
  def set(key: Value, value: Value): Unit = key match
    case number: Num =>
      val index = number.value.toInt
      if index >= 1 && index <= array.length && index == number.value then array(index - 1) = value
      else put(number, value)
    case _ => put(key, value)

  def set(index: Int, value: Value): Unit =
    if index >= 1 && index <= array.length then array(index - 1) = value
    else put(Num(index), value)

  private def put(key: Value, value: Value): Unit =
    val node = find(key)
    if node != NoNode then values(node) = value
    else insert(key, value)

  /** Puts a new key in: into its main node if that has no value, else into a free one. A key that
    * is in the way without being in its own main node is moved. Without a free node the table
    * grows.
    */
  private def insert(key: Value, value: Value): Unit =
    copied = None
    if isShared then
      keys = keys.clone
      nexts = nexts.clone
      isShared = false
    val main = if keys.length == 0 then NoNode else mainNode(key)
    if main != NoNode && (values(main) eq Nil) then fill(main, key, value)
    else
      val empty = freeNode()
      if empty == NoNode then
        rehash(key)
        set(key, value)
      else
        val other = mainNode(keys(main))
        if other == main then
          nexts(empty) = nexts(main)
          nexts(main) = empty
          fill(empty, key, value)
        else
          nexts(before(main, other)) = empty
          fill(empty, keys(main), values(main))
          nexts(empty) = nexts(main)
          nexts(main) = NoNode
          fill(main, key, value)

  private def fill(node: Int, key: Value, value: Value): Unit =
    keys(node) = key
    values(node) = value

  // scalafix:off DisableSyntax.var
  /** The node before `node` in the chain from `start`. */
  private def before(node: Int, start: Int): Int =
    var at = start
    while nexts(at) != node do at = nexts(at)
    at

  /** The last free node, or [[NoNode]]. One that had a key is not free. */
  private def freeNode(): Int =
    var found = NoNode
    while found == NoNode && free > 0 do
      free -= 1
      if keys(free) eq Nil then found = free
    found
  // scalafix:on DisableSyntax.var

  // Growing

  /** New sizes for what it holds and `extra`: the array gets the largest power of two of which more
    * than half would be in use.
    */
  // scalafix:off DisableSyntax.var
  private def rehash(extra: Value): Unit =
    // How many whole keys are above 2^(n-1), up to 2^n
    meter.steps((array.length + keys.length) >> 1)
    val slices = new Array[Int](MaxBits + 1)
    var listed = 0
    var all = 1
    var end = 1
    var from = 0
    var bits = 0
    while from < array.length do
      val inSlice = countIn(from, end.min(array.length))
      slices(bits) = inSlice
      listed += inSlice
      from = end
      end <<= 1
      bits += 1
    all += listed
    var at = 0
    while at < keys.length do
      if values(at) ne Nil then
        listed += counted(keys(at), slices)
        all += 1
      at += 1
    listed += counted(extra, slices)
    var size = 0
    var inSize = 0
    var below = 0
    var slice = 0
    while slice <= MaxBits && ((1 << slice) >> 1) < listed && below < listed do
      below += slices(slice)
      if slices(slice) > 0 && below > ((1 << slice) >> 1) then
        size = 1 << slice
        inSize = below
      slice += 1
    resize(size, all - inSize)

  /** How many places of the array between them have a value. */
  private def countIn(from: Int, until: Int): Int =
    val values = array
    var count = 0
    var at = from
    while at < until do
      if values(at) ne Nil then count += 1
      at += 1
    count

  /** 1 when `key` could be in the array, and then it is counted in its slice. */
  private def counted(key: Value, slices: Array[Int]): Int = key match
    case number: Num =>
      val index = number.value.toInt
      if index >= 1 && index <= MaxArray && index == number.value then
        slices(ceilingLog2(index)) += 1
        1
      else 0
    case _ => 0

  private def resize(inArray: Int, inHash: Int): Unit =
    val oldKeys = keys
    val oldValues = values
    val oldArray = array
    if inArray > oldArray.length then growArray(inArray)
    newNodes(inHash)
    if inArray < oldArray.length then
      array = Arrays.copyOf(oldArray, inArray)
      var index = inArray
      while index < oldArray.length do
        if oldArray(index) ne Nil then set(index + 1, oldArray(index))
        index += 1
    var node = oldKeys.length - 1
    while node >= 0 do
      if oldValues(node) ne Nil then set(oldKeys(node), oldValues(node))
      node -= 1

  /** Gives the array at least `size` places, as `{…}` does for its list. */
  def reserve(size: Int): Unit = if size > array.length then resize(size, keys.length)

  private def growArray(size: Int): Unit =
    val had = array.length
    meter.take(ValueBytes * (size - had))
    meter.steps((size - had) / Meter.BytesEach)
    array = Arrays.copyOf(array, size)
    Arrays.fill(array.asInstanceOf[Array[AnyRef]], had, size, Nil)

  private def newNodes(atLeast: Int): Unit =
    copied = None
    isShared = false
    if atLeast == 0 then
      keys = NoValues
      values = NoValues
      nexts = NoNodes
      free = 0
    else
      val size = 1 << ceilingLog2(atLeast)
      meter.take(NodeBytes * size)
      meter.steps(size.toLong * Meter.StepsOfTable)
      keys = nils(size)
      values = nils(size)
      nexts = new Array[Int](size)
      Arrays.fill(nexts, NoNode)
      free = size
  // scalafix:on DisableSyntax.var

  // Copies

  /** The layout that a table gets into which the keys of this one are put, one by one in the order
    * of a walk. It is made only when this one has other keys than at the last copy.
    */
  def layout(): Layout =
    // They are all looked at, also those without a value
    meter.steps(array.length.toLong + keys.length)
    copied
      .filter(isLaidOut)
      .getOrElse:
        val made = laidOut()
        copied = Some(made)
        made

  /** Whether the same places have a value as when `layout` was made. */
  // scalafix:off DisableSyntax.var
  private def isLaidOut(layout: Layout): Boolean =
    val places = layout.places
    var at = 0
    while at < places.length && (places(at) == NoNode) == (valueAt(at) eq Nil) do at += 1
    at == places.length
  // scalafix:on DisableSyntax.var

  private def laidOut(): Layout =
    // What it costs is counted for each copy
    val counted = Meter(Long.MaxValue, Long.MaxValue)
    val made = LuaTable(counted, 0, 0)
    val before = counted.count
    val taken = (0 until array.length + keys.length).filter(valueAt(_) ne Nil)
    taken.foreach(place => made.set(keyAt(place), Bool.True))
    val steps = counted.count - before
    val places = Array.fill(array.length + keys.length)(NoNode)
    taken.foreach(place => places(place) = made.place(keyAt(place)))
    Layout(made.array.length, made.keys, made.nexts, made.free, places, steps)

  /** Gives this table, which is empty, the layout. */
  def begin(layout: Layout): Unit =
    meter.take(ValueBytes * layout.inArray + NodeBytes * layout.keys.length)
    meter.steps(layout.steps)
    if layout.inArray > 0 then array = nils(layout.inArray)
    if layout.keys.length > 0 then
      keys = layout.keys
      nexts = layout.nexts
      values = nils(layout.keys.length)
      free = layout.free
      isShared = true

  /** Puts the value of a key that the layout has at its place. */
  def fill(place: Int, value: Value): Unit =
    if place < array.length then array(place) = value else values(place - array.length) = value

  // The length

  /** An index with a value after which there is none, or 0. With gaps there may be several. */
  def length: Int =
    if array.length > 0 && (array(array.length - 1) eq Nil) then border(0, array.length)
    else if keys.length == 0 then array.length
    else beyond(array.length)

  // scalafix:off DisableSyntax.var
  /** By halves between `from`, which has a value or is 0, and `to`, which has none. */
  private def border(from: Int, to: Int): Int =
    var low = from
    var high = to
    // Each look is a miss of the processor's cache at worst
    meter.steps(Integer.SIZE - Integer.numberOfLeadingZeros(high - low))
    while high - low > 1 do
      val middle = (low + high) >>> 1
      if get(middle) eq Nil then high = middle else low = middle
    low

  private def beyond(from: Int): Int =
    var low = from
    var high = from + 1
    while high > 0 && (get(high) ne Nil) do
      meter.step()
      low = high
      high <<= 1
    if high > 0 then border(low, high)
    else
      // Past the largest index: C counts one by one
      var index = 1
      while get(index) ne Nil do
        meter.step()
        index += 1
      index - 1
  // scalafix:on DisableSyntax.var

  // Walking

  /** The place of `key` in a walk: -1, before the first, for nil, and [[Nowhere]] for a key that
    * the table never had.
    */
  def place(key: Value): Int = key match
    case Nil                              => -1
    case number: Num if isInArray(number) => number.value.toInt - 1
    case _                                =>
      val node = find(key)
      if node == NoNode then Nowhere else array.length + node

  private def isInArray(number: Num): Boolean =
    val index = number.value.toInt
    index >= 1 && index <= array.length && index == number.value

  // scalafix:off DisableSyntax.var
  /** The next place after `place` that has a value, or -1. */
  def after(place: Int): Int =
    val listed = array.length
    val inArray = notNil(array, place + 1)
    val at =
      if inArray < listed then inArray
      else
        val node = notNil(values, (place + 1 - listed).max(0))
        if node < values.length then listed + node else -1
    val passed = (if at < 0 then listed + values.length else at) - place
    if passed > Meter.BytesEach then meter.steps(passed / Meter.BytesEach)
    at

  /** The first place from `from` on in `all` that has a value, else where it ends. */
  private def notNil(all: Array[Value], from: Int): Int =
    var at = from
    while at < all.length && (all(at) eq Nil) do at += 1
    at
  // scalafix:on DisableSyntax.var

  def keyAt(place: Int): Value =
    if place < array.length then Num(place + 1) else keys(place - array.length)

  def valueAt(place: Int): Value =
    if place < array.length then array(place) else values(place - array.length)

private[mediawiki4s] object LuaTable:

  /** Where the keys of a table are in its copy.
    *
    * @param places
    *   for each place of the table that in the copy, or -1 for one without a value
    * @param steps
    *   the work of putting the keys in one by one
    */
  final class Layout private[LuaTable] (
      private[LuaTable] val inArray: Int,
      private[LuaTable] val keys: Array[Value],
      private[LuaTable] val nexts: Array[Int],
      private[LuaTable] val free: Int,
      private[LuaTable] val places: Array[Int],
      private[LuaTable] val steps: Long
  ):
    /** The place in the copy of what is at `place` in the table. */
    def apply(place: Int): Int = places(place)

  /** The place of a key that the table never had. */
  val Nowhere: Int = -2

  /** No node. */
  private val NoNode = -1

  private val TableBytes = 64L
  private val ValueBytes = 16L
  private val NodeBytes = 40L

  /** The largest array has 2^26 places. */
  private val MaxBits = 26
  private val MaxArray = 1 << MaxBits

  private val NoValues = Array.empty[Value]
  private val NoNodes = Array.emptyIntArray

  private def nils(size: Int): Array[Value] =
    val made = new Array[Value](size)
    Arrays.fill(made.asInstanceOf[Array[AnyRef]], Nil)
    made

  private def ceilingLog2(number: Int): Int =
    if number <= 1 then 0 else Integer.SIZE - Integer.numberOfLeadingZeros(number - 1)
