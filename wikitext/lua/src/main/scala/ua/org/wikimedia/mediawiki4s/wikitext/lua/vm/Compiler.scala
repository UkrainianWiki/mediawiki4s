package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.lua.parser.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{ChunkName, LuaString}

/** Makes of a function as it is written one that runs. */
private[lua] final class Compiler(chunk: ChunkName):
  import Compiler.*

  def compiled(body: Body): Code = Code(
    chunk,
    body.line,
    body.parameters.toArray,
    body.takesMore,
    body.oldArguments,
    body.usesMore,
    body.slots,
    body.captured
      .map(_.from match
        case Captured.From.Local(variable) => variable.slot
        case Captured.From.Outer(index)    => -1 - index)
      .toArray,
    body.captured.map(_.name).toArray,
    block(body.clauses)
  )

  private def block(clauses: Vector[Clause]): Array[Statement] =
    val (made, size) = measured(clauses.map(statement).toArray)
    counting(size + clauses.length, made)

  /** The body of a loop that finds something of `size` before each pass. */
  private def loop(clauses: Vector[Clause], size: Int): Array[Statement] =
    counting(size, block(clauses))

  /** `made`, whose work counts by its size each time, beside the one step of the pass or call. A
    * short one needs no more.
    */
  private def counting(size: Int, made: Array[Statement]): Array[Statement] =
    if size <= Short then made else Work(size / TermsOfStep) +: made

  // scalafix:off DisableSyntax.var
  /** How many terms were compiled, those of inner blocks and functions left out. */
  private var terms = 0

  /** What `make` compiles, and the number of its terms. */
  private def measured[A](make: => A): (A, Int) =
    val around = terms
    terms = 0
    val made = make
    val size = terms
    terms = around
    (made, size)
  // scalafix:on DisableSyntax.var

  // Expressions

  private def expression(term: Term): Expression =
    terms += 1
    made(term)

  private def made(term: Term): Expression = term match
    case Term.Constant(value) => Constant(value)
    case Term.Dots            => More
    case Term.Local(variable) =>
      if variable.isCaptured then CellSlot(variable.slot) else Slot(variable.slot)
    case Term.Outer(_, index)                                       => OuterCell(index)
    case Term.Global(name, line)                                    => Global(name, line)
    case Term.Index(table, Term.Constant(name: LuaString), _, line) =>
      FieldOf(expression(table), name, table, line)
    case Term.Index(table, key, _, line) =>
      inOrder(table, key, IndexOf(expression(table), expression(key), table, line))
    case called: (Term.Call | Term.Method) => call(called)
    case Term.Function(body)               => FunctionOf(compiled(body))
    case Term.Single(inner)                =>
      if inner.isMultiple then First(expression(inner)) else expression(inner)
    case Term.Calculation(operator, left, right, line) =>
      val terms = Calculation.Terms(left, right, line)
      inOrder(left, right, Calculation(operator, expression(left), expression(right), terms))
    case Term.Comparison(relation, left, right, line) =>
      inOrder(left, right, Comparison(relation, expression(left), expression(right), line))
    case Term.Concat(parts, line)   => Joined(parts.map(expression).toArray, parts.toArray, line)
    case Term.And(left, right)      => AllOf(expression(left), expression(right))
    case Term.Or(left, right)       => AnyOf(expression(left), expression(right))
    case Term.Not(inner)            => Opposite(expression(inner))
    case Term.Negative(inner, line) => Negative(expression(inner), inner, line)
    case Term.Length(inner, line)   => LengthOf(expression(inner), inner, line)
    case Term.Table(fields)         => table(fields)

  /** `pair`, with its right side first where it may change the variable on the left. */
  private def inOrder(left: Term, right: Term, pair: Pair): Expression =
    if isLate(left) && !isStill(right) then RightFirst(pair) else pair

  /** Whether it is a variable that a call can change, which Lua reads only when it needs it. */
  private def isLate(term: Term): Boolean = term match
    case Term.Local(variable) => variable.isCaptured
    case Term.Single(inner)   => isLate(inner)
    case _                    => false

  /** Without the parentheses around it. */
  @tailrec
  private def bare(term: Term): Term = term match
    case Term.Single(inner) => bare(inner)
    case other              => other

  /** Whether nothing happens when its value is found. */
  private def isStill(term: Term): Boolean = term match
    case _: Term.Constant | _: Term.Local | _: Term.Outer | _: Term.Function => true
    case Term.Single(inner)                                                  => isStill(inner)
    case _                                                                   => false

  private def list(terms: Vector[Term]): ArgumentList =
    ArgumentList(terms.map(expression).toArray, terms.lastOption.exists(_.isMultiple))

  private def call(term: Term.Call | Term.Method): Calling = term match
    case called: Term.Call =>
      CallOf(expression(called.function), list(called.arguments), called, called.line)
    case method: Term.Method =>
      MethodCall(expression(method.subject), list(method.arguments), method, method.line)

  private def table(fields: Vector[Field]): Expression =
    val made = fields.map:
      case Field.Item(term) => FieldValue(None, expression(term), isKeyLate = false, 0)
      case Field.Record(key, value, line) =>
        FieldValue(Some(expression(key)), expression(value), isLate(key), line)
    val isLastMultiple = fields.lastOption.exists:
      case Field.Item(term) => term.isMultiple
      case _                => false
    TableOf(made.toArray, isLastMultiple)

  // Statements

  private def declared(variable: Variable): Target =
    if variable.isCaptured then NewCell(variable.slot) else SlotTarget(variable.slot)

  private def statement(clause: Clause): Statement = clause match
    case Clause.Locals(Vector(variable), Vector(value)) =>
      SetOne(declared(variable), expression(value))
    case Clause.Locals(variables, values) =>
      Declare(variables.map(declared).toArray, list(values))
    case Clause.Assign(Vector(target), Vector(value)) => assignment(target, value)
    case Clause.Assign(targets, values)               =>
      SetAll(
        targets.zipWithIndex.map((to, n) => target(to, targets.drop(n + 1))).toArray,
        list(values)
      )
    case Clause.Perform(called)        => Perform(expression(called))
    case Clause.Block(clauses)         => Block(block(clauses))
    case Clause.While(condition, body) =>
      val (made, size) = measured(expression(condition))
      While(made, loop(body, size))
    case Clause.Repeat(body, until) =>
      val (made, size) = measured(expression(until))
      Repeat(loop(body, size), made)
    case Clause.If(Vector(Clause.Branch(condition, body)), otherwise) =>
      IfElse(expression(condition), block(body), block(otherwise))
    case Clause.If(branches, otherwise) =>
      IfOneOf(
        branches.map(branch => expression(branch.condition)).toArray,
        branches.map(branch => block(branch.body)).toArray,
        block(otherwise)
      )
    case Clause.Count(variable, from, to, by, body, line) =>
      val bounds = Count.Bounds(expression(from), expression(to), expression(by))
      Count(declared(variable), bounds, block(body), line)
    case Clause.Each(variables, values, body, line) =>
      Each(variables.map(declared).toArray, list(values), block(body), line)
    case Clause.LocalFunction(variable, body) =>
      SetFunction(variable.slot, variable.isCaptured, FunctionOf(compiled(body)))
    case Clause.Return(Vector(called: (Term.Call | Term.Method))) => ReturnCall(call(called))
    case Clause.Return(values)                                    => Return(list(values))
    case Clause.Break                                             => Leave

  private def assignment(target: Term, value: Term): Statement = target match
    case Term.Index(table, key, _, line) =>
      val late = SetIndex.Late(
        isLate(table) && !(isStill(key) && isStill(value)),
        isLate(key) && !isStill(value)
      )
      SetIndex(expression(table), expression(key), expression(value), late, table, line)
    case other => SetOne(variable(other), expression(value))

  private def variable(target: Term): Target = target match
    case Term.Local(variable) =>
      if variable.isCaptured then CellTarget(variable.slot) else SlotTarget(variable.slot)
    case Term.Outer(_, index)    => OuterTarget(index)
    case Term.Global(name, line) => GlobalTarget(name, line)
    case other                   => throw IllegalArgumentException(other.toString)

  /** A target of several, before those `after` it. When one of them is a variable that this one
    * needs, Lua keeps the value from before.
    */
  private def target(to: Term, after: Vector[Term]): SetAll.To = to match
    case Term.Index(table, key, _, line) =>
      val changed = after.map(bare)
      val late = SetIndex.Late(
        isLate(table) && !changed.contains(bare(table)),
        isLate(key) && !changed.contains(bare(key))
      )
      SetAll.Index(expression(table), expression(key), late, table, line)
    case other => SetAll.Plain(variable(other))

private object Compiler:
  /** So many terms are the work of a step. */
  private val TermsOfStep = 2
  private val Short = 8
