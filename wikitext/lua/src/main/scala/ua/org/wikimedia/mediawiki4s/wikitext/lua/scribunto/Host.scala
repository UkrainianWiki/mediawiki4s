package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.annotation.unused

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LanguageNaming
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension.{Calls, Library, OnPage, Stopped}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.{Bool, LuaString, Nil, Num, Value}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.*

import Host.*

/** Scribunto's Lua files on `machine`, and the functions that they ask of MediaWiki. A library that
  * is not here stops the module that looks for it, but for those `absent` from the wiki too.
  */
private[lua] final class Host(
    page: ScriptPage,
    machine: Machine,
    pages: ModulePages,
    absent: Set[String],
    naming: LanguageNaming,
    others: Vector[(Library, OnPage)]
):

  private val exchange = Exchange(machine)
  import exchange.{fail, field, library, set}
  export exchange.text

  private val ustring = Ustring(exchange)
  private val texts = TextFunctions(page, exchange)
  private val uri = Uri(page, exchange)
  private val hash = Hash(exchange)
  private val svg = Svg(page, exchange)
  private val site = SiteFunctions(page, exchange)
  private val titles = TitleFunctions(page, exchange, pages, uri)
  private val languages = LanguageFunctions(page, exchange, naming)
  private val messages = MessageFunctions(page, exchange)
  private val data = DataFunctions(page, exchange)

  /** The frames of the running module. */
  val frames: Frames = Frames(page, machine.meter, fail)

  machine.holder = Some: live =>
    frames.addTo(live)
    ustring.addTo(live)

  /** `mw.executeModule`, which runs a function of a module. */
  val execute: Value = setUp()

  /** Loads the files. */
  private def setUp(): Value =
    runFile(LuaFiles.Init): Unit
    copyHere()
    offer(
      "loadPackage" -> (call => Array(loadPackage(string(call, 1)))),
      "loadPHPLibrary" -> (call =>
        val name = string(call, 1)
        others
          .find((library, _) => library.name == name && !library.isLoaded)
          .fold(none)((library, onPage) => Array(setUpOther(library, onPage)))
      ),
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
      "preprocess" -> (call =>
        exchange.parsing(call.text(Second))
        Array(text(frames.preprocess(string(call, 1), call.text(Second))))
      ),
      "incrementExpensiveFunctionCount" -> countExpensive,
      "isSubsting" -> (_ => Array(Bool.False)),
      "getFrameTitle" -> (call => Array(text(frames.titleOf(string(call, 1))))),
      "setTTL" -> (_ => none),
      "addWarning" -> addWarning,
      "loadJsonData" -> (call => Array(loadJsonData(string(call, 1))))
    )
    val mw = runFile(LuaFiles.Mw) match
      case table: LuaTable => table
      case other           => sys.error(other.kind)
    checkHere(mw)
    val options = LuaTable(machine.meter, 0, 0)
    machine.call(field(mw, "setupInterface"), Array(options)): Unit
    setUpLibrary(LuaFiles.Site, site.functions, site.options)
    setUpLibrary(LuaFiles.Ustring, ustring.functions, ustring.options)
    setUpLibrary(LuaFiles.Language, languages.functions, languages.options)
    setUpLibrary(LuaFiles.Message, messages.functions, messages.options)
    setUpLibrary(LuaFiles.Title, titles.functions, titles.options)
    setUpLibrary(LuaFiles.Text, texts.functions, texts.options)
    setUpLibrary(LuaFiles.Uri, uri.functions, uri.options)
    setUpLibrary(
      LuaFiles.Html,
      Vector.empty,
      exchange.table(
        "uniqPrefix" -> LuaString.of(ScriptPage.MarkStart),
        "uniqSuffix" -> LuaString.of(ScriptPage.MarkEnd)
      )
    )
    setUpLibrary(LuaFiles.Hash, hash.functions, exchange.table())
    setUpLibrary(LuaFiles.Svg, svg.functions, svg.options)
    val extensions = LuaTable(machine.meter, 0, 0)
    set(extensions, "ParserFunctions", library("expr" -> expression))
    if !isAbsent(DataLibrary) then
      val tables = library(exchange.counted(data.functions)*)
      set(extensions, "data", tables)
      field(machine.globals, "package") match
        case packages: LuaTable =>
          field(packages, "loaded") match
            case loaded: LuaTable => set(loaded, DataLibrary, tables)
            case _                => ()
        case _ => ()
    set(mw, "ext", extensions)
    if page.site.syntax.words.extensionTags(TagOfStyles) && !isAbsent(LuaFiles.Styles) then
      setUpLibrary(LuaFiles.Styles, Vector("makeTag" -> tagOfStyles), exchange.table())
    others.foreach((library, onPage) => if library.isLoaded then setUpOther(library, onPage): Unit)
    watch(extensions, "mw.ext", _ => true)
    watch(mw, "mw", Elsewhere)
    field(mw, "executeModule")

  private def runFile(name: String): Value =
    run(LuaFiles.required(name).getOrElse(sys.error(name)))

  private def run(chunk: Chunk): Value =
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
                  .of(table, machine)
                  .fold(machine.invoke(clone, Array(table)))(Array(_))
              case other => Array(other)
        )
      case _ => ()

  /** Puts [[DataCheck]] in the place of the function that looks through the data of `mw.loadData`,
    * which is left what is not in order: it tells what is wrong.
    */
  private def checkHere(mw: LuaTable): Unit =
    val cell = Some(field(mw, "loadData"))
      .collect { case load: Closure => load }
      .flatMap(_.cell(DataCheck.Name))
      .getOrElse(sys.error("mw.loadData does not look through its data"))
    val own = cell.value
    lazy val here: LuaFunction = LuaFunction.holding(machine, Array(own)): call =>
      if DataCheck.isPlain(call(1), machine.globals, machine) then none
      else
        // It calls itself by the same variable
        cell.value = own
        try machine.invoke(own, Array(call(1)))
        finally cell.value = here
    cell.value = here

  /** Gives the next file its `mw_interface`. */
  private def offer(functions: (String, Arguments => Array[Value])*): Unit =
    set(machine.globals, "mw_interface", library(exchange.counted(functions)*))

  /** Runs the file `name`, which makes a library of these functions. */
  private def setUpLibrary(
      name: String,
      functions: Seq[(String, Arguments => Array[Value])],
      options: LuaTable
  ): Unit =
    offer(functions*)
    begin(runFile(name), options): Unit

  /** `library` with its `setupInterface` called. */
  private def begin(library: Value, options: Value): Value = library match
    case table: LuaTable =>
      machine.call(field(table, "setupInterface"), Array(options)): Unit
      table
    case other => sys.error(other.kind)

  /** Runs the file of `library`, an extension's. */
  private def setUpOther(library: Library, onPage: OnPage): Value =
    val functions = onPage.functions(library, calls)
    val offered = functions.all.map: (name, body) =>
      name -> ((call: Arguments) =>
        body(call.values.toVector.map(exchange.toPhp)).map(exchange.toLua).toArray
      )
    offer(offered*)
    begin(run(library.file), exchange.toLua(functions.options))

  /** Made when it is first needed, while the files are loaded. */
  private lazy val calls: Calls = new Calls:
    def fail(message: String): Nothing = exchange.fail(message)
    def stop(key: String, values: String*): Nothing = throw Stopped(key, values)
    def steps(count: Long): Unit = machine.meter.steps(count)
    def json(text: String): Option[Php] =
      val source = LuaString.of(text)
      exchange.parsing(source)
      Json.read(source, exchange.holding()).toOption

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
    if !isAbsent(name) then throw Unsupported(Kind.NoLuaLibrary(name))

  private def isAbsent(name: String): Boolean =
    absent.exists(library => name == library || name.startsWith(s"$library."))

  // What the files ask of the host

  /** The library of styles is no file that is found by its name: it puts itself where `require`
    * looks first, when the wiki has it.
    */
  private def loadPackage(name: String): Value =
    LuaFiles.required(name).filter(_ => name != LuaFiles.Styles) match
      case Some(chunk) => machine.load(chunk, machine.globals)
      case None        =>
        if name.startsWith("mw.") && isElsewhere(name.stripPrefix("mw.")) then refuse(name)
        page.titles.read(name).filter(pages.isModule).flatMap(pages.module) match
          case None               => Nil
          case Some(Right(chunk)) => machine.load(chunk, machine.globals)
          case Some(Left(error))  =>
            fail(error.getMessage match
              case Placed(_, _, message) => message
              case message               => message)

  /** Whether `name` is one of these libraries or a part of one. */
  private def isElsewhere(name: String): Boolean =
    val library = name.takeWhile(_ != '.')
    Elsewhere(library) || library == "ext" && library != name

  private def newChildFrame(call: Arguments): Array[Value] =
    val title = call(Second) match
      case text: LuaString => Some(Utf8.repaired(text))
      case _               => None
    Array(text(frames.child(string(call, 1), title, entries(call, Third))))

  /** A preview alone shows the warning. */
  private def addWarning(call: Arguments): Array[Value] =
    if call(1).kind != "string" then fail("bad argument #1 to 'addWarning' (string expected)")
    none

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
    val source = LuaString.of(written)
    exchange.parsing(source)
    Json
      .read(source, exchange.holding())
      .fold(_ => Nil, value => exchange.toLua(TextFunctions.forLua(value)))

  private def expression(call: Arguments): Array[Value] = call(1) match
    case text: LuaString =>
      exchange.parsing(text)
      Array(page.expression(Utf8.repaired(text)).fold(fail(""))(this.text))
    case other =>
      fail(
        "bad argument #1 to 'mw.ext.ParserFunctions.expr' " +
          s"(string expected, got ${other.kind})"
      )

  /** The tag that asks for the style sheet of a name. Without a name MediaWiki fails to show the
    * page.
    */
  private def tagOfStyles(call: Arguments): Array[Value] =
    val name = call(1) match
      case _: LuaString => string(call, 1)
      case number: Num  => Exchange.written(number.value)
      case truth: Bool  => if truth eq Bool.True then "1" else ""
      case _            => throw Unsupported(Kind.NoLuaFunction(s"${LuaFiles.Styles}.link"))
    Array(text(frames.function("empty", s"#tag:$TagOfStyles", Vector(1L -> "", "src" -> name))))

  // Values

  private def none: Array[Value] = Array.empty

  private def string(call: Arguments, number: Int): String =
    val text = call.text(number)
    exchange.parsing(text)
    Utf8.repaired(text)

  /** The texts of a table. When one of them is not UTF-8, all are cleaned. */
  private def entries(call: Arguments, number: Int): Vector[(PhpArray.Key, String)] =
    val all = exchange.toPhp(call.table(number)) match
      case Php.Entries(all) => all
      case _                => Vector.empty
    machine.meter.steps(all.size.toLong * Meter.StepsOfParsing)
    all.foreach:
      case (_, Php.Text(value)) => exchange.parsing(value)
      case _                    => ()
    val areValid = all.forall:
      case (key, Php.Text(value)) =>
        Utf8.isValid(value) && (key match
          case name: LuaString => Utf8.isValid(name)
          case _               => true)
      case _ => true
    val read = if areValid then Utf8.repaired else Utf8.cleaned
    all.collect:
      case (key: Long, Php.Text(value))      => key -> read(value)
      case (key: LuaString, Php.Text(value)) => read(key) -> read(value)

  private def tableOf(entries: Vector[(PhpArray.Key, String)]): LuaTable =
    val table = LuaTable(machine.meter, 0, 0)
    machine.hold(table)
    entries.foreach((key, value) => table.set(PhpArray.valueOf(key), text(value)))
    machine.release()
    table

private object Host:

  /** The numbers of arguments. */
  private val Second = 2
  private val Third = 3

  /** The tag of the extension TemplateStyles. */
  private val TagOfStyles = "templatestyles"

  /** The tables of Commons, of the extension JsonConfig. */
  private val DataLibrary = "mw.ext.data"

  /** Libraries of `mw` that a module may look for and that are not here. */
  private val Elsewhere = Set(
    "wikibase",
    "smw"
  )
