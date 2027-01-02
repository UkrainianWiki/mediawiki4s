package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.collection.mutable
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, LuaTable}

import TitleFunctions.*

/** What `mw.title` asks of the host (`TitleLibrary.php`). A question about a page counts as
  * expensive the first time, for the whole page.
  */
private[lua] final class TitleFunctions(
    page: ScriptPage,
    exchange: Exchange,
    pages: ModulePages,
    uri: Uri
):
  import exchange.{fail, failType, set, text}

  private val titles = page.titles

  /** The titles that were asked about, and those whose number is known by it. */
  private val asked = mutable.Set.empty[String]
  private val byId = mutable.Map.empty[Long, Title]

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "newTitle" -> newTitle,
    "makeTitle" -> makeTitle,
    "newBatchLookupExistence" -> newBatch,
    "getExpensiveData" -> (_ => Array(exchange.table())),
    "getUrl" -> address,
    "getContent" -> (call =>
      Array(titleOf("getContent", call).flatMap(contentOf).fold[Value](Nil)(text(_)))
    ),
    "redirectTarget" -> (call =>
      val target = for
        title <- titleOf("redirectTarget", call)
        content <- contentOf(title)
        target <- targetOf(title, content)
      yield about(target)
      Array(target.getOrElse(Nil))
    ),
    "getFileInfo" -> fileInfo,
    "getFileMetadata" -> fileMetadata,
    "getCategories" -> notHere("mw.title.categories"),
    "protectionLevels" -> protectionLevels,
    "cascadingProtection" -> notHere("mw.title.cascadingProtection"),
    "recordVaryFlag" -> (_ => Array.empty),
    "getPageLangCode" -> (call =>
      Array(
        titleOf("getPageLangCode", call).fold[Value](Nil)(title => text(page.languageOf(title)))
      )
    ),
    "getAttributeValue" -> (call =>
      val field = read(exchange.string("getAttributeValue", call, Second))
      Array(titleOf("getAttributeValue", call).fold[Value](Nil)(fieldOfExtension(_, field)))
    )
  )

  def options: LuaTable =
    exchange.table("thisTitle" -> about(page.title), "NS_MEDIA" -> Num(Namespace.Media.value))

  private def notHere(name: String)(call: Arguments): Array[Value] =
    throw Unsupported(Kind.NoLuaFunction(name))

  // Making titles

  private def newTitle(call: Arguments): Array[Value] =
    val title = call(1) match
      case number: Num     => ofId(number.value.toLong)
      case name: LuaString =>
        titles.read(read(name), namespace("title.new", call, Second, Some(Namespace.Main)))
      case other => failType("title.new", 1, "number or string", other)
    Array(title.fold[Value](Nil)(about))

  private def ofId(id: Long): Option[Title] =
    if id == 0 then None
    else Some(byId.getOrElse(id, throw Unsupported(Kind.NoLuaFunction("mw.title.new(id)"))))

  private def makeTitle(call: Arguments): Array[Value] =
    val space = namespace("makeTitle", call, 1, None)
    val name = read(exchange.string("makeTitle", call, Second))
    def more(number: Int) =
      if call(number) eq Nil then "" else read(exchange.string("makeTitle", call, number))
    val fragment = more(Third)
    val interwiki = more(Fourth)
    val written = Vector(interwiki, titles.nameOf(space).getOrElse("")).filter(_.nonEmpty) :+ name
    val whole = written.mkString(":") + (if fragment.isEmpty then "" else s"#$fragment")
    Array(titles.readPlain(whole).fold[Value](Nil)(about))

  /** The namespace that an argument tells by its number or by one of its names. */
  private def namespace(
      name: String,
      call: Arguments,
      number: Int,
      other: Option[Namespace]
  ): Namespace =
    def ofNumber(id: Int) =
      titles.namespaces
        .find(_.id.value == id)
        .fold(fail(name, number, s"unrecognized namespace number '$id'"))(_.id)
    call(number) match
      case Nil if other.isDefined => other.getOrElse(Namespace.Main)
      case id: Num                => ofNumber(id.value.toInt)
      case text: LuaString        =>
        val written = read(text)
        if IsNumber.matches(written) then ofNumber(written.trim.toDouble.toInt)
        else
          titles
            .namespace(written)
            .getOrElse(fail(name, number, s"unrecognized namespace name '$written'"))
      case other => failType(name, number, "namespace number or name", other)

  private def read(text: LuaString): String =
    exchange.parsing(text)
    Utf8.repaired(text)

  private def titleOf(name: String, call: Arguments): Option[Title] =
    titles.read(read(exchange.string(name, call, 1)))

  // What a title tells

  /** What is known of `title` by its name, with the rest behind it: see [[later]]. */
  private def about(title: Title): LuaTable =
    val space = title.ns
    val made = exchange.table(
      "isCurrentTitle" -> Bool(titles.pageTitle(title) == titles.pageTitle(page.title)),
      "interwiki" -> text(title.interwiki.getOrElse("")),
      "namespace" -> Num(space.value),
      "nsText" -> text(titles.nameOf(space).getOrElse("").replace(' ', '_')),
      "text" -> text(title.text.value),
      "fragment" -> text(title.fragment.getOrElse("").replace('_', ' ')),
      "thePartialUrl" -> text(page.partialAddress(title))
    )
    if title.interwiki.isEmpty then set(made, "isLocal", Bool.True)
    if space != Namespace.File && space != Namespace.Media then set(made, "file", Bool.False)
    made.metatable = Some(
      exchange.library(
        "__index" -> (call =>
          Array(call(Second) match
            case key: LuaString =>
              val value = later(title, key.utf8)
              if value ne Nil then made.set(key, value)
              value
            case _ => Nil)
        )
      )
    )
    made

  /** What has to be asked, and only when a module reads it: a source may not know all of it. */
  private def later(title: Title, field: String): Value = field match
    case "isLocal" =>
      Bool(title.interwiki.forall(page.isLocal))
    case "exists" =>
      if title.ns != Namespace.Special then ask(title)
      Bool(page.exists(title))
    case "id" =>
      ask(title)
      Num(idOf(title).toDouble)
    case "isRedirect" =>
      ask(title)
      Bool(contentOf(title).flatMap(targetOf(title, _)).isDefined)
    case "contentModel" =>
      ask(title)
      LuaString.of(modelOf(title))
    case _ => Nil

  /** The field `name` that an extension gives a title, `nil` where none does. Each question counts,
    * apart from those of [[ask]].
    */
  private def fieldOfExtension(title: Title, name: String): Value = name match
    case "isDisambiguationPage" if !page.site.hasDisambiguation => Nil
    case "isDisambiguationPage" if !isOfPages(title)            => Bool.False
    case "isDisambiguationPage"                                 =>
      countExpensive()
      Bool(page.isDisambiguation(title))
    case "pageImage" | "pageAssessments" =>
      throw Unsupported(Kind.NoLuaFunction(s"mw.title.$name"))
    case _ => Nil

  /** Counts the first question about `title`, unless it is the page itself. */
  private def ask(title: Title): Unit =
    val name = titles.format(title)
    if !asked(name) then
      if name != titles.format(page.title) then countExpensive()
      asked += name

  private def countExpensive(): Unit =
    if !page.expensive() then fail("too many expensive function calls")

  private def isOfPages(title: Title): Boolean =
    title.interwiki.isEmpty && title.ns.value >= Namespace.Main.value && title.text.value.nonEmpty

  private def idOf(title: Title): Long =
    if !isOfPages(title) || !page.exists(title) then 0
    else
      val id = page.id(title)
      byId(id) = title.copy(fragment = None)
      id

  private def contentOf(title: Title): Option[String] =
    if !isOfPages(title) then None
    else
      val found = page.content(title)
      found.foreach(text => exchange.machine.meter.steps(text.length.toLong))
      found

  private def targetOf(title: Title, content: String): Option[Title] = modelOf(title) match
    case Wikitext                                              => page.redirect(content)
    case Module                                                => pages.target(content)
    case Css | Script if content.startsWith("/* #REDIRECT */") =>
      throw Unsupported(Kind.NoLuaFunction("mw.title.redirectTarget"))
    case _ => None

  /** The kind of the content of `title`, as MediaWiki tells it by a page's name. */
  private def modelOf(title: Title): String =
    val name = title.text.value
    val isOfInterface = title.ns == Namespace.MediaWiki ||
      title.ns == Namespace.User && name.contains('/')
    if title.interwiki.isDefined then Wikitext
    else if pages.isStyles(title) then "sanitized-css"
    else if pages.isModule(title) then Module
    else if pages.isJson(title) then "json"
    else if isOfInterface && name.endsWith(".css") then Css
    else if isOfInterface && name.endsWith(".js") then Script
    else Wikitext

  /** The levels of each action that `title` is protected from, or could be. */
  private def protectionLevels(call: Arguments): Array[Value] =
    val levels = titleOf("protectionLevels", call).map: title =>
      page
        .protections(title)
        .getOrElse(fail("too many expensive function calls"))
        .map: (action, levels) =>
          val each =
            levels.zipWithIndex.map((level, n) => (n + 1L) -> Php.Text(LuaString.of(level)))
          LuaString.of(action) -> Php.Entries(each)
    Array(levels.fold[Value](Nil)(all => exchange.toLua(Php.Entries(all))))

  // Files, addresses and many titles at once

  /** The file that the first argument of `name` names, a question that is counted each time. */
  private def fileOf(name: String, call: Arguments): Option[Option[FileFacts]] =
    titleOf(name, call)
      .filter(title => title.ns == Namespace.File || title.ns == Namespace.Media)
      .map: title =>
        countExpensive()
        page.file(title)

  private def fileInfo(call: Arguments): Array[Value] =
    Array(fileOf("getFileInfo", call).fold[Value](Bool.False)(_.fold(ofMissing)(factsOf)))

  private def ofMissing: Value = exchange.table("exists" -> Bool.False)

  private def factsOf(file: FileFacts): Value =
    val made = exchange.toLua(
      entries(
        "exists" -> Php.Truth(true),
        "width" -> Php.Whole(file.width),
        "height" -> Php.Whole(file.height),
        "mimeType" -> Php.Text(LuaString.of(file.mime)),
        "length" -> Php.Real(file.seconds),
        "size" -> Php.Whole(file.bytes),
        "pages" -> file.pageCount.fold(Php.Null)(pagesOf(file, _))
      )
    )
    for
      facts <- tableOf(made)
      pages <- tableOf(exchange.field(facts, "pages"))
      number <- (1 to file.pageCount.getOrElse(0)).drop(1)
      size <- tableOf(pages.get(number))
    do size.metatable = Some(NotTold)
    made

  /** The sizes of the pages of a book: a source tells only that of the first, so the others are
    * empty.
    */
  private def pagesOf(file: FileFacts, count: Int): Php =
    val first = entries("width" -> Php.Whole(file.width), "height" -> Php.Whole(file.height))
    Php.Entries(
      (1 to count).toVector.map: number =>
        number.toLong -> (if number == 1 then first else Php.Entries(Vector.empty))
    )

  private def entries(all: (String, Php)*): Php =
    Php.Entries(all.toVector.map((name, value) => LuaString.of(name) -> value))

  private def tableOf(value: Value): Option[LuaTable] = value match
    case table: LuaTable => Some(table)
    case _               => None

  /** What stops a module that reads a field of the table that has it. Without `__pairs`, as each
    * `{{#invoke:}}` copies what an earlier one asked of files, for which Scribunto has a global.
    */
  private lazy val NotTold: LuaTable =
    exchange.library(
      "__index" -> (_ => throw Unsupported(Kind.NoLuaFunction("mw.title.file.pages")))
    )

  private def fileMetadata(call: Arguments): Array[Value] =
    val which = read(exchange.string("getFileMetadata", call, Second))
    if fileOf("getFileMetadata", call).flatten.isDefined then
      throw Unsupported(Kind.NoLuaFunction(s"mw.title.file.$which"))
    Array(exchange.table())

  private def address(call: Arguments): Array[Value] =
    val name = read(exchange.string("getUrl", call, 1))
    val which = read(exchange.string("getUrl", call, Second))
    val query = call(Third) match
      case Nil                                    => ""
      case written @ (_: LuaString | _: LuaTable) => read(uri.query(written))
      case other                                  => failType(which, 1, "table or string", other)
    val protocol = call(Fourth) match
      case Nil             => "relative"
      case text: LuaString => text.utf8
      case other           => failType(which, Second, "string", other)
    if which == "fullUrl" && !Protocols(protocol) then
      failType(which, Second, "'http', 'https', 'relative', or 'canonical'", call(Fourth))
    val written = titles
      .read(name)
      .map: title =>
        val isCanonical = which == "fullUrl" && protocol == "canonical"
        val function = if isCanonical then "canonicalurl" else which.toLowerCase
        val address = page.address(function, title, query)
        if which == "fullUrl" && protocol.startsWith("http") && address.startsWith("//") then
          s"$protocol:$address"
        else address
    Array(written.fold[Value](Nil)(text(_)))

  private def newBatch(call: Arguments): Array[Value] =
    val names = call(1) match
      case table: LuaTable => exchange.toPhp(table)
      case other           => failType(Batch, 1, "table", other)
    val space = namespace(Batch, call, Second, Some(Namespace.Main))
    val byNumber = names match
      case Php.Entries(all) => all.toMap
      case _                => Map.empty[Php.Key, Php]
    val made = LuaTable(exchange.machine.meter, 0, 0)
    exchange.machine.hold(made)
    val looked = Vector
      .range(1, byNumber.size + 1)
      .flatMap: number =>
        val title = byNumber.get(number.toLong) match
          case Some(Php.Text(name))  => titles.read(read(name), space)
          case None | Some(Php.Null) =>
            fail("First argument to mw.title.newBatch must be contiguous table")
          case Some(other) =>
            fail(
              s"bad argument #$number to '$Batch title list' " +
                s"(string expected, got ${other.kind})"
            )
        // A title that is looked up now is made anew of its name alone
        title.foreach: title =>
          val isNew = isOfPages(title) && !asked(titles.format(title))
          made.set(Num(number), about(if isNew then title.copy(fragment = None) else title))
        title.filter(title => isOfPages(title) && !asked(titles.format(title)))
    looked.grouped(TitlesOfQuestion).foreach(_ => countExpensive())
    asked ++= looked.map(titles.format)
    exchange.machine.release()
    Array(made)

private[lua] object TitleFunctions:

  /** The numbers of arguments. */
  private val Second = 2
  private val Third = 3
  private val Fourth = 4

  private val Batch = "mw.title.newBatch"

  /** How many titles of a batch count as one question. */
  private val TitlesOfQuestion = 25

  private val Protocols = Set("http", "https", "relative", "canonical")

  /** Kinds of content. */
  private val Wikitext = "wikitext"
  private val Module = "Scribunto"
  private val Css = "css"
  private val Script = "javascript"

  /** What PHP reads as a number. */
  private val IsNumber: Regex = "\\s*[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?\\s*".r
