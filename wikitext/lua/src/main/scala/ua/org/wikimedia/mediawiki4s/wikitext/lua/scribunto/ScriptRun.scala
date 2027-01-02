package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.HexFormat

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.lua.lib.Libraries
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{LuaError, LuaString, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Chunk, Machine, Meter}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LanguageNaming, LuaExtension, LuaLimits}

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
    extensions: Vector[LuaExtension],
    naming: LanguageNaming,
    read: (String, String) => Either[LuaError, Chunk]
) extends Scripts:

  private val meter = Meter(limits)

  /** Parser functions are no modules: they work on when those have done all that they may. */
  private val meterOfFunctions = Meter(limits)
  private val pages = ModulePages(
    page,
    (name, text) =>
      // Also for one that another page has had read, so that a page always gives the same
      meter.steps(text.length.toLong * Meter.StepsOfParsing)
      read(name, text)
  )

  /** The libraries of extensions, which stay when the machine is another one. */
  private lazy val others = extensions.map(extension => extension -> extension.begin(page))

  private def libraries = others.flatMap: (extension, onPage) =>
    extension.libraries.map(_ -> onPage)

  def work: Long = meter.count + meterOfFunctions.count

  // scalafix:off DisableSyntax.var
  /** The machine of the modules, from the first call on. */
  private var running: Option[(Machine, Host)] = None
  // scalafix:on DisableSyntax.var

  /** What an outermost call has left behind that was given up: `mw.lua` stopped at any place, and
    * data with marks of tags that are no more. The next call begins with a new machine, which has
    * the work and the memory that the page has left.
    */
  def giveUp(): Unit = running = None

  private def started(): (Machine, Host) =
    running.getOrElse:
      meter.check()
      val machine = Machine(meter)
      Libraries.open(machine, () => page.now)
      val made = (machine, Host(page, machine, pages, absent, naming, libraries))
      running = Some(made)
      made

  // Calls of modules

  def invoke(
      module: String,
      function: => String,
      arguments: Vector[Passed],
      caller: ScriptFrame
  ): String =
    try
      pages.called(module).flatMap(title => pages.module(title).map(title -> _)) match
        case None                 => failed(notice("scribunto-common-nosuchmodule", module))
        case Some((title, chunk)) =>
          val name = function
          val (machine, host) = started()
          host.frames.within(caller.child(Some(title), arguments)):
            result(name, chunk.fold(throw _, run(machine, host, _, name)))
    catch
      case error: LuaError             => failed(messageOf(error.value))
      case error: LuaError.InHandler   => failed(told(error.getMessage))
      case error: LuaExtension.Stopped => failed(notice(error.key, error.values*))
      case stopped: Meter.Stopped      => ended(stopped.limit)

  def withoutFunction: String = failed(notice("scribunto-common-nofunction"))

  // Parser functions and variables of extensions

  def function(id: String, call: ExtensionCall): String =
    val onPage = having(id)(_.parserFunctions(id))
    try onPage.parserFunction(id, call, ParserCalls(meterOfFunctions))
    catch
      case error: LuaError             => failed(messageOf(error.value))
      case error: LuaExtension.Stopped => failed(notice(error.key, error.values*))
      case stopped: Meter.Stopped      => tooMuch(stopped)

  def variable(id: String): String = having(id)(_.variables(id)).variable(id)

  def signs(item: EntityId, asked: Set[String]): Map[String, SignLink] =
    try
      // Once stopped, a page asks for no more items
      meterOfFunctions.check()
      having("items")(_.hasItems).signs(item, asked, ParserCalls(meterOfFunctions))
    catch case stopped: Meter.Stopped => tooMuch(stopped)

  private def tooMuch(stopped: Meter.Stopped): Nothing =
    throw Unsupported(Kind.OverLimit(s"lua${stopped.limit}"))

  /** The extension that has `what`. */
  private def having(what: String)(has: LuaExtension => Boolean): LuaExtension.OnPage =
    others
      .collectFirst { case (extension, onPage) if has(extension) => onPage }
      .getOrElse(sys.error(what))

  private def run(machine: Machine, host: Host, chunk: Chunk, function: String): Array[Value] =
    machine.call(host.execute, Array(machine.load(chunk, machine.globals), host.text(function)))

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

private[lua] object ScriptRun:

  /** What a parser function may do, for which no machine of Lua is made. */
  private final class ParserCalls(meter: Meter) extends LuaExtension.Calls:
    def fail(message: String): Nothing = throw LuaError(LuaString.of(message))
    def stop(key: String, values: String*): Nothing = throw LuaExtension.Stopped(key, values)
    def steps(count: Long): Unit = meter.steps(count)
    def json(text: String): Option[Php] =
      val source = LuaString.of(text)
      meter.steps(source.length.toLong * Meter.StepsOfParsing)
      Json.read(source, Exchange.Holding(meter)).toOption

  private val IdLength = 8
