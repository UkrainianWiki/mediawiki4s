package ua.org.wikimedia.mediawiki4s.wikitext.lua.parser

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Operator, Raw, Value}

/** A local variable: `slot` is its place in a call of its function, which it shares with variables
  * of other blocks.
  */
private[lua] final class Variable(val name: LuaString, val slot: Int):

  // scalafix:off DisableSyntax.var
  /** Whether a function inside uses it too. */
  var isCaptured: Boolean = false
  // scalafix:on DisableSyntax.var

/** A variable of a function around, as the function that uses it gets it when it is made. */
private[lua] final case class Captured(name: LuaString, from: Captured.From)

private[lua] object Captured:
  enum From:
    /** A local variable of the function around. */
    case Local(variable: Variable)

    /** One that the function around has captured itself. */
    case Outer(index: Int)

/** An expression. A `line` is the one that an error there names, which in Lua is the line where the
  * reader was when it wrote the instruction: seldom the line of the name itself.
  */
private[lua] enum Term:
  case Constant(value: Value)
  case Dots
  case Local(variable: Variable)
  case Outer(name: LuaString, index: Int)
  case Global(name: LuaString, line: Int)

  /** `shown` is the key for messages, where Lua knows it. */
  case Index(table: Term, key: Term, shown: Option[LuaString], line: Int)
  case Call(function: Term, arguments: Vector[Term], line: Int)

  /** `subject:name(arguments)`, with the line of the name beside that of the call. */
  case Method(
      subject: Term,
      name: LuaString,
      shown: Option[LuaString],
      nameLine: Int,
      arguments: Vector[Term],
      line: Int
  )
  case Function(body: Body)

  /** In parentheses: one value of several, and nothing that can be assigned to. */
  case Single(term: Term)
  case Calculation(operator: Operator, left: Term, right: Term, line: Int)
  case Comparison(relation: Relation, left: Term, right: Term, line: Int)
  case Concat(parts: Vector[Term], line: Int)
  case And(left: Term, right: Term)
  case Or(left: Term, right: Term)
  case Not(term: Term)
  case Negative(term: Term, line: Int)
  case Length(term: Term, line: Int)
  case Table(fields: Vector[Field])

  /** Whether it may give several values, or none. */
  def isMultiple: Boolean = this match
    case Dots | _: Call | _: Method => true
    case _                          => false

private[lua] enum Field:
  case Item(term: Term)
  case Record(key: Term, value: Term, line: Int)

private[lua] enum Relation:
  case Equal, Unequal, Less, AtMost, Greater, AtLeast

private[lua] enum Clause:
  case Locals(variables: Vector[Variable], values: Vector[Term])
  case Assign(targets: Vector[Term], values: Vector[Term])

  /** A call whose results are dropped. */
  case Perform(call: Term)
  case Block(clauses: Vector[Clause])
  case While(condition: Term, body: Vector[Clause])
  case Repeat(body: Vector[Clause], until: Term)
  case If(branches: Vector[Clause.Branch], otherwise: Vector[Clause])
  case Count(variable: Variable, from: Term, to: Term, by: Term, body: Vector[Clause], line: Int)
  case Each(variables: Vector[Variable], values: Vector[Term], body: Vector[Clause], line: Int)
  case LocalFunction(variable: Variable, body: Body)
  case Return(values: Vector[Term])
  case Break

private[lua] object Clause:
  final case class Branch(condition: Term, body: Vector[Clause])

/** A function as it is written.
  *
  * @param oldArguments
  *   the variable `arg` of a function with `...`
  * @param usesMore
  *   whether it uses `...`; `arg` is then nil
  * @param slots
  *   how many places its variables need
  */
private[lua] final case class Body(
    line: Int,
    parameters: Vector[Variable],
    takesMore: Boolean,
    oldArguments: Option[Variable],
    usesMore: Boolean,
    slots: Int,
    captured: Vector[Captured],
    clauses: Vector[Clause]
)

/** What Lua calls a value in a message, `local 'x'`. */
private[lua] final case class Name(kind: String, text: String):
  def isMethod: Boolean = kind == Name.Method

private[lua] object Name:
  val Method: String = "method"

  /** The generator of a `for`, a variable without a name of its own. */
  val Generator: Option[Name] = Some(Name("local", "(for generator)"))

  /** By `getobjname`, which looks for the instruction that has brought the value. */
  def of(term: Term): Option[Name] = term match
    case Term.Local(variable)                    => named("local", variable.name)
    case Term.Outer(name, _)                     => named("upvalue", name)
    case Term.Global(name, _)                    => named("global", name)
    case Term.Index(_, _, shown, _)              => Some(field("field", shown))
    case Term.Single(inner) if !inner.isMultiple => of(inner)
    // It takes every jump that it meets
    case Term.And(left, right) if leaves(left, whenTrue = false) => of(right)
    case Term.Or(left, right) if !leaves(left, whenTrue = true)  => of(right)
    case _                                                       => None

  /** What a call calls. */
  def ofCalled(call: Term): Option[Name] = call match
    case Term.Call(function, _, _) => of(function)
    case method: Term.Method       => Some(field(Method, method.shown))
    case _                         => None

  private def named(kind: String, name: LuaString): Option[Name] =
    Some(Name(kind, Raw.cString(name.raw)))

  private def field(kind: String, shown: Option[LuaString]): Name =
    Name(kind, shown.fold("?")(name => Raw.cString(name.raw)))

  /** Whether the way through the condition `term`, each jump taken, leaves it as true. The last
    * part jumps when it is true with `whenTrue`, else when it is false.
    */
  private def leaves(term: Term, whenTrue: Boolean): Boolean = term match
    case Term.And(left, right) => leaves(left, whenTrue = false) && leaves(right, whenTrue)
    case Term.Or(left, right)  => leaves(left, whenTrue = true) || leaves(right, whenTrue)
    case Term.Not(inner)       => !leaves(inner, !whenTrue)
    case Term.Constant(value) if value.isTrue != whenTrue => value.isTrue
    case _                                                => whenTrue
