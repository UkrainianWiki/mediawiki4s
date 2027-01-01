package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import ua.org.wikimedia.mediawiki4s.wikitext.lua.parser.{Name, Term}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Nil, Num, Value}

/** A statement, ready to run. */
private[lua] abstract class Statement extends Site:
  def line: Int = 0

  /** Gives [[Statement.Done]], [[Statement.Break]], [[Statement.Replace]] or, by `return`, the
    * results of the function.
    */
  def run(frame: Frame): Array[Value]

private[lua] object Statement:

  /** The next statement follows. */
  val Done: Array[Value] = new Array[Value](0)

  /** The loop around ends. */
  val Break: Array[Value] = new Array[Value](0)

  /** The function ends with a call that takes its place, [[Frame.next]]. */
  val Replace: Array[Value] = new Array[Value](0)

  // scalafix:off DisableSyntax.var
  def run(block: Array[Statement], frame: Frame): Array[Value] =
    var index = 0
    var result = Done
    while index < block.length && (result eq Done) do
      result = block(index).run(frame)
      index += 1
    result
  // scalafix:on DisableSyntax.var

  /** What a loop gives when its body gave `result`. */
  private[vm] def afterLoop(result: Array[Value]): Array[Value] =
    if result eq Break then Done else result

/** Counts the work of what follows in its block. */
private[vm] final class Work(steps: Int) extends Statement:
  def run(frame: Frame): Array[Value] =
    frame.running.machine.meter.steps(steps)
    Statement.Done

// Variables

/** Where a value goes. */
private[vm] abstract class Target:
  def set(frame: Frame, value: Value): Unit

private[vm] final class SlotTarget(slot: Int) extends Target:
  def set(frame: Frame, value: Value): Unit = frame.slots(slot) = value

/** A new variable that functions inside use: they keep this one when the block runs again. */
private[vm] final class NewCell(slot: Int) extends Target:
  def set(frame: Frame, value: Value): Unit = frame.slots(slot) = Cell(value)

private[vm] final class CellTarget(slot: Int) extends Target:
  def set(frame: Frame, value: Value): Unit = CellSlot.of(frame, slot).value = value

private[vm] final class OuterTarget(index: Int) extends Target:
  def set(frame: Frame, value: Value): Unit = OuterCell.of(frame, index).value = value

private[vm] final class GlobalTarget(name: LuaString, val line: Int) extends Target, Site:
  def set(frame: Frame, value: Value): Unit =
    frame.at = this
    frame.running.machine.setIndex(frame.running.environment, name, value, Term.Dots)

/** `target = value`. */
private[vm] final class SetOne(target: Target, value: Expression) extends Statement:
  def run(frame: Frame): Array[Value] =
    target.set(frame, value.value(frame))
    Statement.Done

/** `table[key] = value`. What is late is a variable that the value may change, see [[RightFirst]].
  */
private[vm] final class SetIndex(
    table: Expression,
    key: Expression,
    value: Expression,
    late: SetIndex.Late,
    term: Term,
    override val line: Int
) extends Statement:
  private val isQuick = key.isStill && value.isStill

  def run(frame: Frame): Array[Value] =
    val machine = frame.running.machine
    val earlyTable = if late.table then Nil else table.value(frame)
    if !isQuick then machine.hold(earlyTable)
    val earlyKey = if late.key then Nil else key.value(frame)
    if !isQuick then machine.hold(earlyKey)
    val stored = value.value(frame)
    if !isQuick then
      machine.release()
      machine.release()
    set(
      frame,
      if late.table then table.value(frame) else earlyTable,
      if late.key then key.value(frame) else earlyKey,
      stored
    )
    Statement.Done

  private def set(frame: Frame, base: Value, at: Value, stored: Value): Unit =
    frame.at = this
    frame.running.machine.setIndex(base, at, stored, term)

private[vm] object SetIndex:
  final case class Late(table: Boolean, key: Boolean)

/** `local a, b = …`. */
private[vm] final class Declare(targets: Array[Target], values: ArgumentList) extends Statement:
  // scalafix:off DisableSyntax.var
  def run(frame: Frame): Array[Value] =
    val all = values.of(frame)
    var index = 0
    while index < targets.length do
      targets(index).set(frame, if index < all.length then all(index) else Nil)
      index += 1
    Statement.Done
  // scalafix:on DisableSyntax.var

/** `a, t[k] = …`: what the targets need from the left to the right, then the values, and then the
  * targets from the right to the left.
  */
private[vm] final class SetAll(targets: Array[SetAll.To], values: ArgumentList) extends Statement:
  // scalafix:off DisableSyntax.var
  def run(frame: Frame): Array[Value] =
    val tables = new Array[Value](targets.length)
    val keys = new Array[Value](targets.length)
    val machine = frame.running.machine
    machine.hold(tables)
    machine.hold(keys)
    var index = 0
    while index < targets.length do
      targets(index) match
        case to: SetAll.Index =>
          if !to.late.table then tables(index) = to.table.value(frame)
          if !to.late.key then keys(index) = to.key.value(frame)
        case _ => ()
      index += 1
    val all = values.of(frame)
    machine.hold(all)
    while index > 0 do
      index -= 1
      val value = if index < all.length then all(index) else Nil
      targets(index) match
        case SetAll.Plain(target) => target.set(frame, value)
        case to: SetAll.Index     =>
          val base = if to.late.table then to.table.value(frame) else tables(index)
          val key = if to.late.key then to.key.value(frame) else keys(index)
          frame.at = to
          machine.setIndex(base, key, value, to.term)
    machine.release()
    machine.release()
    machine.release()
    Statement.Done
  // scalafix:on DisableSyntax.var

private[vm] object SetAll:
  sealed trait To
  final case class Plain(target: Target) extends To
  final case class Index(
      table: Expression,
      key: Expression,
      late: SetIndex.Late,
      term: Term,
      line: Int
  ) extends To,
        Site

private[vm] final class SetFunction(slot: Int, isCaptured: Boolean, made: FunctionOf)
    extends Statement:
  def run(frame: Frame): Array[Value] =
    if isCaptured then
      // The function may use itself
      val cell = Cell(Nil)
      frame.slots(slot) = cell
      cell.value = made.value(frame)
    else frame.slots(slot) = made.value(frame)
    Statement.Done

private[vm] final class Perform(call: Expression) extends Statement:
  def run(frame: Frame): Array[Value] =
    call.values(frame): Unit
    Statement.Done

// Blocks

private[vm] final class Block(body: Array[Statement]) extends Statement:
  def run(frame: Frame): Array[Value] = Statement.run(body, frame)

private[vm] final class IfElse(
    condition: Expression,
    body: Array[Statement],
    otherwise: Array[Statement]
) extends Statement:
  def run(frame: Frame): Array[Value] =
    Statement.run(if condition.isTrue(frame) then body else otherwise, frame)

private[vm] final class IfOneOf(
    conditions: Array[Expression],
    bodies: Array[Array[Statement]],
    otherwise: Array[Statement]
) extends Statement:
  // scalafix:off DisableSyntax.var
  def run(frame: Frame): Array[Value] =
    var index = 0
    while index < conditions.length && !conditions(index).isTrue(frame) do index += 1
    Statement.run(if index < bodies.length then bodies(index) else otherwise, frame)
  // scalafix:on DisableSyntax.var

private[vm] final class While(condition: Expression, body: Array[Statement]) extends Statement:
  // scalafix:off DisableSyntax.var
  def run(frame: Frame): Array[Value] =
    var result = Statement.Done
    while (result eq Statement.Done) && condition.isTrue(frame) do
      frame.running.machine.meter.step()
      result = Statement.run(body, frame)
    Statement.afterLoop(result)
  // scalafix:on DisableSyntax.var

private[vm] final class Repeat(body: Array[Statement], until: Expression) extends Statement:
  // scalafix:off DisableSyntax.var
  def run(frame: Frame): Array[Value] =
    var result = Statement.Done
    var isMore = true
    while isMore do
      frame.running.machine.meter.step()
      result = Statement.run(body, frame)
      isMore = (result eq Statement.Done) && !until.isTrue(frame)
    Statement.afterLoop(result)
  // scalafix:on DisableSyntax.var

/** `for i = from, to, by`. */
private[vm] final class Count(
    variable: Target,
    bounds: Count.Bounds,
    body: Array[Statement],
    override val line: Int
) extends Statement:
  // scalafix:off DisableSyntax.var
  def run(frame: Frame): Array[Value] =
    val machine = frame.running.machine
    val first = bounds.from.value(frame)
    machine.hold(first)
    val last = bounds.to.value(frame)
    machine.hold(last)
    val each = bounds.by.value(frame)
    machine.release()
    machine.release()
    val from = number(frame, first, "initial value")
    val to = number(frame, last, "limit")
    val by = number(frame, each, "step")
    val meter = machine.meter
    // As C counts, whose rounding shows with a step such as 0.1
    var at = from - by + by
    var result = Statement.Done
    while (result eq Statement.Done) && (by > 0 && at <= to || by <= 0 && to <= at) do
      meter.step()
      val whole = at.toInt
      variable.set(frame, if whole == at && whole > 0 then Num(whole) else Num(at))
      result = Statement.run(body, frame)
      at += by
    Statement.afterLoop(result)
  // scalafix:on DisableSyntax.var

  private def number(frame: Frame, value: Value, what: String): Double =
    frame.running.machine
      .number(value)
      .getOrElse:
        frame.at = this
        frame.running.machine.fail(s"'for' $what must be a number")

private[vm] object Count:
  final case class Bounds(from: Expression, to: Expression, by: Expression)

/** `for a, b in …`. */
private[vm] final class Each(
    variables: Array[Target],
    values: ArgumentList,
    body: Array[Statement],
    override val line: Int
) extends Statement:

  override def called: Option[Name] = Name.Generator

  def run(frame: Frame): Array[Value] =
    val all = values.of(frame)
    val state = if all.length > 1 then all(1) else Nil
    val from = if all.length > Each.From then all(Each.From) else Nil
    val machine = frame.running.machine
    machine.hold(all)
    val result = (machine.first(all), state) match
      case (function: LuaFunction, table: LuaTable) if machine.walks(function) =>
        walk(frame, machine, table, from)
      case (function, _) => step(frame, machine, function, state, from)
    machine.release()
    Statement.afterLoop(result)

  // scalafix:off DisableSyntax.var
  /** Over a table by `next`, without calling it. */
  private def walk(frame: Frame, machine: Machine, table: LuaTable, from: Value): Array[Value] =
    var place = machine.placeAfter(table, from)
    var result = Statement.Done
    while place >= 0 && (result eq Statement.Done) do
      machine.meter.step()
      val key = table.keyAt(place)
      set(frame, 0, key)
      if variables.length > 1 then
        set(frame, 1, table.valueAt(place))
        var index = 1 + 1
        while index < variables.length do
          set(frame, index, Nil)
          index += 1
      result = Statement.run(body, frame)
      if result eq Statement.Done then
        frame.at = this
        place = machine.placeAfter(table, key)
    result

  private def step(
      frame: Frame,
      machine: Machine,
      function: Value,
      state: Value,
      from: Value
  ): Array[Value] =
    var control = from
    machine.hold(control)
    var result = Statement.Done
    var isMore = true
    while isMore do
      machine.meter.step()
      frame.at = this
      val found = machine.invoke(function, Array(state, control))
      control = machine.first(found)
      machine.release()
      machine.hold(control)
      isMore = control ne Nil
      if isMore then
        var index = 0
        while index < variables.length do
          set(frame, index, if index < found.length then found(index) else Nil)
          index += 1
        result = Statement.run(body, frame)
        isMore = result eq Statement.Done
    machine.release()
    result
  // scalafix:on DisableSyntax.var

  private def set(frame: Frame, index: Int, value: Value): Unit = variables(index).set(frame, value)

private object Each:
  /** Where the values after `in` have the one that the function is given first. */
  private val From = 2

// Ends

private[vm] final class Return(values: ArgumentList) extends Statement:
  def run(frame: Frame): Array[Value] = values.of(frame)

/** `return f(…)`. */
private[vm] final class ReturnCall(call: Calling) extends Statement:
  def run(frame: Frame): Array[Value] = call.replacing(frame)

private[vm] object Leave extends Statement:
  def run(frame: Frame): Array[Value] = Statement.Break
