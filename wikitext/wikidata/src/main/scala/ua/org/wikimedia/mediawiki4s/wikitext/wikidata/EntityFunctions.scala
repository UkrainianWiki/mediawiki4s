package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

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
import EntityReads.{Descriptions, Labels, TermKind}
import EntityTables.{list, text, textOf}
import KeptEntities.MostSearches
import ValueText.Form

/** What Wikibase's Lua files ask of the host (`WikibaseLibrary.php`, `WikibaseEntityLibrary.php`).
  * The files check the types of what modules give.
  */
private[wikidata] final class EntityFunctions(
    page: ScriptPage,
    reads: EntityReads,
    settings: WikidataSettings,
    calls: Calls
):

  private val kept = reads.kept
  private val language = reads.language
<<<<<<< HEAD
  private val values = ValueText(page, reads, settings.hasMaps, page.empty.preprocess)
=======
  private val values = ValueText(page, reads)
>>>>>>> origin/main
  private val statementText = StatementText(reads, values)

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
      "resolvePropertyId" -> ofText(name => one(idOf(reads.property(name)))),
      "getSiteLinkPageName" -> (all => one(pageName(all))),
      "incrementExpensiveFunctionCount" -> (_ => countExpensive()),
      "isValidEntityId" -> ofText(id => one(Php.Truth(EntityId.parse(id).isDefined))),
      "getPropertyOrder" -> (_ => one(placesOfProperties)),
      "orderProperties" -> (all => one(all.headOption.fold(Php.Null)(ordered))),
      "incrementStatsKey" -> (_ => Vector.empty),
      "getEntityModuleName" -> (_ => one(text("mw.wikibase.entity")))
    ) ++ Vector[(String, Function)](
<<<<<<< HEAD
      "renderSnak" -> value(Form.Plain),
      "renderSnaks" -> listed(Form.Plain),
      "formatValue" -> value(Form.Rich),
      "formatValues" -> listed(Form.Rich)
    ),
=======
      "renderSnak" -> (all => one(text(values.plain(snak(all.headOption.getOrElse(Php.Null)))))),
      "renderSnaks" -> (all => one(text(listed(all))))
    ) ++ Vector("formatValue", "formatValues")
      .map(name => name -> notHere(s"mw.wikibase.$name")),
>>>>>>> origin/main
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
      "incrementStatsKey" -> (_ => Vector.empty),
<<<<<<< HEAD
      "formatPropertyValues" -> ofStatements(Form.Plain),
      "formatStatements" -> ofStatements(Form.Rich)
    ),
=======
      "formatPropertyValues" -> (all => one(ofStatements(all)))
    ) :+ "formatStatements" -> notHere("mw.wikibase.entity:formatStatements"),
>>>>>>> origin/main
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

  /** The entity that a module calls `id`, with blanks around it or not; what is no id ends the
    * module.
    */
  private def entityId(id: String): EntityId =
    EntityId.parse(id.trim).getOrElse(notAnId(id))

  private def notAnId(id: String): Nothing = calls.stop("wikibase-error-invalid-entity-id", id)

  /** The id of an item, not of a property. */
  private def item(all: Vector[Php]): Option[EntityId] =
    textAt(all, 0).flatMap(EntityId.parse).filterNot(_.isProperty)

  /** The wiki that a module names second, else this one. */
  private def siteOf(all: Vector[Php]): String =
    textAt(all, 1).filter(_.nonEmpty).getOrElse(settings.site)

  private def countExpensive(): Vector[Php] =
    if page.expensive() then Vector.empty else calls.fail("too many expensive function calls")

  // What the page takes

  private def used(id: String, aspect: String): Vector[Php] =
    EntityId.parse(id.trim).foreach(reads.uses(_, aspect))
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
    EntityId
      .parse(id)
      .flatMap(reads.term(_, kind))
      .fold(Vector(Php.Null, Php.Null))((term, code) => Vector(text(term), text(code)))

  private def termIn(kind: TermKind): Function = all =>
    val found =
      for
        id <- textAt(all, 0).flatMap(EntityId.parse)
        code <- textAt(all, 1).filter(TermLanguages.isKnown)
        text <- reads.termIn(id, code, kind).orElse(converted(id, code, kind))
        if !TermLanguages.isReplaced(code)
      yield text
    one(found.fold(Php.Null)(text))

  /** A label in another writing of the language `code` would be converted, which is not here. */
  private def converted(id: EntityId, code: String, kind: TermKind): Option[Nothing] =
    val others = TermLanguages.otherWritings(code)
    if others.nonEmpty && kind.of(kept.terms(id, others, calls.steps)).nonEmpty then
      throw Unsupported(Kind.NoLanguage(code))
    None

  // Entities

  /** Counts `id` among those the page reads whole. */
  private def opened(id: EntityId): Option[Php] =
    reads.opened(id)(beyond)

  private def beyond: Nothing = calls.stop(
    "wikibase-error-exceeded-entity-access-limit",
    kept.count.toString,
    settings.entitiesOfPage.toString
  )

  private def entity(id: String): Php =
    opened(entityId(id)).fold(Php.Null)(EntityTables.whole(_, language))

  private def exists(id: String): Boolean =
    val known = entityId(id)
    reads.uses(known, "O")
    kept.exists(known)

  private def statements(all: Vector[Php]): Php =
    val id = entityId(textAt(all, 0).getOrElse(""))
    val property = textAt(all, 1)
      .flatMap(EntityId.parse)
      .filter(_.isProperty)
      .getOrElse(calls.stop("wikibase-error-serialize-error"))
    reads.uses(id, s"C.${property.value}")
    val areBest = textAt(all, Third).contains("best")
    opened(id).fold(Php.Null)(EntityTables.statements(_, property.value, areBest))

  private def referenced(all: Vector[Php]): Php =
    if !kept.maySearch() then
      calls.fail(
        page.notice(
          "wikibase-error-exceeded-referenced-entity-id-limit",
          "",
          MostSearches.toString
        )
      )
    def strictId(id: String): EntityId = EntityId.parse(id).getOrElse(notAnId(id))
    val from = strictId(textAt(all, 0).getOrElse(""))
    val property = strictId(textAt(all, 1).getOrElse(""))
    val targets =
      all.lift(Third).fold(Vector.empty)(EntityTables.values).flatMap(textOf).map(strictId)
    if !property.isProperty then Php.Null
    else
      val found = References.find(from, targets.toSet): id =>
        Option.unless(kept.isMergedTwice(id)):
          kept
            .whole(id, calls.json)
            .fold(Vector.empty)(EntityTables.named(_, property.value))
            .flatMap(EntityId.parse)
      found match
        case References.Found.Entity(id) => text(id.value)
        case References.Found.Nothing    => Php.Null
        case References.Found.GivenUp    => Php.Truth(false)

  // Values as text

  private def snak(value: Php): Snak =
    Snak.of(value).getOrElse(notASnak)

<<<<<<< HEAD
  private def value(form: Form): Function = all =>
    one(text(values.written(snak(all.headOption.getOrElse(Php.Null)), form)))

=======
>>>>>>> origin/main
  private def notASnak: Nothing = calls.stop("wikibase-error-deserialize-error")

  /** Snaks as an entity has them, by their properties, or one after another; equal ones once
    * (`SnakListDeserializer.php`).
    */
<<<<<<< HEAD
  private def listed(form: Form): Function = all =>
=======
  private def listed(all: Vector[Php]): String =
>>>>>>> origin/main
    val snaks = all.headOption
      .fold(Vector.empty)(EntityTables.entries)
      .flatMap:
        case (_: Long, one)                => Vector(one)
        case (_, several @ Php.Entries(_)) => EntityTables.values(several)
        case _                             => notASnak
<<<<<<< HEAD
    val read = snaks.map(one => one -> snak(one)).distinctBy(partsOf)
    one(text(values.list(read.map((_, snak) => values.written(snak, form)), form)))
=======
    values.list(
      snaks
        .map(one => one -> snak(one))
        .distinctBy(partsOf)
        .map((_, read) => values.plain(read))
    )
>>>>>>> origin/main

  /** What makes a snak another one: a value may be written in several ways. */
  private def partsOf(snak: Php, read: Snak): Vector[Option[Php | DataValue]] =
    val value = read match
      // Of a time not everything is read
      case Snak.Known(_, _, DataValue.Time(_, _) | DataValue.Entity(None) | DataValue.Broken) =>
        EntityTables.field(snak, "datavalue")
      case Snak.Known(_, _, value) => Some(value)
      case _                       => None
    Vector("property", "snaktype").map(EntityTables.field(snak, _)) :+ value

<<<<<<< HEAD
  private def ofStatements(form: Form): Function = all =>
=======
  private def ofStatements(all: Vector[Php]): Php =
>>>>>>> origin/main
    val asked = textAt(all, 0).getOrElse("")
    val id = EntityId.parse(asked).getOrElse(notAnId(asked))
    val ranks = all
      .lift(Third)
      .filterNot(_ == Php.Null)
      .map(EntityTables.values(_).collect { case Php.Whole(rank) => rank }.toSet)
<<<<<<< HEAD
    val written = statementText.written(id, textAt(all, 1).getOrElse(""), ranks, form)(beyond)
    one(written.fold(Php.Null)(text))
=======
    statementText.plain(id, textAt(all, 1).getOrElse(""), ranks)(beyond).fold(Php.Null)(text)
>>>>>>> origin/main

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
    found.foreach(reads.uses(_, linkTo(site)))
    found

  /** The item `id`, or the one it was merged into, of which the page takes `aspect`. */
  private def current(id: EntityId, aspect: String): EntityId =
    kept
      .mergedInto(id)
      .fold(id): to =>
        reads.uses(id, "X")
        to
      .tap(reads.uses(_, aspect))

  private def pageName(all: Vector[Php]): Php =
    val site = siteOf(all)
    item(all)
      .map(current(_, linkTo(site)))
      .flatMap(kept.pageOf(_, site, calls.steps))
      .fold(Php.Null)(text)

  private def badges(all: Vector[Php]): Vector[Php] =
    item(all)
      .map(current(_, "S"))
      .flatMap(kept.whole(_, calls.json))
      .fold(Vector.empty)(EntityTables.badges(_, siteOf(all)))

  // Properties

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
