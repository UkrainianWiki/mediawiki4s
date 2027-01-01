package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ScriptPage, SignLink, Unsupported}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension.Calls
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php

/** What the signs of a formula stand for by an item of Wikidata, as the extension Math takes it
  * (`MathWikibaseConnector::getUrlFromSymbol`). The page is not told to have used the items, since
  * the wiki does not keep that either.
  */
private[wikidata] final class SignsOfItems(page: ScriptPage, kept: KeptEntities, site: String):
  import SignsOfItems.*

  /** The entities that the formulas have asked for, or were about to. */
  private val counted = mutable.Set.empty[EntityId]
  private val named = mutable.Map.empty[EntityId, Either[Kind, Map[String, Option[EntityId]]]]
  private val found = mutable.Map.empty[EntityId, Either[Kind, Option[SignLink]]]

  /** Where those of `asked` lead by `item`. A thing that nobody knows about is a problem of the
    * page and leaves the others their links.
    */
  def links(item: EntityId, asked: Set[String], calls: Calls): Map[String, SignLink] =
    val all =
      once(named, item)(thingsOf(item, calls)).fold(kind => throw Unsupported(kind), identity)
    // An item may have far more parts than the formula has signs
    val things = asked.flatMap(sign => all.get(sign).flatten.map(sign -> _)).toMap
    kept.expectNames(
      things.values.toVector.distinct.filter(id => !found.contains(id) && mayAsk(id))
    )
    for
      (sign, id) <- things
      link <- once(found, id)(linkTo(id, calls)).fold(untold, identity)
    yield sign -> link

  private def untold(kind: Kind): Option[SignLink] =
    page.note(kind)
    None

  /** What `read` tells of `id`, asked for once, also when nobody knows about it. */
  private def once[A](known: mutable.Map[EntityId, Either[Kind, A]], id: EntityId)(
      read: => A
  ): Either[Kind, A] =
    def told =
      if !mayAsk(id) || kept.held >= MostHeld then Left(Kind.OverLimit("formula-items"))
      else
        try Right(read)
        catch case unknown: Unsupported => Left(unknown.kind)
    known.getOrElseUpdate(id, told)

  /** Counts `id` before it is asked for, unless it is one too many. The wiki has no such limit. */
  private def mayAsk(id: EntityId): Boolean =
    counted(id) || (counted.size < MostAsked && counted.add(id))

  /** What each sign of the formula of `item` stands for, `None` for what is no item. A sign that is
    * there twice has the last one, whatever their ranks.
    */
  private def thingsOf(item: EntityId, calls: Calls): Map[String, Option[EntityId]] =
    if item.isProperty || kept.isMerged(item) then Map.empty
    else
      val claims =
        kept.whole(item, calls.json).flatMap(EntityTables.field(_, "claims")).getOrElse(Nothing)
      def about(property: String) =
        EntityTables.field(claims, property).fold(Vector.empty)(EntityTables.values)
      val parts = about(HasPart)
      (if parts.nonEmpty then parts else about(InFormula)).flatMap(signOf).toMap

  /** The last sign that `statement` tells, and the last thing. */
  private def signOf(statement: Php): Option[(String, Option[EntityId])] =
    val qualifiers = EntityTables
      .field(statement, "qualifiers")
      .fold(Vector.empty)(EntityTables.values(_).flatMap(EntityTables.values))
    val values =
      for
        snak <- EntityTables.field(statement, "mainsnak").toVector ++ qualifiers
        property <- EntityTables.textIn(snak, "property")
        value <- EntityTables.field(snak, "datavalue").flatMap(EntityTables.field(_, "value"))
      yield property -> value
    for
      sign <- values.collect { case (Signs(), Php.Text(text)) => text.utf8 }.lastOption
      thing <- values.collect { case (Things(), value) => value }.lastOption
    yield sign -> EntityTables.textIn(thing, "id").flatMap(EntityId.parse).filterNot(_.isProperty)

  private def linkTo(thing: EntityId, calls: Calls): Option[SignLink] =
    for
      title <- kept.pageOf(thing, site, calls.steps)
      address <- page.address("canonicalurl", title, "")
    yield
      val own = page.site.general.lang
      val labels = kept.names(thing, TermLanguages.chain(own), calls.steps).labels
      val (_, label) = TermLanguages.first(own)(labels.get)
      SignLink(address, label.fold("")((text, _) => text))

private object SignsOfItems:

  private val Nothing = Php.Entries(Vector.empty)

  /** The properties of Wikidata by which the extension goes on every wiki of Wikimedia: what the
    * thing has as its parts, and what its formula has.
    */
  private val HasPart = "P527"
  private val InFormula = "P7235"

  /** Those that tell a sign: that of a quantity, a formula and what a formula has. */
  private val Signs = "P416|P2534|P7235".r

  /** Those that tell what it stands for. */
  private val Things = "P527|P9758".r

  /** How many entities the formulas of one page may ask for. */
  private val MostAsked = 5_000

  /** With so many characters of JSON held for the page its formulas ask for nothing more: a source
    * without names apart gives each thing whole.
    */
  private val MostHeld = 100_000_000L
