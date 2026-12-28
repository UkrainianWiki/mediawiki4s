package ua.org.wikimedia.mediawiki4s.wikitext.lua.parser

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaString, Num, Value}

import FunctionScope.*

/** What the reader knows of a function that it is inside of: its variables, and its constants as
  * Lua numbers them, since messages show a key only of the first 256.
  *
  * @param line
  *   where the function begins, 0 for a chunk itself
  */
private[lua] final class FunctionScope(
    val parent: Option[FunctionScope],
    val line: Int,
    tokens: Tokens
):

  private val active = mutable.ArrayBuffer[Variable]()
  private val outer = mutable.ArrayBuffer[Captured]()
  private val constants = mutable.HashMap[Any, Int]()
  private val numbers = mutable.HashMap[Double, Num]()

  // scalafix:off DisableSyntax.var
  private var most = 0

  /** Whether it has `...`. */
  var takesMore: Boolean = false

  /** Whether `...` was seen in it. */
  var usesMore: Boolean = false

  /** In how many loops the reader is. */
  var loops: Int = 0
  // scalafix:on DisableSyntax.var

  /** How many places the variables need. */
  def slots: Int = most
  def captured: Vector[Captured] = outer.toVector

  // Variables

  /** A variable that can be used once it is [[activate]]d, after `waiting` others. */
  def declare(name: LuaString, waiting: Int): Variable =
    atMost(active.length + waiting + 1, MostVariables, "local variables")
    Variable(name, active.length + waiting)

  def activate(variable: Variable): Unit =
    active += variable
    most = most.max(active.length)

  /** Runs `read`, after which the variables that it has added are gone. */
  def block[A](read: => A): A =
    val before = active.length
    val result = read
    active.takeInPlace(before)
    result

  def loop[A](read: => A): A =
    loops += 1
    val result = block(read)
    loops -= 1
    result

  /** The variable `name`, here or in a function around; `None` for a global one. */
  def find(name: LuaString): Option[Term] =
    active.reverseIterator
      .find(_.name == name)
      .map(Term.Local(_))
      .orElse(
        parent
          .flatMap(_.find(name))
          .map:
            case Term.Local(variable) =>
              variable.isCaptured = true
              capture(name, Captured.From.Local(variable))
            case Term.Outer(_, index) => capture(name, Captured.From.Outer(index))
            case other                => other
      )

  private def capture(name: LuaString, from: Captured.From): Term =
    val known = outer.indexWhere(_.from == from)
    if known >= 0 then Term.Outer(name, known)
    else
      atMost(outer.length + 1, MostCaptured, "upvalues")
      outer += Captured(name, from)
      Term.Outer(name, outer.length - 1)

  def atMost(count: Int, limit: Int, what: String): Unit =
    if count > limit then
      val where = if line == 0 then "main function" else s"function at line $line"
      tokens.failPlain(s"$where has more than $limit $what")

  // Constants

  /** `value` as a constant of the function. `0` and `-0` are one there, the first that came. */
  def constant(value: Value): Value = value match
    case number: Num =>
      kept(number)
    case other =>
      numbered(other): Unit
      other

  private def kept(number: Num): Num =
    // Adding 0 makes -0 the same key
    val key = number.value + 0.0
    numbered(key): Unit
    numbers.getOrElseUpdate(key, number)

  private def numbered(key: Any): Int = constants.getOrElseUpdate(key, constants.size)

  /** Whether an instruction can name one more constant. */
  def hasRoom: Boolean = constants.size <= LastNamed

  /** The text `key` for messages. */
  def shown(key: Term): Option[LuaString] = key match
    case Term.Constant(text: LuaString) if numbered(text) <= LastNamed => Some(text)
    case _                                                             => None

private object FunctionScope:
  private val MostVariables = 200
  private val MostCaptured = 60

  /** The last constant that fits in an instruction beside another operand. */
  private val LastNamed = 255
