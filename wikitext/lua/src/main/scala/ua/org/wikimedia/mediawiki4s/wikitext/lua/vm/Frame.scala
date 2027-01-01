package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

import ua.org.wikimedia.mediawiki4s.wikitext.lua.parser.{Name, SyntaxReader, Variable}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*

/** A place in a program where a call or an error can happen. */
private[lua] trait Site:
  def line: Int

  /** What the program calls there, for messages about its arguments. */
  def called: Option[Name] = None

private[lua] object Site:
  private[vm] val Nowhere: Site = new Site:
    def line: Int = -1

/** One call that is running: of a function of Lua, or [[Frame.Host]]. */
private[lua] final class Frame(
    closure: Option[Closure],
    val slots: Array[Value],
    val more: Array[Value],
    /** What it was given. Java may hold it until the call ends, so it counts until then. */
    val arguments: Array[Value],
    /** How many calls before it have ended with it, `return f()`, and are gone. */
    val replaced: Int
):

  // scalafix:off DisableSyntax.var
  /** Where it is, as far as a message can tell. */
  var at: Site = Site.Nowhere

  /** With [[Statement.Replace]]: what to call in its place. */
  var next: Option[Closure] = None
  var nextArguments: Array[Value] = Frame.NoValues
  // scalafix:on DisableSyntax.var

  /** The function that runs. Only frames of Lua run expressions. */
  val running: Closure = closure.orNull

  def isHost: Boolean = closure.isEmpty

  /** `Module:Name:12: `, or nothing for a function of the host. */
  def place: String = closure.fold("")(running => s"${running.code.chunk.inErrors}:${at.line}: ")

private[lua] object Frame:
  val NoValues: Array[Value] = Array.empty[Value]

  /** So many arguments of one call are taken note of; fewer are soon found where they are. */
  val Many: Int = 64

  /** A function of the host. */
  val Host: Frame = Frame(None, NoValues, NoValues, NoValues, 0)

/** A variable that functions share. */
private[lua] final class Cell(first: Value) extends Sized:
  // scalafix:off DisableSyntax.var
  var value: Value = first
  // scalafix:on DisableSyntax.var
  def kind: String = "cell"

/** A chunk that was read; any number of machines may [[Machine.load]] it. */
private[mediawiki4s] final class Chunk private (private[vm] val code: Code)

private[mediawiki4s] object Chunk:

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

/** A function, ready to run.
  *
  * @param parameters
  *   the slot of each, and whether it needs a [[Cell]]
  * @param captured
  *   where a function made of it takes its cells from: a slot of the function around, or, as `-1 -
  *   index`, one of its cells
  * @param names
  *   the name of each of them
  */
private[lua] final class Code(
    val chunk: ChunkName,
    val line: Int,
    parameters: Array[Variable],
    takesMore: Boolean,
    oldArguments: Option[Variable],
    usesMore: Boolean,
    slots: Int,
    val captured: Array[Int],
    names: Array[LuaString],
    val body: Array[Statement]
):

  /** Where the variable `name` of the functions around is among the cells. */
  private[vm] def cellOf(name: LuaString): Option[Int] =
    Some(names.indexOf(name)).filter(_ >= 0)

  // scalafix:off DisableSyntax.var
  /** A call with `arguments`. */
  def frame(closure: Closure, arguments: Array[Value], replaced: Int): Frame =
    val machine = closure.machine
    val before = machine.holding
    // The call is not in the list of those that run yet
    if arguments.length > Frame.Many || oldArguments.isDefined then
      machine.hold(closure)
      machine.hold(arguments)
    if arguments.length > Frame.Many then machine.meter.take(Live.ValueBytes * arguments.length)
    val values = new Array[Value](slots)
    var index = 0
    while index < parameters.length do
      val value = if index < arguments.length then arguments(index) else Nil
      val variable = parameters(index)
      values(variable.slot) = if variable.isCaptured then Cell(value) else value
      index += 1
    val more =
      if takesMore && arguments.length > parameters.length then
        val rest = arguments.slice(parameters.length, arguments.length)
        if rest.length > Frame.Many then
          machine.meter.take(Live.ValueBytes * rest.length)
          machine.meter.steps(rest.length / Meter.BytesEach)
        rest
      else Frame.NoValues
    oldArguments.foreach: variable =>
      val old = if usesMore then Nil else Code.tableOf(machine, more)
      values(variable.slot) = if variable.isCaptured then Cell(old) else old
    machine.release(before)
    Frame(closure.itself, values, more, arguments, replaced)
  // scalafix:on DisableSyntax.var

private object Code:
  private val Count = LuaString.of("n")

  /** The variable `arg` of old programs. */
  private def tableOf(machine: Machine, values: Array[Value]): LuaTable =
    val table = LuaTable(machine.meter, values.length, 1)
    values.indices.foreach(index => table.set(index + 1, values(index)))
    table.set(Count, Num(values.length))
    table

/** A function of Lua with the variables around it. */
private[lua] final class Closure(
    val code: Code,
    val cells: Array[Cell],
    val machine: Machine,
    around: LuaTable
) extends LuaFunction(machine.meter.newId()):

  machine.meter.take(Closure.Bytes + Closure.CellBytes * cells.length)

  val itself: Option[Closure] = Some(this)

  /** The variable `name` of the functions around, if this one uses it. */
  def cell(name: LuaString): Option[Cell] = code.cellOf(name).map(cells(_))

  private[vm] def addTo(live: Live): Unit =
    live.add(Closure.Bytes + Closure.CellBytes * cells.length)
    cells.foreach(live.add)
    live.add(environment)

  // scalafix:off DisableSyntax.var
  /** The table of its global variables. */
  var environment: LuaTable = around

  /** A function that ends with `return f()` is gone before `f` runs, so such calls have no end. */
  def call(arguments: Array[Value]): Array[Value] =
    var frame = code.frame(this, arguments, 0)
    machine.enter(frame)
    var result = Statement.run(code.body, frame)
    while result eq Statement.Replace do
      val next = frame.next.getOrElse(this)
      val replacing = next.code.frame(next, frame.nextArguments, frame.replaced + 1)
      machine.replace(replacing)
      frame = replacing
      result = Statement.run(next.code.body, frame)
    machine.leave()
    if result eq Statement.Done then Frame.NoValues else result
  // scalafix:on DisableSyntax.var

private object Closure:
  private val Bytes = 40L
  private val CellBytes = 48L
