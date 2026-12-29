package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.wikitext.expand.ScriptPage
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension.Calls
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php

import EntityReads.*

/** What the functions for modules and those for pages both take from the entities, with what is
  * kept of it for the page.
  */
private[wikidata] final class EntityReads(
    page: ScriptPage,
<<<<<<< HEAD
    site: String,
=======
>>>>>>> origin/main
    val kept: KeptEntities,
    calls: Calls
):

  val language: String = page.site.general.lang

  /** The page takes `aspect` of `id`. Of one merged into another it is taken there, and the page
    * depends on the merged one too.
    */
  def uses(id: EntityId, aspect: String): Unit = uses(id, kept.mergedInto(id), aspect)

  private def uses(id: EntityId, mergedInto: Option[EntityId], aspect: String): Unit =
    page.uses(mergedInto.getOrElse(id), aspect)
    if mergedInto.isDefined then page.uses(id, "O")

  /** The label or description of `id` for the wiki's language, and the language it is in. */
  def term(id: EntityId, kind: TermKind): Option[(String, String)] =
    val terms = kept.terms(id, TermLanguages.chain(language), calls.steps)
    val (asked, text) = TermLanguages.first(language)(kind.of(terms).get)
    asked.foreach(code => uses(id, terms.mergedInto, s"${kind.aspect}.$code"))
    text.map(_ -> asked.last)

  /** The one in the language `code` alone. */
  def termIn(id: EntityId, code: String, kind: TermKind): Option[String] =
    val terms = kept.terms(id, Vector(code), calls.steps)
    uses(id, terms.mergedInto, s"${kind.aspect}.$code")
    kind.of(terms).get(code)

<<<<<<< HEAD
  /** The page of `id` on this wiki. */
  def pageOf(id: EntityId): Option[String] = kept.pageOf(id, site, calls.steps)

=======
>>>>>>> origin/main
  /** The property that a page calls `name`, by its id or its label. */
  def property(name: String): Option[EntityId] =
    EntityId.parse(name).filter(_.isProperty) match
      case Some(id) => Option.when(kept.exists(id))(id)
      case None     =>
        val found = kept.property(name, language)
        found.foreach(uses(_, s"L.$language"))
        found

  /** Reads `id` whole, which is counted; `beyond` is for one too many. */
  def opened(id: EntityId)(beyond: => Nothing): Option[Php] =
    if !kept.mayOpen(id) then beyond
    whole(id)

  /** The same, uncounted. */
  def whole(id: EntityId): Option[Php] = kept.whole(id, calls.json)

private[wikidata] object EntityReads:

  /** Labels or descriptions, and what taking one is called. */
  final case class TermKind(aspect: String, of: Terms => Map[String, String])
  val Labels: TermKind = TermKind("L", _.labels)
  val Descriptions: TermKind = TermKind("D", _.descriptions)
