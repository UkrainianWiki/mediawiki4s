package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, PageTitle, SiteInfo, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  CategorySize,
  NumberFunctions,
  ScriptPage,
  Unsupported
}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, LuaTable}

import SiteFunctions.*

/** What `mw.site` asks of the host (`SiteLibrary.php`): what the wiki is called and its namespaces.
  * The pages of a namespace are not counted here.
  */
private[lua] final class SiteFunctions(page: ScriptPage, exchange: Exchange):

  import exchange.{set, table, text}

  private val titles = page.titles

  /** The categories that modules asked about, each of which counted once as expensive. */
  private val categories = mutable.Map.empty[PageTitle, CategorySize]

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "getNsIndex" -> (call =>
      val name = exchange.string("getNsIndex", call, 1)
      exchange.parsing(name)
      Array(
        titles.namespace(Utf8.repaired(name)).fold[Value](Bool.False)(space => Num(space.value))
      )
    ),
    "loadStats" -> (_ =>
      Array(
        table(
          "pages" -> Num(numbers.pages.toDouble),
          "articles" -> Num(numbers.articles.toDouble),
          "files" -> Num(numbers.files.toDouble),
          "edits" -> Num(numbers.edits.toDouble),
          "users" -> Num(numbers.users.toDouble),
          "activeUsers" -> Num(numbers.activeUsers.toDouble),
          "admins" -> Num(numbers.admins.toDouble)
        )
      )
    ),
    "usersInGroup" -> (call =>
      val group = Utf8.repaired(exchange.string("usersInGroup", call, 1))
      Array(Num(NumberFunctions.membersOf(group, numbers).toDouble))
    ),
    "pagesInCategory" -> pagesInCategory,
    "pagesInNamespace" -> notHere("mw.site.stats.pagesInNamespace"),
    "interwikiMap" -> interwikiMap
  )

  /** What the wiki counts, which is asked for only by a module that reads it. */
  private def numbers: SiteInfo.Numbers =
    page.numbers.getOrElse(throw Unsupported(Kind.NoLuaFunction("mw.site.stats")))

  private def pagesInCategory(call: Arguments): Array[Value] =
    val name = exchange.string(InCategory, call, 1)
    val which = call(Second) match
      case Nil => "all"
      case _   => exchange.string(InCategory, call, Second).utf8
    exchange.parsing(name)
    titles.inNamespace(Namespace.Category, Utf8.repaired(name)) match
      case None        => Array(Num(0))
      case Some(title) =>
        val size = categories.getOrElseUpdate(titles.pageTitle(title), sizeOf(title))
        val numbers = Vector(
          "all" -> size.all,
          "subcats" -> size.subcategories,
          "files" -> size.files,
          "pages" -> size.pages
        ).map((kind, number) => kind -> Num(number.toDouble))
        if which == "*" then Array(table(numbers*))
        else
          numbers
            .collectFirst { case (`which`, number) => Array[Value](number) }
            .getOrElse(exchange.failType(InCategory, Second, KindsOfPages, call(Second)))

  private def sizeOf(title: Title): CategorySize =
    if !page.expensive() then exchange.fail("too many expensive function calls")
    page
      .categorySize(title)
      .getOrElse(throw Unsupported(Kind.NoLuaFunction("mw.site.stats.pagesInCategory")))

  private def interwikiMap(call: Arguments): Array[Value] =
    val isWanted: SiteInfo.Interwiki => Boolean = call(1) match
      case Nil               => _ => true
      case filter: LuaString =>
        filter.utf8 match
          case "local"  => _.local
          case "!local" => !_.local
          case other    => exchange.fail("interwikiMap", 1, s"unknown filter '$other'")
      case other => exchange.failType("interwikiMap", 1, "string", other)
    val all = page.site.interwiki.getOrElse:
      throw Unsupported(Kind.NoLuaFunction("mw.site.interwikiMap"))
    val map = table()
    exchange.machine.hold(map)
    all.filter(isWanted).foreach(one => set(map, one.prefix, about(one)))
    exchange.machine.release()
    Array(map)

  private def about(one: SiteInfo.Interwiki): LuaTable =
    val made = table(
      "prefix" -> text(one.prefix),
      "url" -> text(one.ownUrl),
      "isProtocolRelative" -> Bool(one.protocolRelative),
      "isLocal" -> Bool(one.local),
      "isTranscludable" -> Bool(one.transcludable),
      "isCurrentWiki" -> Bool(one.currentWiki),
      "isExtraLanguageLink" -> Bool(one.extraLanguage.isDefined)
    )
    one.extraLanguage.foreach: shown =>
      shown.text.foreach(word => set(made, "displayText", text(word)))
      shown.siteName.foreach(name => set(made, "tooltip", text(name)))
    made

  private def notHere(name: String)(call: Arguments): Array[Value] =
    throw Unsupported(Kind.NoLuaFunction(name))

  def options: LuaTable =
    val general = page.site.general
    val options = table(
      "siteName" -> text(general.sitename),
      "server" -> text(general.server),
      "scriptPath" -> text(general.scriptpath),
      "stylePath" -> text(s"${general.scriptpath}/skins"),
      "currentVersion" -> text(general.generator.stripPrefix("MediaWiki ")),
      "wikiId" -> text(general.wikiid)
    )
    exchange.machine.hold(options)
    val namespaces = LuaTable(exchange.machine.meter, 0, 0)
    set(options, "namespaces", namespaces)
    titles.namespaces.foreach(space => namespaces.set(Num(space.id.value), about(space)))
    exchange.machine.release()
    options

  private def about(space: NamespaceInfo): LuaTable =
    val id = space.id.value
    val isTalk = id > 0 && (id & 1) == 1
    val isOfPages = id >= Namespace.Main.value
    val made = table(
      "id" -> Num(id),
      "name" -> text(space.name),
      "canonicalName" -> text(space.canonical.getOrElse("")),
      "hasSubpages" -> Bool(space.subpages),
      "hasGenderDistinction" ->
        Bool(space.id == Namespace.User || space.id == Namespace.UserTalk),
      "isCapitalized" -> Bool(space.caseRule == NamespaceInfo.Case.FirstLetter),
      "isContent" -> Bool(space.content),
      "isIncludable" -> Bool.True,
      "isMovable" -> Bool(isOfPages),
      "isSubject" -> Bool(!isTalk),
      "isTalk" -> Bool(isTalk),
      "aliases" -> exchange.toLua(
        Php.Entries(
          titles
            .aliases(space.id)
            .zipWithIndex
            .map((name, n) => (n + 1L) -> Php.Text(LuaString.of(name.replace(' ', '_'))))
        )
      ),
      "subject" -> Num(if isTalk then id - 1 else id)
    )
    if space.id == Namespace.Main then
      page.site.messages.get(MainName).foreach(name => set(made, "displayName", text(name)))
    if isOfPages then
      set(made, "talk", Num(if isTalk then id else id + 1))
      set(made, "associated", Num(if isTalk then id - 1 else id + 1))
    val unknown = notKnown(space)
    if unknown.nonEmpty then
      made.metatable = Some(
        exchange.library(
          "__index" -> (call =>
            call(Key) match
              case key: LuaString => unknown.get(key.utf8).foreach(kind => throw Unsupported(kind))
              case _              => ()
            Array(Nil)
          )
        )
      )
    made

  /** What a module that asks for it is told, by the field: the name for people of the main
    * namespace, a message, and the kind of content of one that is not MediaWiki's or Scribunto's,
    * which have none.
    */
  private def notKnown(space: NamespaceInfo): Map[String, Kind] =
    val isOwn = space.id.value > Namespace.CategoryTalk.value &&
      space.id != ModulePages.Module && space.id.value != ModulePages.Module.value + 1
    val isNameless =
      space.id == Namespace.Main && !page.site.messages.contains(MainName)
    Map.empty ++
      Option.when(isNameless)("displayName" -> Kind.MessageNotKnown(MainName)) ++
      Option.when(isOwn)(
        "defaultContentModel" -> Kind.NoLuaFunction("mw.site.defaultContentModel")
      )

private[lua] object SiteFunctions:
  private val MainName = "blanknamespace"

  private val InCategory = "pagesInCategory"
  private val Second = 2

  /** What may be asked of a category, as the error for anything else tells it. */
  private val KindsOfPages = "one of '*', 'all', 'pages', 'subcats', or 'files'"

  /** The second argument of `__index`. */
  private val Key = 2
