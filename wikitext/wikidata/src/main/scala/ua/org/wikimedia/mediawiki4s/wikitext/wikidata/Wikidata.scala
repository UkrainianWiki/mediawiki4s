package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExtensionCall, ItemMessages, ScriptPage}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Chunk

import ValueText.Form

/** What the modules of pages take from the items of Wikidata (`mw.wikibase`), as MediaWiki 1.47
  * with Wikibase does it: `LuaModules().having(Wikidata(source, settings))`. The items come from
  * `source`. Which of them a page took, and what of each, is in what the page used
  * ([[ua.org.wikimedia.mediawiki4s.wikitext.expand.Used]]).
  *
<<<<<<< HEAD
  * Values are written as plain text (`{{#property:}}`, `mw.wikibase.renderSnak`) or with links and
  * pictures (`{{#statements:}}`, `mw.wikibase.formatValue`).
=======
  * Values are written as plain text only: what would have links in it (`{{#statements:}}`,
  * `mw.wikibase.formatValue`) is left as it is written, with a problem that names the function.
>>>>>>> origin/main
  */
final class Wikidata(source: EntitySource, settings: WikidataSettings) extends LuaExtension:

  private[mediawiki4s] def libraries: Vector[Library] = Vector(Wikidata.Main, Wikidata.OfEntity)

<<<<<<< HEAD
  override private[mediawiki4s] def parserFunctions: Set[String] = Wikidata.Forms.keySet
=======
  override private[mediawiki4s] def parserFunctions: Set[String] = Set("property")
>>>>>>> origin/main
  override private[mediawiki4s] def variables: Set[String] = Set("wbreponame")

  private[mediawiki4s] def begin(page: ScriptPage): OnPage =
    val kept = KeptEntities(source, settings.entitiesOfPage)
    def reads(calls: Calls) = EntityReads(page, settings.site, kept, calls)
    new OnPage:
      def functions(library: Library, calls: Calls): Functions =
<<<<<<< HEAD
        val made = EntityFunctions(page, reads(calls), settings, calls)
        if library == Wikidata.Main then made.main else made.ofEntity
      override def parserFunction(id: String, call: ExtensionCall, calls: Calls): String =
        PropertyFunction(page, reads(calls), settings).written(call, Wikidata.Forms(id))
=======
        val made = EntityFunctions(page, EntityReads(page, kept, calls), settings, calls)
        if library == Wikidata.Main then made.main else made.ofEntity
      override def parserFunction(id: String, call: ExtensionCall, calls: Calls): String =
        PropertyFunction(page, EntityReads(page, kept, calls), settings).plain(call)
>>>>>>> origin/main
      override def variable(id: String): String =
        page.site.messages.getOrElse(Wikidata.RepositoryName, settings.repositoryName)

object Wikidata:

<<<<<<< HEAD
  /** The parser functions, and how each writes values. */
  private val Forms = Map("property" -> Form.Plain, "statements" -> Form.Rich)

=======
>>>>>>> origin/main
  private val RepositoryName = "wikibase-repo-name"

  /** The messages of a wiki that these modules show, for
    * [[ua.org.wikimedia.mediawiki4s.wikitext.expand.ExpansionSite.messages]]; one that is not there
    * is in English.
    */
  val MessageKeys: Vector[String] = ItemMessages.Keys :+ RepositoryName

  private val Main = library("mw.wikibase")
  private val OfEntity = library("mw.wikibase.entity")

  private def library(name: String): Library =
    val text = Using.resource(classOf[Wikidata].getResourceAsStream(s"lua/$name.lua")): in =>
      in.readAllBytes
    Library(
      name,
      Chunk.read(LuaString(text), s"@$name.lua").fold(throw _, identity),
      isLoaded = true
    )
