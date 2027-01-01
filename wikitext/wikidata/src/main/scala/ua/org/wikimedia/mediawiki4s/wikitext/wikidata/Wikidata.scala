package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.EntitySource
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  ExtensionCall,
  ItemMessages,
  ScriptPage,
  SignLink
}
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
  * Values are written as plain text (`{{#property:}}`, `mw.wikibase.renderSnak`) or with links and
  * pictures (`{{#statements:}}`, `mw.wikibase.formatValue`).
  */
final class Wikidata(source: EntitySource, settings: WikidataSettings) extends LuaExtension:

  private[mediawiki4s] def libraries: Vector[Library] = Vector(Wikidata.Main, Wikidata.OfEntity)

  override private[mediawiki4s] def parserFunctions: Set[String] = Wikidata.Forms.keySet
  override private[mediawiki4s] def variables: Set[String] = Set("wbreponame")

  override private[mediawiki4s] def hasItems: Boolean = true

  private[mediawiki4s] def begin(page: ScriptPage): OnPage =
    val kept = KeptEntities(
      source,
      settings.entitiesOfPage,
      TermLanguages.chain(page.site.general.lang),
      settings.site
    )
    val signsOfItems = SignsOfItems(page, kept, settings.site)
    def reads(calls: Calls) = EntityReads(page, settings.site, kept, calls)
    new OnPage:
      override def signs(
          item: EntityId,
          asked: Set[String],
          calls: Calls
      ): Map[String, SignLink] = signsOfItems.links(item, asked, calls)
      def functions(library: Library, calls: Calls): Functions =
        val made = EntityFunctions(page, reads(calls), settings, calls)
        if library == Wikidata.Main then made.main else made.ofEntity
      override def parserFunction(id: String, call: ExtensionCall, calls: Calls): String =
        PropertyFunction(page, reads(calls), settings).written(call, Wikidata.Forms(id))
      override def variable(id: String): String =
        page.site.messages.getOrElse(Wikidata.RepositoryName, settings.repositoryName)

object Wikidata:

  /** The parser functions, and how each writes values. */
  private val Forms = Map("property" -> Form.Plain, "statements" -> Form.Rich)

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
