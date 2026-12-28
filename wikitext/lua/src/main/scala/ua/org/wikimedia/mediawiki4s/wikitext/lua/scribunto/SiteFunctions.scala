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
    if isOfPages then
      set(made, "talk", Num(if isTalk then id else id + 1))
      set(made, "associated", Num(if isTalk then id - 1 else id + 1))
    if space.id == Namespace.Main then nameMain(made)
    made

  /** The name for people of the main namespace, which has none: a message, which few modules ask
    * for.
    */
  private def nameMain(made: LuaTable): Unit =
    page.site.messages.get(MainName) match
      case Some(name) => set(made, "displayName", text(name))
      case None       =>
        made.metatable = Some(
          exchange.library(
            "__index" -> (call =>
              call(Key) match
                case key: LuaString if key.utf8 == "displayName" =>
                  throw Unsupported(Kind.MessageNotKnown(MainName))
                case _ => Array(Nil)
            )
          )
        )

private[lua] object SiteFunctions:
  private val MainName = "blanknamespace"

  /** The second argument of `__index`. */
  private val Key = 2
