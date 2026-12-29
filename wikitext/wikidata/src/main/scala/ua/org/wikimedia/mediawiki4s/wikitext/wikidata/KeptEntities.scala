package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Unsupported
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php

/** What one page has asked `source` for, each thing once. What the source does not know ends the
  * call of the module.
  *
  * @param most
  *   how many entities the page may read whole
  */
private[wikidata] final class KeptEntities(source: EntitySource, most: Int):

  import KeptEntities.*

  private val answers = mutable.Map.empty[EntityId, EntityAnswer]
  private val read = mutable.Map.empty[EntityId, Option[Php]]
  private val heads = mutable.Map.empty[EntityId, Option[Head]]
  private val opened = mutable.Set.empty[EntityId]
  private val searches = AtomicInteger()
  private val known = mutable.Map.empty[EntityId, Terms]
  private val asked = mutable.Set.empty[(EntityId, String)]
  private val pages = mutable.Map.empty[PageTitle, Option[EntityId]]
  private val links = mutable.Map.empty[(String, String), Option[EntityId]]
  private val properties = mutable.Map.empty[(String, String), Option[EntityId]]

  private def answer(id: EntityId): EntityAnswer =
    answers.getOrElseUpdate(id, source.entities(Vector(id)).getOrElse(id, unknown(id.value)))

  private def unknown(what: String): Nothing = throw Unsupported(Kind.ItemNotKnown(what))

  /** What `id` was merged into, if it was. */
  def mergedInto(id: EntityId): Option[EntityId] = answer(id) match
    case EntityAnswer.Redirect(to) => Some(to)
    case _                         => None

  /** Whether `id` was merged into an entity that was merged itself. */
  def isMergedTwice(id: EntityId): Boolean = mergedInto(id).exists(mergedInto(_).isDefined)

  /** Whether there is an entity `id`, or one that it was merged into. */
  def exists(id: EntityId): Boolean = found(id).isDefined

  /** The JSON of `id`, or of what it was merged into; of one merged twice there is none. */
  private def found(id: EntityId): Option[String] = itself(mergedInto(id).getOrElse(id))

  /** The JSON of `id`, `None` for one that is merged or missing. */
  private def itself(id: EntityId): Option[String] =
    answer(id) match
      case EntityAnswer.Found(json) => Some(json)
      case _                        => None

  /** How many entities were opened. */
  def count: Int = opened.size

  /** Counts `id` among those read whole, unless it is one too many. */
  def mayOpen(id: EntityId): Boolean =
    opened(id) || (opened.size < most && opened.add(id))

  /** Whether `id` is counted already. */
  def isOpened(id: EntityId): Boolean = opened(id)

  /** Whether the page may look for one more referenced entity. */
  def maySearch(): Boolean = searches.incrementAndGet() <= MostSearches

  /** The entity `id` as it is, read by `parse` when it is first asked for. A text that is no entity
    * tells nothing about it.
    */
  def whole(id: EntityId, parse: String => Option[Php]): Option[Php] =
    read.getOrElseUpdate(
      id,
      found(id).map(parse(_).filter(isEntity).getOrElse(unknown(id.value)))
    )

  private def isEntity(value: Php): Boolean =
    EntityTables.textIn(value, "id").flatMap(EntityId.parse).isDefined

  /** The names and pages of `id` itself, not of what it was merged into. They are read once;
    * `count` gets the work of it.
    */
  private def head(id: EntityId, count: Long => Unit): Option[Head] =
    heads.getOrElseUpdate(
      id,
      itself(id).map: json =>
        count(json.length.toLong)
        EntityJson.head(json).getOrElse(unknown(id.value))
    )

  /** The page of `id` itself on the wiki `site`. */
  def pageOf(id: EntityId, site: String, count: Long => Unit): Option[String] =
    head(id, count).flatMap(_.pages.get(site))

  /** The labels and descriptions of `id` in `languages`, and maybe in others: from where the source
    * has them apart, else from the whole entity.
    */
  def terms(id: EntityId, languages: Vector[String], count: Long => Unit): Terms =
    val lacking = languages.filterNot(code => asked(id -> code))
    if lacking.nonEmpty then
      val more = source.terms(Vector(id), lacking).getOrElse(id, ownTerms(id, count))
      asked ++= lacking.map(id -> _)
      val before = known.getOrElse(id, Terms.Empty)
      known(id) = Terms(
        before.labels ++ more.labels,
        before.descriptions ++ more.descriptions,
        more.mergedInto
      )
    known.getOrElse(id, Terms.Empty)

  private def ownTerms(id: EntityId, count: Long => Unit): Terms =
    val into = mergedInto(id)
    head(into.getOrElse(id), count).fold(Terms.Empty)(_.terms).copy(mergedInto = into)

  /** The item of the page `title` of this wiki. */
  def itemOf(title: PageTitle): Option[EntityId] =
    pages.getOrElseUpdate(
      title,
      source.itemsOf(Vector(title)).getOrElse(title, unknown(title.value))
    )

  /** The item of the page `title` of the wiki `site`. */
  def itemWith(site: String, title: String): Option[EntityId] =
    links.getOrElseUpdate(
      site -> title,
      source.itemsWith(site, Vector(title)).getOrElse(title, unknown(title))
    )

  /** The property called `label` in `language`. */
  def property(label: String, language: String): Option[EntityId] =
    properties.getOrElseUpdate(
      label -> language,
      source.properties(Vector(label), language).getOrElse(label, unknown(label))
    )

private[wikidata] object KeptEntities:

  /** How often a page may look for a referenced entity (`referencedEntityIdAccessLimit`). */
  val MostSearches: Int = 3

  /** What pages ask of far more entities than they read whole.
    *
    * @param pages
    *   by the wikis that they are on
    */
  final case class Head(terms: Terms, pages: Map[String, String])
