package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import scala.collection.mutable

import SyntaxReader.*

/** Reads a chunk as `lparser.c` does and refuses what it refuses with the same words. Lua writes an
  * instruction as soon as it needs a value, with the line that it has reached; so the methods here
  * go in the order of those of C, and [[value]] and [[operand]] stand where C writes.
  */
private final class SyntaxReader(source: LuaString, chunk: ChunkName):

  private val tokens = Tokens(source.bytes, chunk)

  // scalafix:off DisableSyntax.var
  private var scope = FunctionScope(None, 0, tokens)

  /** Lua counts blocks and expressions in one another together, from the call that reads. */
  private var level = 1
  // scalafix:on DisableSyntax.var

  def read(): Body =
    scope.takesMore = true
    tokens.next()
    val clauses = this.clauses()
    expect(Token.End)
    Body(
      line = 0,
      parameters = Vector.empty,
      takesMore = true,
      oldArguments = None,
      usesMore = scope.usesMore,
      slots = scope.slots,
      captured = Vector.empty,
      clauses = clauses
    )

  // Tokens

  private def token: Token = tokens.token

  private def accept(wanted: Token): Boolean =
    val isHere = token == wanted
    if isHere then tokens.next()
    isHere

  private def expect(wanted: Token): Unit =
    if token != wanted then tokens.fail(s"'${wanted.text}' expected")

  private def take(wanted: Token): Unit =
    expect(wanted)
    tokens.next()

  /** `wanted`, which ends what `opener` began at `line`. */
  private def close(wanted: Token, opener: Token, line: Int): Unit =
    if !accept(wanted) then
      if line == tokens.line then expect(wanted)
      else tokens.fail(s"'${wanted.text}' expected (to close '${opener.text}' at line $line)")

  private def name(): LuaString =
    expect(Token.Name)
    val name = tokens.text
    tokens.next()
    name

  private def nested[A](read: => A): A =
    level += 1
    if level > MostLevels then tokens.failPlain("chunk has too many syntax levels")
    val result = read
    level -= 1
    result

  // Values, as the instructions want them

  /** `term` with the line of now, if it is a variable whose value was not needed before. */
  private def settled(term: Term): Term = term match
    case Term.Global(name, Unsettled)             => Term.Global(name, tokens.lastLine)
    case Term.Index(table, key, shown, Unsettled) =>
      Term.Index(table, key, shown, tokens.lastLine)
    case other => other

  /** `term` where its value is needed in a register. */
  private def value(term: Term): Term = settled(term) match
    case Term.Constant(number: Num) => Term.Constant(scope.constant(number))
    case Term.And(left, right)      => Term.And(left, value(right))
    case Term.Or(left, right)       => Term.Or(left, value(right))
    case other                      => other

  /** `term` as an operand, which a constant can be itself. */
  private def operand(term: Term): Term = value(term) match
    case Term.Constant(simple @ (Nil | _: Bool)) if scope.hasRoom =>
      Term.Constant(scope.constant(simple))
    case other => other

  private def constant(text: LuaString): Term = Term.Constant(scope.constant(text))

  private def index(table: Term, key: Term): Term =
    val used = operand(key)
    Term.Index(table, used, scope.shown(used), Unsettled)

  // Expressions

  private def expression(): Term = expression(0)

  // scalafix:off DisableSyntax.var
  /** An expression of operators that bind more than `limit`. */
  private def expression(limit: Int): Term = nested:
    var left = token match
      case unary @ (Token.Not | Token.Minus | Token.Length) =>
        tokens.next()
        prefixed(unary, expression(UnaryPriority))
      case _ => simple()
    var infix = Infixes.get(token).filter(_.left > limit)
    while infix.isDefined do
      infix.foreach: operator =>
        tokens.next()
        left = operator.join(left)
      infix = Infixes.get(token).filter(_.left > limit)
    left
  // scalafix:on DisableSyntax.var

  extension (infix: Infix)
    /** `left`, the operator that was just read, and what follows it. */
    private def join(left: Term): Term = infix match
      case Infix.And(_, right) =>
        val before = if isConstant(left, _.isTrue) then left else value(left)
        val after = settled(expression(right))
        if isConstant(before, _.isTrue) then only(after) else Term.And(before, after)
      case Infix.Or(_, right) =>
        val before = if isConstant(left, !_.isTrue) then left else value(left)
        val after = settled(expression(right))
        if isConstant(before, !_.isTrue) then only(after) else Term.Or(before, after)
      case Infix.Concat(_, right) =>
        val before = value(left)
        settled(expression(right)) match
          case Term.Concat(parts, line) => Term.Concat(before +: parts, line)
          case other => Term.Concat(Vector(before, value(other)), tokens.lastLine)
      case Infix.Calculation(operator, _, right) =>
        val before = if isNumber(left) then left else operand(left)
        calculation(operator, before, expression(right))
      case Infix.Comparison(relation, _, right) =>
        val before = operand(left)
        val after = operand(expression(right))
        Term.Comparison(relation, before, after, tokens.lastLine)

  /** One value of `term`, also where the constant before it is left out. */
  private def only(term: Term): Term = if term.isMultiple then Term.Single(term) else term

  private def isConstant(term: Term, holds: Value => Boolean): Boolean = term match
    case Term.Constant(value) => holds(value)
    case _                    => false

  private def isNumber(term: Term): Boolean = isConstant(term, _.isInstanceOf[Num])

  /** Two constants are calculated here, but for a division by 0 and what has no result. */
  private def calculation(operator: Operator, left: Term, right: Term): Term =
    (left, right) match
      case (Term.Constant(one: Num), Term.Constant(other: Num)) =>
        val divides = operator == Operator.Divide || operator == Operator.Remainder
        val result =
          if divides && other.value == 0 then Double.NaN else operator(one.value, other.value)
        if result.isNaN then calculated(operator, left, right) else Term.Constant(Num(result))
      case _ => calculated(operator, left, right)

  private def calculated(operator: Operator, left: Term, right: Term): Term =
    // C numbers the constant on the right first
    val after = operand(right)
    Term.Calculation(operator, operand(left), after, tokens.lastLine)

  private def prefixed(operator: Token, term: Term): Term = operator match
    case Token.Minus =>
      term match
        case Term.Constant(number: Num) => Term.Constant(Num(-number.value))
        case _                          =>
          val used = value(term)
          Term.Negative(used, tokens.lastLine)
    case Token.Length =>
      val used = value(term)
      Term.Length(used, tokens.lastLine)
    case _ =>
      settled(term) match
        case Term.Constant(value) => Term.Constant(Bool(!value.isTrue))
        case other                => Term.Not(other)

  private def simple(): Term =
    def read(term: Term) =
      tokens.next()
      term
    token match
      case Token.Number  => read(Term.Constant(Num(tokens.number)))
      case Token.Text    => read(constant(tokens.text))
      case Token.NilWord => read(Term.Constant(Nil))
      case Token.True    => read(Term.Constant(Bool.True))
      case Token.False   => read(Term.Constant(Bool.False))
      case Token.Dots    =>
        if !scope.takesMore then tokens.fail("cannot use '...' outside a vararg function")
        scope.usesMore = true
        read(Term.Dots)
      case Token.OpenBrace => table()
      case Token.Function  =>
        tokens.next()
        Term.Function(function(hasSelf = false, tokens.line))
      case _ => primary()

  // scalafix:off DisableSyntax.var
  /** A name or an expression in parentheses with all indexes and calls after it. */
  private def primary(): Term =
    var term = token match
      case Token.Name => variable()
      case Token.Open =>
        val line = tokens.line
        tokens.next()
        val inner = expression()
        close(Token.Close, Token.Open, line)
        settled(inner) match
          case local @ (_: Term.Local | _: Term.Outer) => Term.Single(local)
          case several if several.isMultiple           => Term.Single(several)
          case other                                   => other
      case _ => tokens.fail("unexpected symbol")
    var isWhole = false
    while !isWhole do
      token match
        case Token.Dot         => term = field(term)
        case Token.OpenBracket =>
          val table = value(term)
          term = index(table, bracketed())
        case Token.Colon =>
          tokens.next()
          val name = this.name()
          val key = constant(name)
          val subject = value(term)
          val nameLine = tokens.lastLine
          val line = tokens.line
          val shown = scope.shown(key)
          term = Term.Method(subject, name, shown, nameLine, arguments(), line)
        case Token.Open | Token.Text | Token.OpenBrace =>
          val function = value(term)
          val line = tokens.line
          term = Term.Call(function, arguments(), line)
        case _ => isWhole = true
    term
  // scalafix:on DisableSyntax.var

  private def variable(): Term =
    val name = this.name()
    scope
      .find(name)
      .getOrElse:
        scope.constant(name): Unit
        Term.Global(name, Unsettled)

  /** `.name` or `:name` after `term`. */
  private def field(term: Term): Term =
    val table = value(term)
    tokens.next()
    index(table, constant(name()))

  /** The key in `[key]`. */
  private def bracketed(): Term =
    tokens.next()
    val key = expression() match
      case joined @ (_: Term.And | _: Term.Or) => value(joined)
      case other                               => settled(other)
    take(Token.CloseBracket)
    key

  private def arguments(): Vector[Term] = token match
    case Token.Open =>
      val line = tokens.line
      if line != tokens.lastLine then
        tokens.fail("ambiguous syntax (function call x new statement)")
      tokens.next()
      val terms = if token == Token.Close then Vector.empty else expressions()
      close(Token.Close, Token.Open, line)
      finished(terms)
    case Token.OpenBrace => Vector(table())
    case Token.Text      =>
      val text = constant(tokens.text)
      tokens.next()
      Vector(text)
    case _ => tokens.fail("function arguments expected")

  /** Expressions with commas between them; the value of the last is not yet needed. */
  private def expressions(): Vector[Term] =
    // scalafix:off DisableSyntax.var
    var last = expression()
    // scalafix:on DisableSyntax.var
    val before = Vector.newBuilder[Term]
    while accept(Token.Comma) do
      before += value(last)
      last = expression()
    before += last
    before.result()

  /** `terms` when the value of the last is needed too. */
  private def finished(terms: Vector[Term]): Vector[Term] =
    if terms.isEmpty then terms else terms.init :+ value(terms.last)

  private def table(): Term =
    val line = tokens.line
    val fields = mutable.ArrayBuffer[Field]()
    // The value of an item is needed when the next field begins
    def finish(): Unit = fields.lastOption.foreach:
      case Field.Item(term) => fields(fields.length - 1) = Field.Item(value(term))
      case _                => ()
    take(Token.OpenBrace)
    // scalafix:off DisableSyntax.var
    var isMore = true
    while isMore && token != Token.CloseBrace do
      finish()
      val isRecord = token == Token.OpenBracket ||
        token == Token.Name && tokens.peek() == Token.Assign
      fields += (if isRecord then record() else Field.Item(expression()))
      isMore = accept(Token.Comma) || accept(Token.Semicolon)
    // scalafix:on DisableSyntax.var
    close(Token.CloseBrace, Token.OpenBrace, line)
    finish()
    Term.Table(fields.toVector)

  private def record(): Field =
    val key = if token == Token.Name then constant(name()) else bracketed()
    take(Token.Assign)
    val used = operand(key)
    val stored = operand(expression())
    Field.Record(used, stored, tokens.lastLine)

  /** A function from its parameters on. */
  private def function(hasSelf: Boolean, line: Int): Body =
    val inner = FunctionScope(Some(scope), line, tokens)
    scope = inner
    take(Token.Open)
    val self = if hasSelf then Vector(inner.declare(SelfName, 0)) else Vector.empty
    self.foreach(inner.activate)
    val named = mutable.ArrayBuffer[Variable]()
    // scalafix:off DisableSyntax.var
    var isMore = token != Token.Close
    while isMore do
      token match
        case Token.Name => named += inner.declare(name(), named.length)
        case Token.Dots =>
          tokens.next()
          named += inner.declare(OldArgumentsName, named.length)
          inner.takesMore = true
        case _ => tokens.fail("<name> or '...' expected")
      isMore = !inner.takesMore && accept(Token.Comma)
    // scalafix:on DisableSyntax.var
    named.foreach(inner.activate)
    take(Token.Close)
    val clauses = this.clauses()
    close(Token.EndWord, Token.Function, line)
    scope = inner.parent.getOrElse(inner)
    val parameters = self ++ (if inner.takesMore then named.init else named)
    val oldArguments = Option.when(inner.takesMore)(named.last)
    Body(
      line,
      parameters,
      inner.takesMore,
      oldArguments,
      inner.usesMore,
      inner.slots,
      inner.captured,
      clauses
    )

  // Statements

  private def endsBlock: Boolean = token match
    case Token.Else | Token.ElseIf | Token.EndWord | Token.Until | Token.End => true
    case _                                                                   => false

  /** The statements of a chunk or a block. */
  private def clauses(): Vector[Clause] = nested:
    val all = Vector.newBuilder[Clause]
    // scalafix:off DisableSyntax.var
    var isLast = false
    while !isLast && !endsBlock do
      isLast = token == Token.Return || token == Token.Break
      all += clause()
      accept(Token.Semicolon): Unit
    // scalafix:on DisableSyntax.var
    all.result()

  private def block(): Vector[Clause] = scope.block(clauses())

  private def clause(): Clause =
    val line = tokens.line
    token match
      case Token.If    => branches(line)
      case Token.While =>
        tokens.next()
        val condition = this.condition()
        val body = scope.loop:
          take(Token.Do)
          block()
        close(Token.EndWord, Token.While, line)
        Clause.While(condition, body)
      case Token.Do =>
        tokens.next()
        val body = block()
        close(Token.EndWord, Token.Do, line)
        Clause.Block(body)
      case Token.For    => scope.loop(loop(line))
      case Token.Repeat =>
        scope.loop:
          tokens.next()
          val body = clauses()
          close(Token.Until, Token.Repeat, line)
          Clause.Repeat(body, condition())
      case Token.Function => namedFunction(line)
      case Token.Local    =>
        tokens.next()
        if accept(Token.Function) then localFunction() else locals()
      case Token.Return =>
        tokens.next()
        val isEmpty = endsBlock || token == Token.Semicolon
        Clause.Return(if isEmpty then Vector.empty else finished(expressions()))
      case Token.Break =>
        tokens.next()
        if scope.loops == 0 then tokens.fail("no loop to break")
        Clause.Break
      case _ => performed()

  private def condition(): Term =
    val term = expression()
    if isConstant(term, _.isTrue) then term else value(term)

  private def branches(line: Int): Clause =
    def branch() =
      tokens.next()
      val condition = this.condition()
      take(Token.Then)
      Clause.Branch(condition, block())
    val all = Vector.newBuilder[Clause.Branch]
    all += branch()
    while token == Token.ElseIf do all += branch()
    val otherwise = if accept(Token.Else) then block() else Vector.empty
    close(Token.EndWord, Token.If, line)
    Clause.If(all.result(), otherwise)

  private def loop(line: Int): Clause =
    tokens.next()
    val first = name()
    val made = token match
      case Token.Assign           => count(first)
      case Token.Comma | Token.In => each(first)
      case _                      => tokens.fail("'=' or 'in' expected")
    close(Token.EndWord, Token.For, line)
    made

  /** The three variables that Lua keeps for a loop itself, which count too. */
  private def hidden(): Vector[Variable] =
    Vector.tabulate(HiddenVariables)(scope.declare(LuaString.Empty, _))

  private def count(name: LuaString): Clause =
    val kept = hidden()
    val variable = scope.declare(name, kept.length)
    take(Token.Assign)
    val from = value(expression())
    take(Token.Comma)
    val to = value(expression())
    val by =
      if accept(Token.Comma) then value(expression()) else Term.Constant(scope.constant(Num(1)))
    kept.foreach(scope.activate)
    take(Token.Do)
    val line = tokens.lastLine
    Clause.Count(variable, from, to, by, bodyWith(Vector(variable)), line)

  private def each(first: LuaString): Clause =
    val kept = hidden()
    val variables = mutable.ArrayBuffer(scope.declare(first, kept.length))
    while accept(Token.Comma) do variables += scope.declare(name(), kept.length + variables.length)
    take(Token.In)
    val line = tokens.line
    val values = finished(expressions())
    kept.foreach(scope.activate)
    take(Token.Do)
    Clause.Each(variables.toVector, values, bodyWith(variables.toVector), line)

  private def bodyWith(variables: Vector[Variable]): Vector[Clause] = scope.block:
    variables.foreach(scope.activate)
    block()

  private def localFunction(): Clause =
    val variable = scope.declare(name(), 0)
    scope.activate(variable)
    Clause.LocalFunction(variable, function(hasSelf = false, tokens.line))

  private def locals(): Clause =
    val variables = mutable.ArrayBuffer(scope.declare(name(), 0))
    while accept(Token.Comma) do variables += scope.declare(name(), variables.length)
    val values = if accept(Token.Assign) then finished(expressions()) else Vector.empty
    variables.foreach(scope.activate)
    Clause.Locals(variables.toVector, values)

  private def namedFunction(line: Int): Clause =
    tokens.next()
    // scalafix:off DisableSyntax.var
    var target = variable()
    while token == Token.Dot do target = field(target)
    val hasSelf = token == Token.Colon
    if hasSelf then target = field(target)
    // scalafix:on DisableSyntax.var
    val body = function(hasSelf, line)
    Clause.Assign(Vector(storedAt(target, line)), Vector(Term.Function(body)))

  private def storedAt(target: Term, line: Int): Term = target match
    case Term.Global(name, _)             => Term.Global(name, line)
    case Term.Index(table, key, shown, _) => Term.Index(table, key, shown, line)
    case other                            => other

  /** A call or an assignment. */
  private def performed(): Clause = primary() match
    case call @ (_: Term.Call | _: Term.Method) => Clause.Perform(call)
    case first                                  =>
      val targets = mutable.ArrayBuffer(first)
      assignable(first)
      while accept(Token.Comma) do
        val target = primary()
        scope.atMost(targets.length, MostLevels - level, "variables in assignment")
        assignable(target)
        targets += target
      take(Token.Assign)
      val values = finished(expressions())
      Clause.Assign(targets.toVector.map(storedAt(_, tokens.lastLine)), values)

  private def assignable(term: Term): Unit = term match
    case _: Term.Local | _: Term.Outer | Term.Global(_, Unsettled) |
        Term.Index(_, _, _, Unsettled) =>
      ()
    case _ => tokens.fail("syntax error")

private[mediawiki4s] object SyntaxReader:

  /** The chunk that `source` holds, or how Lua refuses it. `chunk` is its name as Lua wants it,
    * `=Module:Name`. A chunk may be loaded by any number of machines.
    */
  def read(source: LuaString, chunk: String): Either[LuaError, Chunk] =
    val name = ChunkName(chunk)
    try Right(Chunk(Compiler(name).compiled(SyntaxReader(source, name).read())))
    catch
      case refused: LuaError => Left(refused)
      // An endless row of `+`: Lua itself has no such limit
      case _: StackOverflowError => throw Meter.Stopped(Meter.Limit.Depth)

  /** The line of a variable whose value was not needed yet. */
  private val Unsettled = 0

  private val MostLevels = 200
  private val UnaryPriority = 8
  private val HiddenVariables = 3
  private val SelfName = LuaString.of("self")
  private val OldArgumentsName = LuaString.of("arg")

  /** An operator between two values: what binds less than `left` before it does not take its left
    * side away, and its right side has operators that bind more than `right`.
    */
  private enum Infix(val left: Int):
    case And(before: Int, right: Int) extends Infix(before)
    case Or(before: Int, right: Int) extends Infix(before)
    case Concat(before: Int, right: Int) extends Infix(before)
    case Calculation(operator: Operator, before: Int, right: Int) extends Infix(before)
    case Comparison(relation: Relation, before: Int, right: Int) extends Infix(before)

  private val Infixes: Map[Token, Infix] = Map(
    Token.Or -> Infix.Or(1, 1),
    Token.And -> Infix.And(2, 2),
    Token.Less -> Infix.Comparison(Relation.Less, 3, 3),
    Token.AtMost -> Infix.Comparison(Relation.AtMost, 3, 3),
    Token.Greater -> Infix.Comparison(Relation.Greater, 3, 3),
    Token.AtLeast -> Infix.Comparison(Relation.AtLeast, 3, 3),
    Token.Equal -> Infix.Comparison(Relation.Equal, 3, 3),
    Token.Unequal -> Infix.Comparison(Relation.Unequal, 3, 3),
    Token.Concat -> Infix.Concat(5, 4),
    Token.Plus -> Infix.Calculation(Operator.Add, 6, 6),
    Token.Minus -> Infix.Calculation(Operator.Subtract, 6, 6),
    Token.Times -> Infix.Calculation(Operator.Multiply, 7, 7),
    Token.Divide -> Infix.Calculation(Operator.Divide, 7, 7),
    Token.Percent -> Infix.Calculation(Operator.Remainder, 7, 7),
    Token.Power -> Infix.Calculation(Operator.Power, 10, 9)
  )
