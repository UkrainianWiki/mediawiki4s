package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.unused

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

import Host.*

/** Scribunto's Lua files on `machine`, and the functions that they ask of MediaWiki. A library that
  * is not here stops the module that looks for it, but for those `absent` from the wiki too.
  */
private[lua] final class Host(
    page: ScriptPage,
    machine: Machine,
    pages: ModulePages,
    absent: Set[String]
):

  /** The frames of the running module. */
  val frames: Frames = Frames(page, fail)

  /** `mw.executeModule`, which runs a function of a module. */
  val execute: Value = setUp()

  /** Loads the files. */
  private def setUp(): Value =
    runFile(LuaFiles.Init): Unit
    copyHere()
    offer(
      "loadPackage" -> (call => Array(loadPackage(string(call, 1)))),
      "loadPHPLibrary" -> (_ => none),
      "frameExists" -> (call => Array(Bool(frames.isKnown(string(call, 1))))),
      "newChildFrame" -> newChildFrame,
      "getExpandedArgument" -> (call =>
        frames
          .argument(string(call, 1), string(call, Second))
          .fold(none)(value => Array(text(value)))
      ),
      "getAllExpandedArguments" -> (call => Array(tableOf(frames.arguments(string(call, 1))))),
      "expandTemplate" -> (call =>
        Array(
          text(frames.template(string(call, 1), string(call, Second), entries(call, Third)))
        )
      ),
      "callParserFunction" -> (call =>
        Array(
          text(frames.function(string(call, 1), string(call, Second), entries(call, Third)))
        )
      ),
      "preprocess" -> (call => Array(text(frames.preprocess(string(call, 1), call.text(Second))))),
      "incrementExpensiveFunctionCount" -> countExpensive,
      "isSubsting" -> (_ => Array(Bool.False)),
      "getFrameTitle" -> (call => Array(text(frames.titleOf(string(call, 1))))),
      "setTTL" -> (_ => none),
      "addWarning" -> (_ => none),
      "loadJsonData" -> (call => Array(loadJsonData(string(call, 1))))
    )
    val mw = runFile(LuaFiles.Mw) match
      case table: LuaTable => table
      case other           => sys.error(other.kind)
    val options = LuaTable(machine.meter, 0, 0)
    machine.call(field(mw, "setupInterface"), Array(options)): Unit
    val extensions = LuaTable(machine.meter, 0, 0)
    set(extensions, "ParserFunctions", library("expr" -> expression))
    set(mw, "ext", extensions)
    watch(extensions, "mw.ext", _ => true)
    watch(mw, "mw", Elsewhere)
    field(mw, "executeModule")

  private def runFile(name: String): Value =
    val chunk = LuaFiles.required(name).getOrElse(sys.error(name))
    machine.call(machine.load(chunk, machine.globals), none).headOption.getOrElse(Nil)

  /** Puts [[TableCopy]] before `mw.clone`, which is left what that cannot do. */
  private def copyHere(): Unit =
    field(machine.globals, "mw") match
      case mw: LuaTable =>
        val clone = field(mw, "clone")
        set(
          mw,
          "clone",
          LuaFunction.holding(machine, Array(clone)): call =>
            call(1) match
              case table: LuaTable =>
                TableCopy
                  .of(table, machine.meter)
                  .fold(machine.invoke(clone, Array(table)))(Array(_))
              case other => Array(other)
        )
      case _ => ()

  /** Gives the next file its `mw_interface`. */
  private def offer(functions: (String, Arguments => Array[Value])*): Unit =
    set(machine.globals, "mw_interface", library(functions*))

  private def library(functions: (String, Arguments => Array[Value])*): LuaTable =
    val table = LuaTable(machine.meter, 0, functions.size)
    functions.foreach((name, body) => set(table, name, LuaFunction.host(machine)(body)))
    table

  /** Stops the module that asks `table`, called `name`, for a library that is only on a wiki. */
  private def watch(table: LuaTable, name: String, isMissing: String => Boolean): Unit =
    table.metatable = Some(
      library("__index" -> (call =>
        call(Second) match
          case key: LuaString if isMissing(key.utf8) => refuse(s"$name.${key.utf8}")
          case _                                     => ()
        Array(Nil)
      ))
    )

  /** Stops at the library `name`, unless the wiki does not have it either. */
  private def refuse(name: String): Unit =
    if !absent(name) then throw Unsupported(Kind.NoLuaLibrary(name))

  // What the files ask of the host

  private def loadPackage(name: String): Value =
    LuaFiles.required(name) match
      case Some(chunk) => machine.load(chunk, machine.globals)
      case None        =>
        if name.startsWith("mw.") && isElsewhere(name.stripPrefix("mw.")) then refuse(name)
        page.titles.read(name).filter(pages.isModule).flatMap(pages.module) match
          case None               => Nil
          case Some(Right(chunk)) => machine.load(chunk, machine.globals)
          case Some(Left(error))  =>
            fail(error.getMessage match
              case ScriptRun.Placed(_, _, message) => message
              case message                         => message)

  private def isElsewhere(name: String): Boolean = Elsewhere(name) || name.startsWith("ext.")

  private def newChildFrame(call: Arguments): Array[Value] =
    val title = call(Second) match
      case text: LuaString => Some(Utf8.repaired(text))
      case _               => None
    Array(text(frames.child(string(call, 1), title, entries(call, Third))))

  private def countExpensive(@unused call: Arguments): Array[Value] =
    askExpensive()
    none

  private def askExpensive(): Unit =
    if !page.expensive() then fail("too many expensive function calls")

  private def loadJsonData(name: String): Value =
    askExpensive()
    val written = pages
      .json(name)
      .getOrElse(fail(s"bad argument #1 to 'mw.loadJsonData' ('$name' is not a valid JSON page)"))
    Json.read(written).fold(Nil)(valueOf)

  private def valueOf(json: Json): Value = json match
    case Json.Null          => Nil
    case Json.Truth(value)  => Bool(value)
    case Json.Number(value) => Num(value)
    case Json.Text(value)   => text(value)
    case Json.Entries(all)  =>
      val isList = all.iterator.zipWithIndex.forall((entry, index) => entry(0) == index.toLong)
      val table = LuaTable(machine.meter, 0, 0)
      machine.hold(table)
      all.iterator.zipWithIndex.foreach: (entry, index) =>
        val (key, value) = entry
        table.set(if isList then Num(index + 1) else PhpArray.valueOf(key), valueOf(value))
      machine.release()
      table

  private def expression(call: Arguments): Array[Value] = call(1) match
    case text: LuaString =>
      Array(page.expression(Utf8.repaired(text)).fold(fail(""))(this.text))
    case other =>
      fail(
        "bad argument #1 to 'mw.ext.ParserFunctions.expr' " +
          s"(string expected, got ${other.kind})"
      )

  // Values

  def text(text: String): LuaString = machine.made(text.getBytes(UTF_8))

  /** An error that a module may catch. */
  private def fail(message: String): Nothing = machine.raise(text(message))

  private def none: Array[Value] = Array.empty

  private def string(call: Arguments, number: Int): String = Utf8.repaired(call.text(number))

  private def entries(call: Arguments, number: Int): Vector[(PhpArray.Key, String)] =
    PhpArray.entries(
      call.table(number),
      key => fail(s"Collision for array key $key when passing data from Lua to PHP")
    )

  private def tableOf(entries: Vector[(PhpArray.Key, String)]): LuaTable =
    val table = LuaTable(machine.meter, 0, 0)
    machine.hold(table)
    entries.foreach((key, value) => table.set(PhpArray.valueOf(key), text(value)))
    machine.release()
    table

  private def field(table: LuaTable, name: String): Value = table.get(LuaString.of(name))

  private def set(table: LuaTable, name: String, value: Value): Unit =
    table.set(LuaString.of(name), value)

private object Host:

  /** The numbers of arguments. */
  private val Second = 2
  private val Third = 3

  /** Libraries of `mw` that a module may look for and that are not here. */
  private val Elsewhere = Set(
    "wikibase",
    "smw",
    "site",
    "uri",
    "ustring",
    "language",
    "message",
    "title",
    "text",
    "html",
    "hash",
    "svg"
  )
