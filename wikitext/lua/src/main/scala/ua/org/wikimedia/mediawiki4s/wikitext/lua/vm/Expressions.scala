package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import java.util.Arrays

import ua.org.wikimedia.mediawiki4s.wikitext.lua.parser.{Name, Relation, Term}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*

/** An expression, ready to run. Frequent shapes have a class each, since Java makes the best of a
  * class whose fields never change their kind.
  */
private[lua] abstract class Expression extends Site:
  def line: Int = 0

  /** Its value, the first of several. */
  def value(frame: Frame): Value

  /** All its values. */
  def values(frame: Frame): Array[Value] = Array(value(frame))

  /** Whether no function can run while its value is found. */
  def isStill: Boolean = false

  /** Its value as a condition, for which no [[Bool]] need be found. */
  def isTrue(frame: Frame): Boolean = value(frame).isTrue

private[vm] final class Constant(constant: Value) extends Expression:
  override def isStill: Boolean = true
  def value(frame: Frame): Value = constant

private[vm] object More extends Expression:
  override def isStill: Boolean = true
  def value(frame: Frame): Value = if frame.more.length == 0 then Nil else frame.more(0)
  override def values(frame: Frame): Array[Value] = frame.more

/** The first value of an expression with several. */
private[vm] final class First(several: Expression) extends Expression:
  def value(frame: Frame): Value = several.value(frame)

// Variables

private[vm] final class Slot(slot: Int) extends Expression:
  override def isStill: Boolean = true
  def value(frame: Frame): Value = frame.slots(slot)

private[vm] final class CellSlot(slot: Int) extends Expression:
  override def isStill: Boolean = true
  def value(frame: Frame): Value = CellSlot.of(frame, slot).value

private[vm] object CellSlot:
  def of(frame: Frame, slot: Int): Cell = frame.slots(slot).asInstanceOf[Cell]

private[vm] final class OuterCell(index: Int) extends Expression:
  override def isStill: Boolean = true
  def value(frame: Frame): Value = OuterCell.of(frame, index).value

private[vm] object OuterCell:
  def of(frame: Frame, index: Int): Cell = frame.running.cells(index)

private[vm] final class Global(name: LuaString, override val line: Int) extends Expression:
  def value(frame: Frame): Value =
    val closure = frame.running
    val table = closure.environment
    val found = table.get(name)
    if (found ne Nil) || table.metatable.isEmpty then found
    else
      frame.at = this
      closure.machine.index(table, name, Term.Dots)

// Operators with two sides

/** Something made of two values. */
private[vm] abstract class Pair extends Expression:
  def left: Expression
  def right: Expression
  def of(frame: Frame, one: Value, other: Value): Value

  /** The right side, while `one` is held: each case first looks whether it need be, so that its own
    * call of the right side learns its kinds.
    */
  protected final def rightHolding(frame: Frame, one: Value): Value =
    val machine = frame.running.machine
    machine.hold(one)
    val other = right.value(frame)
    machine.release()
    other

/** A pair whose left side is a variable that the right side may change: Lua reads a variable only
  * when it needs it, after both sides.
  */
private[vm] final class RightFirst(pair: Pair) extends Expression:
  def value(frame: Frame): Value =
    val other = pair.right.value(frame)
    pair.of(frame, pair.left.value(frame), other)

/** `table[key]`. */
private[vm] final class IndexOf(
    val left: Expression,
    val right: Expression,
    term: Term,
    override val line: Int
) extends Pair:
  private val isQuick = right.isStill

  def value(frame: Frame): Value =
    val table = left.value(frame)
    of(frame, table, if isQuick then right.value(frame) else rightHolding(frame, table))

  def of(frame: Frame, one: Value, other: Value): Value = one match
    case table: LuaTable =>
      val found = table.get(other)
      if (found ne Nil) || table.metatable.isEmpty then found else slow(frame, one, other)
    case _ => slow(frame, one, other)

  private def slow(frame: Frame, one: Value, other: Value): Value =
    frame.at = this
    frame.running.machine.index(one, other, term)

/** `table.name`. */
private[vm] final class FieldOf(
    subject: Expression,
    name: LuaString,
    term: Term,
    override val line: Int
) extends Expression:
  def value(frame: Frame): Value = of(frame, subject.value(frame))

  def of(frame: Frame, base: Value): Value = base match
    case table: LuaTable =>
      val found = table.get(name)
      if (found ne Nil) || table.metatable.isEmpty then found else slow(frame, table)
    case other => slow(frame, other)

  private def slow(frame: Frame, base: Value): Value =
    frame.at = this
    frame.running.machine.index(base, name, term)

/** A calculation. Its cases have [[value]] each for itself, so that each learns its own kinds. */
private[vm] abstract class Calculation(operator: Operator, terms: Calculation.Terms) extends Pair:
  override def line: Int = terms.line

  def value(frame: Frame): Value =
    val one = left.value(frame)
    val other =
      if one.isInstanceOf[Num] || right.isStill then right.value(frame)
      else rightHolding(frame, one)
    of(frame, one, other)

  def of(frame: Frame, one: Value, other: Value): Value = one match
    case first: Num =>
      other match
        case second: Num => Num(operator(first.value, second.value))
        case _           => slow(frame, one, other)
    case _ => slow(frame, one, other)

  protected def slow(frame: Frame, one: Value, other: Value): Value =
    frame.at = this
    frame.running.machine.calculate(operator, one, other, terms.left, terms.right)

private[vm] object Calculation:
  final case class Terms(left: Term, right: Term, line: Int)

  def apply(operator: Operator, left: Expression, right: Expression, terms: Terms): Pair =
    operator match
      case Operator.Add      => Sum(left, right, terms)
      case Operator.Subtract => Difference(left, right, terms)
      case Operator.Multiply => Product(left, right, terms)
      case other             => Other(other, left, right, terms)

  private final class Other(
      operator: Operator,
      val left: Expression,
      val right: Expression,
      terms: Terms
  ) extends Calculation(operator, terms)

  private final class Sum(val left: Expression, val right: Expression, terms: Terms)
      extends Calculation(Operator.Add, terms):
    private val isQuick = right.isStill
    override def value(frame: Frame): Value =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      if one.isInstanceOf[Num] && other.isInstanceOf[Num] then
        val (first, second) = (one.asInstanceOf[Num].value, other.asInstanceOf[Num].value)
        Num(Arithmetic.checked(first + second, first, second))
      else slow(frame, one, other)

  private final class Difference(val left: Expression, val right: Expression, terms: Terms)
      extends Calculation(Operator.Subtract, terms):
    private val isQuick = right.isStill
    override def value(frame: Frame): Value =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      if one.isInstanceOf[Num] && other.isInstanceOf[Num] then
        val (first, second) = (one.asInstanceOf[Num].value, other.asInstanceOf[Num].value)
        Num(Arithmetic.checked(first - second, first, second))
      else slow(frame, one, other)

  private final class Product(val left: Expression, val right: Expression, terms: Terms)
      extends Calculation(Operator.Multiply, terms):
    private val isQuick = right.isStill
    override def value(frame: Frame): Value =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      if one.isInstanceOf[Num] && other.isInstanceOf[Num] then
        val (first, second) = (one.asInstanceOf[Num].value, other.asInstanceOf[Num].value)
        Num(Arithmetic.checked(first * second, first, second))
      else slow(frame, one, other)

/** A comparison. */
private[vm] abstract class Comparison(override val line: Int) extends Pair:
  def holds(frame: Frame, one: Value, other: Value): Boolean

  final def value(frame: Frame): Value = Bool(isTrue(frame))
  final def of(frame: Frame, one: Value, other: Value): Value = Bool(holds(frame, one, other))

private[vm] object Comparison:
  def apply(relation: Relation, left: Expression, right: Expression, line: Int): Pair =
    relation match
      case Relation.Equal   => Equal(left, right, isWanted = true, line)
      case Relation.Unequal => Equal(left, right, isWanted = false, line)
      case Relation.Less    => Less(left, right, line)
      case Relation.AtMost  => AtMost(left, right, line)
      case Relation.Greater => Greater(left, right, line)
      case Relation.AtLeast => AtLeast(left, right, line)

  private final class Equal(
      val left: Expression,
      val right: Expression,
      isWanted: Boolean,
      at: Int
  ) extends Comparison(at):
    private val isQuick = right.isStill
    override def isTrue(frame: Frame): Boolean =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      holds(frame, one, other)

    def holds(frame: Frame, one: Value, other: Value): Boolean =
      val isEqual =
        if (one eq other) && !one.isInstanceOf[Num] then true
        else
          one match
            case _: LuaTable =>
              frame.at = this
              frame.running.machine.isEqual(one, other)
            case _: LuaString => frame.running.machine.isSame(one, other)
            case _            => Arithmetic.isSame(one, other)
      isEqual == isWanted

  private final class Less(val left: Expression, val right: Expression, at: Int)
      extends Comparison(at):
    private val isQuick = right.isStill
    override def isTrue(frame: Frame): Boolean =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      holds(frame, one, other)

    def holds(frame: Frame, one: Value, other: Value): Boolean =
      frame.at = this
      frame.running.machine.isLess(one, other)

  private final class AtMost(val left: Expression, val right: Expression, at: Int)
      extends Comparison(at):
    private val isQuick = right.isStill
    override def isTrue(frame: Frame): Boolean =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      holds(frame, one, other)

    def holds(frame: Frame, one: Value, other: Value): Boolean =
      frame.at = this
      frame.running.machine.isAtMost(one, other)

  /** Lua has no such comparison: it turns the sides round. */
  private final class Greater(val left: Expression, val right: Expression, at: Int)
      extends Comparison(at):
    private val isQuick = right.isStill
    override def isTrue(frame: Frame): Boolean =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      holds(frame, one, other)

    def holds(frame: Frame, one: Value, other: Value): Boolean =
      frame.at = this
      frame.running.machine.isLess(other, one)

  private final class AtLeast(val left: Expression, val right: Expression, at: Int)
      extends Comparison(at):
    private val isQuick = right.isStill
    override def isTrue(frame: Frame): Boolean =
      val one = left.value(frame)
      val other =
        if one.isInstanceOf[Num] || isQuick then right.value(frame) else rightHolding(frame, one)
      holds(frame, one, other)

    def holds(frame: Frame, one: Value, other: Value): Boolean =
      frame.at = this
      frame.running.machine.isAtMost(other, one)

private[vm] final class Joined(parts: Array[Expression], terms: Array[Term], override val line: Int)
    extends Expression:
  // scalafix:off DisableSyntax.var
  def value(frame: Frame): Value =
    val machine = frame.running.machine
    val values = new Array[Value](parts.length)
    machine.hold(values)
    var index = 0
    while index < parts.length do
      values(index) = parts(index).value(frame)
      index += 1
    frame.at = this
    val joined = machine.concat(values, terms)
    machine.release()
    joined
  // scalafix:on DisableSyntax.var

// Logic

private[vm] final class AllOf(left: Expression, right: Expression) extends Expression:
  def value(frame: Frame): Value =
    val first = left.value(frame)
    if first.isTrue then right.value(frame) else first
  override def isTrue(frame: Frame): Boolean = left.isTrue(frame) && right.isTrue(frame)

private[vm] final class AnyOf(left: Expression, right: Expression) extends Expression:
  def value(frame: Frame): Value =
    val first = left.value(frame)
    if first.isTrue then first else right.value(frame)
  override def isTrue(frame: Frame): Boolean = left.isTrue(frame) || right.isTrue(frame)

private[vm] final class Opposite(of: Expression) extends Expression:
  def value(frame: Frame): Value = Bool(!of.isTrue(frame))
  override def isTrue(frame: Frame): Boolean = !of.isTrue(frame)

// Operators with one side

private[vm] final class Negative(of: Expression, term: Term, override val line: Int)
    extends Expression:
  def value(frame: Frame): Value = of.value(frame) match
    case number: Num => Num(NumberText.negated(number.value))
    case other       =>
      frame.at = this
      frame.running.machine.negate(other, term)

private[vm] final class LengthOf(of: Expression, term: Term, override val line: Int)
    extends Expression:
  def value(frame: Frame): Value = of.value(frame) match
    case text: LuaString => Num(text.length)
    case table: LuaTable => Num(table.length)
    case other           =>
      frame.at = this
      frame.running.machine.failOf("get length of", other, term)

// Calls

/** The arguments of a call. */
private[vm] abstract class ArgumentList:
  def of(frame: Frame): Array[Value]

  /** Whether no function can run while they are found. */
  def isStill: Boolean

private[vm] object ArgumentList:
  def apply(all: Array[Expression], isLastMultiple: Boolean): ArgumentList = all match
    case Array()                       => None
    case Array(only) if isLastMultiple => Several(only)
    case Array(only)                   => One(only)
    case _ if isLastMultiple           => Open(all.init, all.last)
    case Array(first, second)          => Two(first, second)
    case _                             => Many(all)

  private object None extends ArgumentList:
    val isStill: Boolean = true
    def of(frame: Frame): Array[Value] = Frame.NoValues

  private final class One(only: Expression) extends ArgumentList:
    val isStill: Boolean = only.isStill
    def of(frame: Frame): Array[Value] =
      Array(only.value(frame))

  private final class Two(first: Expression, second: Expression) extends ArgumentList:
    private val isQuick = second.isStill
    val isStill: Boolean = first.isStill && isQuick

    def of(frame: Frame): Array[Value] =
      val one = first.value(frame)
      if isQuick || one.isInstanceOf[Num] then Array(one, second.value(frame))
      else
        val machine = frame.running.machine
        machine.hold(one)
        val other = second.value(frame)
        machine.release()
        Array(one, other)

  private final class Several(only: Expression) extends ArgumentList:
    val isStill: Boolean = only.isStill
    def of(frame: Frame): Array[Value] = only.values(frame)

  // scalafix:off DisableSyntax.var
  private final class Many(all: Array[Expression]) extends ArgumentList:
    val isStill: Boolean = all.forall(_.isStill)

    def of(frame: Frame): Array[Value] =
      val values = new Array[Value](all.length)
      if !isStill then frame.running.machine.hold(values)
      var index = 0
      while index < all.length do
        values(index) = all(index).value(frame)
        index += 1
      if !isStill then frame.running.machine.release()
      values

  /** The last gives all its values. */
  private final class Open(before: Array[Expression], last: Expression) extends ArgumentList:
    private val known = Many(before)
    val isStill: Boolean = known.isStill && last.isStill

    def of(frame: Frame): Array[Value] =
      val values = known.of(frame)
      if !last.isStill then frame.running.machine.hold(values)
      val rest = last.values(frame)
      if !last.isStill then frame.running.machine.release()
      val all = Arrays.copyOf(values, values.length + rest.length)
      if rest.length > Meter.BytesEach then
        frame.running.machine.meter.steps(all.length / Meter.BytesEach)
      System.arraycopy(rest, 0, all, values.length, rest.length)
      all
  // scalafix:on DisableSyntax.var

/** A call. */
private[vm] abstract class Calling(term: Term) extends Expression:
  final override def called: Option[Name] = Name.ofCalled(term)

  def value(frame: Frame): Value =
    val all = values(frame)
    if all.length == 0 then Nil else all(0)

  /** The arguments, while `held` waits for them. */
  protected final def allOf(frame: Frame, held: Value, arguments: ArgumentList): Array[Value] =
    val machine = frame.running.machine
    machine.hold(held)
    val values = arguments.of(frame)
    machine.release()
    values

  /** As the last thing of its function: a function of Lua is left to [[Closure.call]]. */
  def replacing(frame: Frame): Array[Value]

  protected final def make(frame: Frame, callee: Value, arguments: Array[Value]): Array[Value] =
    frame.at = this
    callee match
      case ready: LuaFunction => ready.call(arguments)
      case other              => frame.running.machine.callOther(other, arguments, this)

  protected final def leave(frame: Frame, callee: Value, arguments: Array[Value]): Array[Value] =
    callee match
      case closure: Closure =>
        frame.next = closure.itself
        frame.nextArguments = arguments
        Statement.Replace
      case other =>
        frame.at = this
        frame.running.machine.metafield(other, Events.Call) match
          case closure: Closure if !other.isInstanceOf[LuaFunction] =>
            leave(frame, closure, other +: arguments)
          case _ => make(frame, other, arguments)

private[vm] final class CallOf(
    callee: Expression,
    arguments: ArgumentList,
    term: Term.Call,
    override val line: Int
) extends Calling(term):
  private val isQuick = arguments.isStill

  override def values(frame: Frame): Array[Value] =
    val called = callee.value(frame)
    make(frame, called, if isQuick then arguments.of(frame) else allOf(frame, called, arguments))

  def replacing(frame: Frame): Array[Value] =
    val called = callee.value(frame)
    leave(frame, called, if isQuick then arguments.of(frame) else allOf(frame, called, arguments))

/** `subject:name(…)`. */
private[vm] final class MethodCall(
    subject: Expression,
    arguments: ArgumentList,
    term: Term.Method,
    override val line: Int
) extends Calling(term):
  private val isQuick = arguments.isStill

  private def rest(frame: Frame, self: Value, called: Value): Array[Value] =
    if isQuick then arguments.of(frame)
    else
      val machine = frame.running.machine
      machine.hold(self)
      val values = allOf(frame, called, arguments)
      machine.release()
      values

  private val method = FieldOf(Slot(0), term.name, term.subject, term.nameLine)

  override def values(frame: Frame): Array[Value] =
    val self = subject.value(frame)
    val called = method.of(frame, self)
    make(frame, called, self +: rest(frame, self, called))

  def replacing(frame: Frame): Array[Value] =
    val self = subject.value(frame)
    val called = method.of(frame, self)
    leave(frame, called, self +: rest(frame, self, called))

// Functions and tables

private[vm] final class FunctionOf(code: Code) extends Expression:
  // scalafix:off DisableSyntax.var
  def value(frame: Frame): Value =
    val around = frame.running
    val cells = new Array[Cell](code.captured.length)
    var index = 0
    while index < cells.length do
      val from = code.captured(index)
      cells(index) = if from >= 0 then CellSlot.of(frame, from) else around.cells(-1 - from)
      index += 1
    Closure(code, cells, around.machine, around.environment)
  // scalafix:on DisableSyntax.var

/** One field of `{…}`: a list item without a `key`. */
private[vm] final case class FieldValue(
    key: Option[Expression],
    value: Expression,
    isKeyLate: Boolean,
    line: Int
) extends Site

/** `{…}`. The list is put in by [[TableOf.Together]] items, before a field that comes after them,
  * which decides what is there when a key is given twice.
  */
private[vm] final class TableOf(fields: Array[FieldValue], isLastMultiple: Boolean)
    extends Expression:
  import TableOf.*

  private val items = fields.count(_.key.isEmpty)
  private val listed = rounded(if isLastMultiple then items - 1 else items)
  private val named = rounded(fields.length - items)

  /** Whether no other value is made while the fields are read. */
  private val isQuick =
    !isLastMultiple && fields.forall(field => field.key.forall(_.isStill) && field.value.isStill)

  // scalafix:off DisableSyntax.var
  def value(frame: Frame): Value =
    val machine = frame.running.machine
    val table = LuaTable(machine.meter, listed, named)
    val waiting = new Array[Value](items.min(Together))
    val before = machine.holding
    if !isQuick then
      machine.hold(table)
      machine.hold(waiting)
    var count = 0
    var stored = 0
    var index = 0
    while index < fields.length do
      if count == Together then
        store(table, waiting, count, stored)
        stored += count
        count = 0
      val field = fields(index)
      index += 1
      field.key match
        case Some(key) =>
          val early = if field.isKeyLate then Nil else key.value(frame)
          if !isQuick then machine.hold(early)
          val value = field.value.value(frame)
          if !isQuick then machine.release()
          frame.at = field
          machine.put(table, if field.isKeyLate then key.value(frame) else early, value)
        case None if isLastMultiple && index == fields.length =>
          val rest = field.value.values(frame)
          table.reserve(stored + count + rest.length)
          store(table, rest, rest.length, stored + count)
        case None =>
          waiting(count) = field.value.value(frame)
          count += 1
    store(table, waiting, count, stored)
    if !isQuick then machine.release(before)
    table

  /** From the last to the first, as C does. */
  private def store(table: LuaTable, values: Array[Value], count: Int, after: Int): Unit =
    var index = count
    while index > 0 do
      table.set(after + index, values(index - 1))
      index -= 1
  // scalafix:on DisableSyntax.var

private object TableOf:
  private val Together = 50
  private val Exact = 16

  // scalafix:off DisableSyntax.var
  /** `count` as an instruction can say it, with three bits and an exponent. */
  private def rounded(count: Int): Int =
    var left = count
    var exponent = 0
    while left >= Exact do
      left = (left + 1) >> 1
      exponent += 1
    left << exponent
  // scalafix:on DisableSyntax.var
