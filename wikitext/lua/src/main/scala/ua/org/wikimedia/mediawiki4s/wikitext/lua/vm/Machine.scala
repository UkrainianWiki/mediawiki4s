package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.lua.parser.{Name, Term}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*

import Machine.*

/** Runs Lua for one page: its calls, the metamethods and the errors, as `lvm.c`, `ldo.c` and
  * `ldebug.c`. For one thread.
  */
private[mediawiki4s] final class Machine(val meter: Meter):

  // scalafix:off DisableSyntax.var
  /** The global variables of chunks and of functions of the host. */
  var globals: LuaTable = LuaTable(meter, 0, 0)

  /** The metatable that all texts share. */
  private[lua] var texts: Option[LuaTable] = None

  /** What `next` is, which a loop then need not call. */
  private[lua] var walker: Option[LuaFunction] = None

  /** Whether a loop with `function` can do without the call, for which there must be room. */
  private[vm] def walks(function: LuaFunction): Boolean =
    walker.exists(_ eq function) && hostCalls < MostHostCalls - 1 && depth < mostFrames

  private var frames = new Array[Frame](FirstFrames)
  private var depth = 0
  private var mostFrames = MostFrames

  /** Calls in one another by way of C: metamethods, `pcall`, functions of the library. */
  private var hostCalls = 0

  /** What an `xpcall` runs at an error. */
  private var handler: Option[Value] = None
  // scalafix:on DisableSyntax.var

  /** What is not in a variable yet, or no more, while something else runs: values, arrays of them
    * [[Buffer]]s and [[Holder]]s.
    */
  // scalafix:off DisableSyntax.var
  private var held = new Array[AnyRef](FirstFrames)
  private var heldCount = 0
  // scalafix:on DisableSyntax.var

  /** Holds something as long as the machine is there. */
  // scalafix:off DisableSyntax.var
  private[lua] var holder: Option[Holder] = None
  // scalafix:on DisableSyntax.var

  meter.inUse = addTo

  private def addTo(live: Live): Unit =
    live.add(globals)
    holder.foreach(_.addTo(live))
    texts.foreach(live.add)
    handler.foreach(live.add)
    frames.iterator
      .take(depth)
      .foreach: frame =>
        if !frame.isHost then live.add(frame.running)
        live.add(frame.slots)
        live.add(frame.more)
        live.add(frame.arguments)
    held.iterator
      .take(heldCount)
      .foreach:
        case value: Value         => live.add(value)
        case values: Array[Value] => live.add(values)
        case buffer: Buffer       => live.add(buffer.length)
        case holder: Holder       => holder.addTo(live)
        case _                    => ()

  /** Lets the memory count what only the host or a half done expression has. */
  private[lua] def hold(what: AnyRef): Unit =
    if heldCount >= held.length then held = Array.copyOf(held, held.length << 1)
    held(heldCount) = what
    heldCount += 1

  /** Forgets the last that was held. */
  private[lua] def release(): Unit =
    heldCount -= 1
    held(heldCount) = Nil

  /** How much is held. */
  private[vm] def holding: Int = heldCount

  /** Forgets what was held after there was `count`. */
  private[vm] def release(count: Int): Unit = while heldCount > count do release()

  /** The function that a chunk is. */
  def load(chunk: Chunk, environment: LuaTable): LuaFunction =
    Closure(chunk.code, Array.empty, this, environment)

  /** Calls `function` from outside Lua. Throws a [[LuaError]] that no program has caught, or
    * [[Meter.Stopped]].
    */
  def call(function: Value, arguments: Array[Value]): Array[Value] =
    meter.check()
    try
      restoring:
        // PHP calls Lua by a function of its own
        hostCalls += 1
        // An error of this call is not the business of an `xpcall` around it
        handler = None
        enter(Frame.Host)
        invoke(function, arguments)
    catch case _: StackOverflowError => throw Meter.Stopped(Meter.Limit.Depth)

  // Calls

  private[vm] def enter(frame: Frame): Unit =
    meter.step()
    if depth >= frames.length then frames = Array.copyOf(frames, frames.length << 1)
    if depth >= mostFrames then
      if mostFrames > MostFrames then throw LuaError.InHandler(InHandler)
      // The room for a handler of this error
      mostFrames = MostFrames << 1
      fail("stack overflow")
    frames(depth) = frame
    depth += 1

  private[vm] def leave(): Unit =
    depth -= 1
    frames(depth) = Frame.Host

  /** Puts `frame` in the place of the last call. */
  private[vm] def replace(frame: Frame): Unit =
    meter.step()
    frames(depth - 1) = frame

  /** Counts one more call by way of C, for which there may be no room. */
  private def descend(): Unit =
    hostCalls += 1
    if hostCalls >= MostHostCalls then
      if hostCalls == MostHostCalls then fail("C stack overflow")
      else if hostCalls >= MostHostCalls + ForHandlers then throw LuaError.InHandler(InHandler)

  /** Fails where a function of LuaSandbox would when it calls the one of Lua. */
  private[lua] def needRoom(): Unit =
    descend()
    hostCalls -= 1

  /** Calls `function`, by its `__call` if it is none, from a function of the host or for a
    * metamethod.
    */
  private[lua] def invoke(function: Value, arguments: Array[Value]): Array[Value] =
    descend()
    val results = function match
      case ready: LuaFunction => ready.call(arguments)
      case other              => callOther(other, arguments, Site.Nowhere)
    hostCalls -= 1
    results

  /** Calls what is no function by its `__call`. `site` is where. */
  private[vm] def callOther(value: Value, arguments: Array[Value], site: Site): Array[Value] =
    metafield(value, Events.Call) match
      case function: LuaFunction =>
        meter.steps(arguments.length / Meter.BytesEach)
        function.call(value +: arguments)
      case _ => failOf("call", value, site.called)

  private[lua] def first(values: Array[Value]): Value =
    if values.length == 0 then Nil else values(0)

  /** Runs `run`; after an error the calls that were inside of it are gone. */
  private def restoring[A](run: => A): A =
    val (frameCount, hostCount, heldBefore, outer) = (depth, hostCalls, heldCount, handler)
    try run
    finally
      while depth > frameCount do leave()
      release(heldBefore)
      hostCalls = hostCount
      handler = outer
      if depth < MostFrames then mostFrames = MostFrames

  /** Runs `run`, and `caught` at each error in it before the calls inside are gone, for the value
    * that it then ends with.
    */
  private[lua] def guarded(caught: Option[Value])(
      run: => Array[Value]
  ): Either[Value, Array[Value]] =
    restoring:
      meter.steps(Meter.StepsOfGuard)
      handler = caught
      val before = depth
      try Right(run)
      catch
        case error: LuaError =>
          meter.steps((depth - before + 1L) * Meter.StepsOfError)
          Left(error.value)

  // Errors

  /** Throws `value` as it is. */
  private[lua] def raise(value: Value): Nothing =
    throw LuaError(handler.fold(value)(function => first(invoke(function, Array(value)))))

  /** Throws what no program can catch, unless there is no room for one more call: that is an error
    * of its own, which the program can catch.
    */
  private[lua] def stop(message: String): Nothing =
    if handler.isDefined then
      hostCalls += 1
      if hostCalls == MostHostCalls then fail("C stack overflow")
    throw LuaError.InHandler(message)

  /** An error with the place where the program is, when it is in Lua now. */
  private[vm] def fail(message: String): Nothing =
    raise(madeOf(place(0) + message))

  /** `attempt to {what} local 'x' (a nil value)`. */
  private[vm] def failOf(what: String, value: Value, term: Term): Nothing =
    failOf(what, value, Name.of(term))

  private def failOf(what: String, value: Value, name: Option[Name]): Nothing =
    val shown = name match
      case Some(name) => s"${name.kind} '${name.text}' (a ${value.kind} value)"
      case None       => s"a ${value.kind} value"
    fail(s"attempt to $what $shown")

  /** The call `level` calls up from the running one, 0. */
  private[lua] def frame(level: Int): Machine.Level =
    meter.steps(level.max(0).min(depth) / Meter.BytesEach)
    @tailrec def up(index: Int, left: Int): Machine.Level =
      if index < 0 then Level.None
      else if left == 0 then Level.Running(frames(index), calledAs(index))
      else
        // The calls that this one has replaced count, but nothing is known of them
        val after = left - 1 - frames(index).replaced
        if after < 0 then Level.Gone else up(index - 1, after)
    up(depth - 1, level)

  /** How many calls there are, those that others have replaced too. */
  private[lua] def levels: Int =
    meter.steps(depth / Meter.BytesEach)
    frames.iterator.take(depth).map(_.replaced + 1).sum

  /** The place of the call at `level`, or nothing. */
  private[lua] def place(level: Int): String = frame(level) match
    case Level.Running(running, _) => running.place
    case _                         => ""

  /** What the running function of the host was called as. */
  private[vm] def calledAs: Option[Name] = calledAs(depth - 1)

  private def calledAs(index: Int): Option[Name] =
    if index < 1 || frames(index).replaced > 0 || frames(index - 1).isHost then None
    else frames(index - 1).at.called

  // A text that a program may keep is made by one of these, which count it

  private def count(length: Long): Unit =
    meter.take(Live.TextBytes + length)
    meter.steps(1 + length / Meter.BytesOfStep)

  /** What a function has made. */
  private[lua] def made(bytes: Array[Byte]): LuaString =
    count(bytes.length)
    if bytes.length == 0 then LuaString.Empty else LuaString(bytes)

  /** What a message is, with a character for each byte. */
  private[lua] def madeOf(raw: String): LuaString =
    count(raw.length)
    LuaString.ofRaw(raw)

  /** `bytes` from `from` until `until`. */
  private[lua] def cut(bytes: Array[Byte], from: Int, until: Int): LuaString =
    count(until - from)
    if from == until then LuaString.Empty else LuaString(Arrays.copyOfRange(bytes, from, until))

  // scalafix:off DisableSyntax.var
  private[lua] def joined(texts: Array[LuaString]): LuaString =
    var length = 0L
    var index = 0
    while index < texts.length do
      length += texts(index).length
      index += 1
    meter.steps(texts.length + Meter.StepsOfJoin)
    count(length)
    val bytes = new Array[Byte](Math.toIntExact(length))
    var at = 0
    index = 0
    while index < texts.length do
      val text = texts(index)
      System.arraycopy(text.bytes, 0, bytes, at, text.length)
      at += text.length
      index += 1
    LuaString(bytes)
  // scalafix:on DisableSyntax.var

  /** The place after `key` in a walk over `table`, or -1. */
  private[lua] def placeAfter(table: LuaTable, key: Value): Int =
    val place = table.place(key)
    // Only a function of the host asks in C, so no place of the program is told
    if place == LuaTable.Nowhere then raise(LuaString.of("invalid key to 'next'"))
    table.after(place)

  // Metamethods

  private[lua] def metatable(value: Value): Option[LuaTable] = value match
    case table: LuaTable => table.metatable
    case _: LuaString    => texts
    case _               => None

  private[lua] def metafield(value: Value, event: LuaString): Value = metatable(value) match
    case Some(table) => table.get(event)
    case None        => Nil

  private def metafield(one: Value, other: Value, event: LuaString): Value =
    metafield(one, event) match
      case Nil   => metafield(other, event)
      case found => found

  /** `base[key]` for a library, whose `base` has no name in the program. */
  private[lua] def index(base: Value, key: Value): Value = index(base, key, Nameless)

  /** `base[key]`; `term` is what `base` is in the program. */
  private[vm] def index(base: Value, key: Value, term: Term): Value =
    index(base, key, term, MostLoops)

  @tailrec private def index(base: Value, key: Value, term: Term, left: Int): Value =
    if left == 0 then fail("loop in gettable")
    val found = base match
      case table: LuaTable => table.get(key)
      case _               => Nil
    if found ne Nil then found
    else
      metafield(base, Events.Index) match
        case Nil =>
          if base.isInstanceOf[LuaTable] then Nil else failOf("index", base, term)
        case function: LuaFunction => first(invoke(function, Array(base, key)))
        case next                  =>
          meter.step()
          index(next, key, Nameless, left - 1)

  /** `base[key] = value`. */
  private[vm] def setIndex(base: Value, key: Value, value: Value, term: Term): Unit =
    base match
      case table: LuaTable if table.metatable.isEmpty => put(table, key, value)
      case _                                          => setIndex(base, key, value, term, MostLoops)

  @tailrec
  private def setIndex(base: Value, key: Value, value: Value, term: Term, left: Int): Unit =
    if left == 0 then fail("loop in settable")
    val handler = metafield(base, Events.NewIndex)
    val isSet = base match
      case table: LuaTable =>
        val isPlain = (handler eq Nil) || (table.get(key) ne Nil)
        // C makes the place for the key before it looks for the handler
        put(table, key, if isPlain then value else Nil)
        isPlain
      case _ => false
    if !isSet then
      handler match
        case Nil                   => failOf("index", base, term)
        case function: LuaFunction => invoke(function, Array(base, key, value)): Unit
        case next                  =>
          meter.steps(Meter.StepsOfSetting)
          setIndex(next, key, value, Nameless, left - 1)

  /** Without metamethods. */
  private[lua] def put(table: LuaTable, key: Value, value: Value): Unit =
    key match
      case Nil                               => fail("table index is nil")
      case number: Num if number.value.isNaN => fail("table index is NaN")
      case _                                 => table.set(key, value)

  /** A calculation with what is not two numbers. */
  private[vm] def calculate(
      operator: Operator,
      one: Value,
      other: Value,
      left: Term,
      right: Term
  ): Value =
    val number = this.number(one)
    val result =
      for
        first <- number
        second <- this.number(other)
      yield Num(operator(first, second))
    result.getOrElse:
      metafield(one, other, operator.event) match
        case Nil =>
          if number.isEmpty then failOf("perform arithmetic on", one, left)
          else failOf("perform arithmetic on", other, right)
        case function => first(invoke(function, Array(one, other)))

  private[vm] def negate(value: Value, term: Term): Value = number(value) match
    case Some(number) => Num(NumberText.negated(number))
    case None         =>
      metafield(value, Events.Negative) match
        case Nil      => failOf("perform arithmetic on", value, term)
        case function => first(invoke(function, Array(value, value)))

  // scalafix:off DisableSyntax.var
  /** `values` joined where the program has no name for them. */
  private[lua] def concat(values: Array[Value]): Value =
    concat(values, Array.fill(values.length)(Term.Constant(Nil)))

  /** `values` joined from the last on, as many at once as are texts or numbers. `values` is
    * changed.
    */
  private[vm] def concat(values: Array[Value], terms: Array[Term]): Value =
    var last = values.length - 1
    while last > 0 do
      var start = last
      while start >= 0 && isTextual(values(start)) do start -= 1
      start += 1
      if start < last then
        val texts = new Array[LuaString](last - start + 1)
        var index = 0
        while index < texts.length do
          texts(index) = textOf(values(start + index))
          index += 1
        values(start) = joined(texts)
        last = start
      else
        val (one, other) = (values(last - 1), values(last))
        values(last - 1) = metafield(one, other, Events.Concat) match
          case Nil =>
            if Arithmetic.text(one).isEmpty then failOf("concatenate", one, terms(last - 1))
            else failOf("concatenate", other, terms(last))
          case function => first(invoke(function, Array(one, other)))
        last -= 1
    values(0)
  // scalafix:on DisableSyntax.var

  private def isTextual(value: Value): Boolean = value match
    case _: (LuaString | Num) => true
    case _                    => false

  /** Of a value that is a text or a number. */
  private def textOf(value: Value): LuaString = value match
    case text: LuaString => text
    case other           => text(other).getOrElse(LuaString.Empty)

  /** `value` as `..` and the libraries take it. To write a number is much work. */
  private[lua] def text(value: Value): Option[LuaString] =
    if value.isInstanceOf[Num] then
      meter.steps(Meter.StepsOfNumber)
      meter.take(Live.TextBytes)
    Arithmetic.text(value)

  /** `value` as a calculation takes it. */
  private[lua] def number(value: Value): Option[Double] =
    value match
      case text: LuaString => meter.steps(Meter.StepsOfReading + text.length / Meter.BytesEach)
      case _               => ()
    Arithmetic.number(value)

  /** Whether they are equal without a metamethod. */
  private[lua] def isSame(one: Value, other: Value): Boolean =
    one match
      case text: LuaString => meter.steps(text.length / Meter.BytesOfStep)
      case _               => ()
    Arithmetic.isSame(one, other)

  private def compared(one: LuaString, other: LuaString): Int =
    meter.steps(one.length.min(other.length) / Meter.BytesOfStep)
    Arithmetic.compare(one, other)

  private[vm] def isEqual(one: Value, other: Value): Boolean =
    Arithmetic.isSame(one, other) || ((one, other) match
      case (left: LuaTable, right: LuaTable) =>
        val handler = metafield(left, Events.Equal)
        (handler ne Nil) && Arithmetic.isSame(handler, metafield(right, Events.Equal)) &&
        first(invoke(handler, Array(left, right))).isTrue
      case _ => false)

  private[lua] def isLess(one: Value, other: Value): Boolean = (one, other) match
    case (left: Num, right: Num)             => left.value < right.value
    case (left: LuaString, right: LuaString) => compared(left, right) < 0
    case _ => ordered(one, other, Events.Less).getOrElse(failOrder(one, other))

  private[vm] def isAtMost(one: Value, other: Value): Boolean = (one, other) match
    case (left: Num, right: Num)             => left.value <= right.value
    case (left: LuaString, right: LuaString) => compared(left, right) <= 0
    case _                                   =>
      ordered(one, other, Events.AtMost)
        .orElse(ordered(other, one, Events.Less).map(!_))
        .getOrElse(failOrder(one, other))

  /** By a metamethod that both have. */
  private def ordered(one: Value, other: Value, event: LuaString): Option[Boolean] =
    val handler = metafield(one, event)
    Option.when(
      one.kind == other.kind && (handler ne Nil) &&
        Arithmetic.isSame(handler, metafield(other, event))
    )(first(invoke(handler, Array(one, other))).isTrue)

  private def failOrder(one: Value, other: Value): Nothing =
    if one.kind == other.kind then fail(s"attempt to compare two ${one.kind} values")
    else fail(s"attempt to compare ${one.kind} with ${other.kind}")

private[mediawiki4s] object Machine:

  /** What a level of the calls is. */
  private[lua] enum Level:
    /** `called` is what the function was called as. */
    case Running(frame: Frame, called: Option[Name])

    /** A call that ended with the call after it. */
    case Gone
    case None

  private val FirstFrames = 64

  /** Lua doubles its room for calls while it is at most 20,000. */
  private val MostFrames = 1 << 14

  /** The stack of C has room for so many values. */
  private[lua] val MostValues = 8000
  private val MostHostCalls = 200

  /** So many more are there for what runs at the error. */
  private val ForHandlers = 25
  private val MostLoops = 100
  private val InHandler = "error in error handling"

  /** A value that no message can name. */
  private val Nameless = Term.Constant(Nil)

/** The names of the metamethods. */
private[lua] object Events:
  val Index: LuaString = LuaString.of("__index")
  val NewIndex: LuaString = LuaString.of("__newindex")
  val Call: LuaString = LuaString.of("__call")
  val Concat: LuaString = LuaString.of("__concat")
  val Negative: LuaString = LuaString.of("__unm")
  val Equal: LuaString = LuaString.of("__eq")
  val Less: LuaString = LuaString.of("__lt")
  val AtMost: LuaString = LuaString.of("__le")
  val Metatable: LuaString = LuaString.of("__metatable")
  val Text: LuaString = LuaString.of("__tostring")
  val Pairs: LuaString = LuaString.of("__pairs")
  val Ipairs: LuaString = LuaString.of("__ipairs")
