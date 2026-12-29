package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.concurrent.atomic.AtomicInteger

import scala.collection.immutable.{TreeMap, VectorMap}
import scala.util.chaining.scalaUtilChainingOps

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension.{Calls, Functions}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString

import EntityFunctions.*
import EntityTables.{list, text, textOf}

/** What Wikibase's Lua files ask of the host (`WikibaseLibrary.php`, `WikibaseEntityLibrary.php`).
  * The files check the types of what modules give.
  */
private[wikidata] final class EntityFunctions(
    page: ScriptPage,
    kept: KeptEntities,
    settings: WikidataSettings,
    calls: Calls
):

  private val language = page.site.general.lang
  private val searches = AtomicInteger()

  /** Those of `mw.wikibase`. */
  def main: Functions = Functions(
    Vector[(String, Function)](
      "getLabel" -> ofText(term(_, Labels)),
      "getLabelByLanguage" -> termIn(Labels),
      "getDescription" -> ofText(term(_, Descriptions)),
      "getDescriptionByLanguage" -> termIn(Descriptions),
      "getEntity" -> ofText(id => one(entity(id))),
      "entityExists" -> ofText(id => one(Php.Truth(exists(id)))),
      "getBadges" -> (all => one(list(badges(all)))),
      "getEntityStatements" -> (all => one(statements(all))),
      "addStatementWithQualOrRefUsage" -> usesProperty("CQR"),
      "getEntityUrl" -> ofText(id => one(EntityId.parse(id).fold(Php.Null)(address))),
      "getEntityId" -> (all => one(idOf(itemOf(all)))),
      "getReferencedEntityId" -> (all => one(referenced(all))),
      "resolvePropertyId" -> ofText(name => one(idOf(property(name)))),
      "getSiteLinkPageName" -> (all => one(pageName(all))),
      "incrementExpensiveFunctionCount" -> (_ => countExpensive()),
      "isValidEntityId" -> ofText(id => one(Php.Truth(EntityId.parse(id).isDefined))),
      "getPropertyOrder" -> (_ => one(placesOfProperties)),
      "orderProperties" -> (all => one(all.headOption.fold(Php.Null)(ordered))),
      "incrementStatsKey" -> (_ => Vector.empty),
      "getEntityModuleName" -> (_ => one(text("mw.wikibase.entity")))
    ) ++ Vector("renderSnak", "formatValue", "renderSnaks", "formatValues")
      .map(name => name -> notHere(s"mw.wikibase.$name")),
    options("allowArbitraryDataAccess" -> Php.Truth(true), "siteGlobalID" -> text(settings.site))
  )

  /** Those of `mw.wikibase.entity`. */
  def ofEntity: Functions = Functions(
    Vector[(String, Function)](
      "addStatementUsage" -> usesProperty("C"),
      "addStatementWithQualOrRefUsage" -> usesProperty("CQR"),
      "addLabelUsage" -> usesTerm("L"),
      "addDescriptionUsage" -> usesTerm("D"),
      "addAliasUsage" -> usesTerm("A"),
      "addTitleOrSiteLinksUsage" -> (all => usesLink(all)),
      "addOtherUsage" -> ofText(id => used(id, "O")),
      "incrementStatsKey" -> (_ => Vector.empty)
    ) ++ Vector("formatStatements", "formatPropertyValues")
      .map(name => name -> notHere(s"mw.wikibase.entity:$name")),
    options("languageCode" -> text(language), "globalSiteId" -> text(settings.site))
  )

  /** With what tells the files to count each call and where to begin, which is nothing here. */
  private def options(own: (String, Php)*): Php =
    val counted = Vector(
      "trackLuaFunctionCallsSampleRate" -> Php.Whole(1),
      "trackLuaFunctionCallsCounterOffset" -> Php.Whole(0)
    )
    Php.Entries((own ++ counted).map((name, value) => LuaString.of(name) -> value).toVector)

  // Arguments and answers

  private def one(value: Php): Vector[Php] = Vector(value)

  private def idOf(id: Option[EntityId]): Php = id.fold(Php.Null)(id => text(id.value))

  /** A function whose first argument is a text. */
  private def ofText(answer: String => Vector[Php]): Function =
    _.headOption.flatMap(textOf).fold(one(Php.Null))(answer)

  private def textAt(all: Vector[Php], at: Int): Option[String] = all.lift(at).flatMap(textOf)

  private def notHere(name: String): Function = _ => throw Unsupported(Kind.NoLuaFunction(name))

  /** The entity that a module calls `id`; what is no id ends the module. */
  private def entityId(id: String): EntityId =
    EntityId.parse(id.trim).getOrElse(calls.stop("wikibase-error-invalid-entity-id", id))

  /** The id of an item, not of a property. */
  private def item(all: Vector[Php]): Option[EntityId] =
    textAt(all, 0).flatMap(EntityId.parse).filterNot(_.isProperty)

  /** The wiki that a module names second, else this one. */
  private def siteOf(all: Vector[Php]): String =
    textAt(all, 1).filter(_.nonEmpty).getOrElse(settings.site)

  private def countExpensive(): Vector[Php] =
    if page.expensive() then Vector.empty else calls.fail("too many expensive function calls")

  // What the page takes

  /** The page takes `aspect` of `id`. Of one merged into another it is taken there, and the page
    * depends on the merged one too.
    */
  private def uses(id: EntityId, aspect: String): Unit = uses(id, kept.mergedInto(id), aspect)

  private def uses(id: EntityId, mergedInto: Option[EntityId], aspect: String): Unit =
    page.uses(mergedInto.getOrElse(id), aspect)
    if mergedInto.isDefined then page.uses(id, "O")

  private def used(id: String, aspect: String): Vector[Php] =
    EntityId.parse(id.trim).foreach(uses(_, aspect))
    Vector.empty

  private def usesProperty(aspect: String): Function = all =>
    for
      id <- textAt(all, 0)
      property <- textAt(all, 1).flatMap(EntityId.parse).filter(_.isProperty)
    do used(id, s"$aspect.${property.value}"): Unit
    Vector.empty

  private def usesTerm(aspect: String): Function = all =>
    val code = textAt(all, 1).filter(TermLanguages.isKnown)
    ofText(id => used(id, code.fold(aspect)(code => s"$aspect.$code")))(all)

  private def usesLink(all: Vector[Php]): Vector[Php] =
    ofText(id => used(id, linkTo(siteOf(all))))(all)

  /** The page of an item on this wiki is another aspect than those on others. */
  private def linkTo(site: String): String = if site == settings.site then "T" else "S"

  // Labels and descriptions

  /** The text for the wiki's language, and the language it is in. */
  private def term(id: String, kind: TermKind): Vector[Php] =
    val found =
      for
        id <- EntityId.parse(id)
        terms = kept.terms(id, TermLanguages.chain(language))
        (asked, text) = TermLanguages.first(language)(kind.of(terms).get)
        _ = asked.foreach(code => uses(id, terms.mergedInto, s"${kind.aspect}.$code"))
        text <- text
      yield Vector(EntityTables.text(text), EntityTables.text(asked.last))
    found.getOrElse(Vector(Php.Null, Php.Null))

  private def termIn(kind: TermKind): Function = all =>
    val found =
      for
        id <- textAt(all, 0).flatMap(EntityId.parse)
        code <- textAt(all, 1).filter(TermLanguages.isKnown)
        terms = kept.terms(id, Vector(code))
        _ = uses(id, terms.mergedInto, s"${kind.aspect}.$code")
        text <- kind.of(terms).get(code).orElse(converted(id, code, kind))
        if !TermLanguages.isReplaced(code)
      yield text
    one(found.fold(Php.Null)(text))

  /** A label in another writing of the language `code` would be converted, which is not here. */
  private def converted(id: EntityId, code: String, kind: TermKind): Option[Nothing] =
    val others = TermLanguages.otherWritings(code)
    if others.nonEmpty && kind.of(kept.terms(id, others)).nonEmpty then
      throw Unsupported(Kind.NoLanguage(code))
    None

  // Entities

  /** Counts `id` among those the page reads whole. */
  private def opened(id: EntityId): Option[Php] =
    if !kept.mayOpen(id) then
      calls.stop(
        "wikibase-error-exceeded-entity-access-limit",
        kept.count.toString,
        settings.entitiesOfPage.toString
      )
    kept.whole(id, calls.json)

  private def entity(id: String): Php =
    opened(entityId(id)).fold(Php.Null)(EntityTables.whole(_, language))

  private def exists(id: String): Boolean =
    val known = entityId(id)
    uses(known, "O")
    kept.exists(known)

  private def statements(all: Vector[Php]): Php =
    val id = entityId(textAt(all, 0).getOrElse(""))
    val property = textAt(all, 1)
      .flatMap(EntityId.parse)
      .filter(_.isProperty)
      .getOrElse(calls.stop("wikibase-error-serialize-error"))
    uses(id, s"C.${property.value}")
    val areBest = textAt(all, Third).contains("best")
    opened(id).fold(Php.Null)(EntityTables.statements(_, property.value, areBest))

  private def referenced(all: Vector[Php]): Php =
    if searches.incrementAndGet() > MostSearches then
      calls.fail(
        page.notice(
          "wikibase-error-exceeded-referenced-entity-id-limit",
          "",
          MostSearches.toString
        )
      )
    val from = entityId(textAt(all, 0).getOrElse(""))
    val property = entityId(textAt(all, 1).getOrElse(""))
    val targets =
      all.lift(Third).fold(Vector.empty)(EntityTables.values).flatMap(textOf).map(entityId)
    if !property.isProperty then Php.Null
    else
      val found = References.find(from, targets.toSet): id =>
        Option.when(kept.mayOpen(id)):
          kept
            .whole(id, calls.json)
            .fold(Vector.empty)(EntityTables.named(_, property.value))
            .flatMap(EntityId.parse)
      found match
        case References.Found.Entity(id) => text(id.value)
        case References.Found.Nothing    => Php.Null
        case References.Found.GivenUp    => Php.Truth(false)

  private def address(id: EntityId): Php =
    text(s"${settings.repository}/wiki/Special:EntityPage/${id.value}")

  // Pages

  /** The item of a page of this wiki or of another. */
  private def itemOf(all: Vector[Php]): Option[EntityId] =
    val site = siteOf(all)
    val name = textAt(all, 0).getOrElse("")
    val title = page.titles.read(name).map(page.titles.pageTitle)
    val found =
      if site == settings.site then title.flatMap(kept.itemOf)
      else
        kept
          .itemWith(site, name)
          .orElse(title.map(_.value).filter(_ != name).flatMap(kept.itemWith(site, _)))
    found.foreach(uses(_, linkTo(site)))
    found

  /** The item `id`, or the one it was merged into, of which the page takes `aspect`. */
  private def current(id: EntityId, aspect: String): EntityId =
    kept
      .mergedInto(id)
      .fold(id): to =>
        uses(id, "X")
        to
      .tap(page.uses(_, aspect))

  private def pageName(all: Vector[Php]): Php =
    val site = siteOf(all)
    item(all)
      .map(current(_, linkTo(site)))
      .flatMap(kept.whole(_, calls.json))
      .flatMap(EntityTables.page(_, site))
      .fold(Php.Null)((title, _) => text(title))

  private def badges(all: Vector[Php]): Vector[Php] =
    item(all)
      .map(current(_, "S"))
      .flatMap(opened)
      .flatMap(EntityTables.page(_, siteOf(all)))
      .fold(Vector.empty)((_, badges) => badges)

  // Properties

  private def property(name: String): Option[EntityId] =
    EntityId
      .parse(name)
      .filter(id => id.isProperty && kept.exists(id))
      .orElse:
        val found = kept.property(name, language)
        found.foreach(uses(_, s"L.$language"))
        found

  /** The places of properties by the wiki's own page. */
  private lazy val places: Option[VectorMap[String, Int]] =
    val title =
      Title(ns = Namespace.MediaWiki, text = TitleText(PropertyOrder.Page))
    val text = page.source(title)
    if text.isEmpty then page.note(Kind.MessageNotKnown(PropertyOrder.Page))
    text.map(PropertyOrder.of)

  private def placesOfProperties: Php =
    places.fold(Php.Null): places =>
      Php.Entries(
        places.map((property, at) => LuaString.of(property) -> Php.Whole(at.toLong)).toVector
      )

  private def placeOf(property: Php): Option[Int] =
    for
      id <- textOf(property)
      places <- places
      at <- places.get(id)
    yield at

  private def ordered(all: Php): Php =
    val asked = EntityTables.values(all)
    if asked.isEmpty then Php.Entries(Vector.empty)
    else
      val placed =
        asked.map(one => placeOf(one) -> one)
      val known = TreeMap.from(placed.collect { case (Some(at), one) => at -> one })
      list(known.values.toVector ++ placed.collect { case (None, one) => one })

private[wikidata] object EntityFunctions:

  /** Where the third argument of a function is. */
  private val Third = 2

  private type Function = Vector[Php] => Vector[Php]

  /** How often a page may look for a referenced entity (`referencedEntityIdAccessLimit`). */
  private val MostSearches = 3

  /** Labels or descriptions, and what taking one is called. */
  private final case class TermKind(aspect: String, of: Terms => Map[String, String])
  private val Labels = TermKind("L", _.labels)
  private val Descriptions = TermKind("D", _.descriptions)
