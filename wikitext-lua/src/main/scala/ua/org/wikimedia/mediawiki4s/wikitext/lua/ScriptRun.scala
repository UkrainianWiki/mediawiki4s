package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

import scala.annotation.unused
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.Title
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

import ScriptRun.*

/** Runs the modules of one page, all on one machine, with Scribunto's own Lua files around them.
  *
  * @param read
  *   gives the module of a name and a text
  */
private[lua] final class ScriptRun(
    page: ScriptPage,
    limits: LuaLimits,
    absent: Set[String],
    read: (String, String) => Either[LuaError, Chunk]
) extends Scripts:

  private val machine = Machine(Meter(limits))
  private val pages = ModulePages(page)
  private val frames = Frames(page, fail)
  private val modules = mutable.HashMap.empty[String, Option[Either[LuaError, Chunk]]]

  Libraries.open(machine, () => page.now)
  private val execute: Value = setUp()

  // Calls of modules

  def invoke(
      module: String,
      function: => String,
      arguments: Vector[Passed],
      caller: ScriptFrame
  ): String =
    try
      pages.called(module).flatMap(title => moduleOn(title).map(title -> _)) match
        case None                 => failed(notice("scribunto-common-nosuchmodule", module))
        case Some((title, chunk)) =>
          val name = function
          frames.within(caller.child(Some(title), arguments)):
            result(name, chunk.fold(throw _, run(_, name)))
    catch
      case error: LuaError           => failed(messageOf(error.value))
      case error: LuaError.InHandler => failed(told(error.getMessage))
      case stopped: Meter.Stopped    => ended(stopped.limit)

  def withoutFunction: String = failed(notice("scribunto-common-nofunction"))

  /** The module on the page `title`, or the error in its text. */
  private def moduleOn(title: Title): Option[Either[LuaError, Chunk]] =
    modules.getOrElseUpdate(
      page.titles.format(title),
      pages.module(title).map(read.tupled)
    )

  private def run(chunk: Chunk, function: String): Array[Value] =
    machine.call(execute, Array(machine.load(chunk, machine.globals), text(function)))

  /** What `mw.executeModule` has given for `function`. */
  private def result(function: String, values: Array[Value]): String =
    val detail = values.lift(1).fold("")(written)
    written(values(0)) match
      case "ok"             => detail
      case "notarrayreturn" => failed(notice("scribunto-lua-notarrayreturn", detail))
      case "nosuchfunction" => failed(notice("scribunto-common-nosuchfunction", function))
      case _                => failed(notice("scribunto-common-notafunction", function))

  private def written(value: Value): String = value match
    case text: LuaString => Utf8.cleaned(text)
    case _               => ""

  // Errors

  private def ended(limit: Meter.Limit): String = limit match
    case Meter.Limit.Work =>
      page.note(Kind.OverLimit("luaWork"))
      failed(notice("scribunto-common-timeout"))
    case Meter.Limit.Memory =>
      page.note(Kind.OverLimit("luaMemory"))
      failed(told("not enough memory"))
    case Meter.Limit.Depth => throw Unsupported(Kind.OverLimit("luaDepth"))

  private def messageOf(value: Value): String = told(value match
    case text: LuaString => Utf8.cleaned(text.untilZero)
    case other           => LuaError(other).getMessage)

  /** `message` of Lua, with its place in the words of the wiki. */
  private def told(message: String): String = message match
    case Placed(module, line, what) =>
      val place =
        if module == page.titles.format(page.title) then page.notice("scribunto-line", line)
        else page.notice("scribunto-module-line", module, line)
      page.notice("scribunto-lua-error-location", place, what)
    case _ => notice("scribunto-lua-error", message)

  /** The notice `key`, whose first value is a place that is not known. */
  private def notice(key: String, value: String*): String = page.notice(key, "" +: value*)

  private def failed(message: String): String =
    val details = page.message("scribunto-common-no-details")
    val told = Vector(message, details).map(text => s"<p>${html(text)}</p>").mkString
    val hash = MessageDigest.getInstance("SHA-1").digest(told.getBytes(UTF_8))
    val id = HexFormat.of.formatHex(hash).takeRight(IdLength)
    s"""<strong class="error"><span class="scribunto-error mw-scribunto-error-$id">""" +
      s"${Escaping.htmlWithApostrophe(message)}</span></strong>"

  /** As it stands inside an element. */
  private def html(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

  /** An error of a function of the host, which a module may catch. */
  private def fail(message: String): Nothing = machine.raise(text(message))

  private def text(text: String): LuaString = machine.made(text.getBytes(UTF_8))

  // Setting up

  /** Loads Scribunto's files and gives `mw.executeModule`. */
  private def setUp(): Value =
    runFile(LuaFiles.Init): Unit
    copyHere()
    offer(
      "loadPackage" -> (call => Array(loadPackage(string(call, 1)))),
      "loadPHPLibrary" -> (_ => none),
      "frameExists" -> (call => Array(Bool(frames.isKnown(string(call, 1))))),
      "newChildFrame" -> newChildFrame,
      "getExpandedArgument" -> (call =>
        frames.argument(string(call, 1), string(call, 2)).fold(none)(value => Array(text(value)))
      ),
      "getAllExpandedArguments" -> (call => Array(tableOf(frames.arguments(string(call, 1))))),
      "expandTemplate" -> (call =>
        Array(text(frames.template(string(call, 1), string(call, 2), entries(call, 3))))
      ),
      "callParserFunction" -> (call =>
        Array(text(frames.function(string(call, 1), string(call, 2), entries(call, 3))))
      ),
      "preprocess" -> (call => Array(text(frames.preprocess(string(call, 1), call.text(2))))),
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
        call(2) match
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
        page.titles.read(name).filter(pages.isModule).flatMap(moduleOn) match
          case None               => Nil
          case Some(Right(chunk)) => machine.load(chunk, machine.globals)
          case Some(Left(error))  =>
            fail(error.getMessage match
              case Placed(_, _, message) => message
              case message               => message)

  private def isElsewhere(name: String): Boolean = Elsewhere(name) || name.startsWith("ext.")

  private def newChildFrame(call: Arguments): Array[Value] =
    val title = call(2) match
      case text: LuaString => Some(Utf8.repaired(text))
      case _               => None
    Array(text(frames.child(string(call, 1), title, entries(call, 3))))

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

private object ScriptRun:

  /** `module:line: message`, all in one line. */
  private val Placed = "([^\n]*?):([0-9]+): ([^\n]*)\n?".r

  private val IdLength = 8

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
