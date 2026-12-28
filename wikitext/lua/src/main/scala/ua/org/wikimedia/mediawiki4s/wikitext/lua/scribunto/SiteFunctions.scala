package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.{Arguments, LuaTable}

import SiteFunctions.*

/** What `mw.site` asks of the host (`SiteLibrary.php`): what the wiki is called and its namespaces.
  * What a wiki counts in its database is not here.
  */
private[lua] final class SiteFunctions(page: ScriptPage, exchange: Exchange):

  import exchange.{set, table, text}

  private val titles = page.titles

  def functions: Vector[(String, Arguments => Array[Value])] = Vector(
    "getNsIndex" -> (call =>
      val name = exchange.string("getNsIndex", call, 1)
      exchange.parsing(name)
      Array(
        titles.namespace(Utf8.repaired(name)).fold[Value](Bool.False)(space => Num(space.value))
      )
    ),
    "loadStats" -> notHere("mw.site.stats"),
    "interwikiMap" -> notHere("mw.site.interwikiMap")
  )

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

  /** The second argument of `__index`. */
  private val Key = 2
