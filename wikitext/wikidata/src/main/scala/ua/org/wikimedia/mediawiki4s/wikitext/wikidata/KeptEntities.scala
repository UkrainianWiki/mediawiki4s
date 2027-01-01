package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Unsupported
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php

/** What one page has asked `source` for, each thing once. What the source does not know ends the
  * call of the module.
  *
  * @param most
  *   how many entities the page may read whole
  * @param languages
  *   those in which the wiki looks for a name, asked for together with whatever is asked first
  * @param site
  *   what Wikidata calls the wiki
  */
private[wikidata] final class KeptEntities(
    source: EntitySource,
    most: Int,
    languages: Vector[String],
    site: String
):

  import KeptEntities.*

  private val answers = mutable.Map.empty[EntityId, EntityAnswer]
  private val read = mutable.Map.empty[EntityId, Option[Php]]
  private val summaries = mutable.Map.empty[EntityId, Option[Summary]]
  private val opened = mutable.Set.empty[EntityId]
  private val searches = AtomicInteger()
  private val characters = AtomicLong()
  private val apart = mutable.Map.empty[EntityId, Told]
  private val pages = mutable.Map.empty[PageTitle, Option[EntityId]]
  private val links = mutable.Map.empty[(String, String), Option[EntityId]]
  private val properties = mutable.Map.empty[(String, String), Option[EntityId]]

  private def answer(id: EntityId): EntityAnswer =
    answers.getOrElseUpdate(
      id, {
        val told = source.entities(Vector(id)).getOrElse(id, unknown(id.value))
        told match
          case EntityAnswer.Found(json) => characters.addAndGet(json.length.toLong): Unit
          case _                        => ()
        told
      }
    )

  /** How many characters the JSON of the entities has that are held whole. */
  def held: Long = characters.get

  private def unknown(what: String): Nothing = throw Unsupported(Kind.ItemNotKnown(what))

  /** What the source has of `id` apart from the whole, with the names in `more` and the pages on
    * `sites` too; `None` when it has nothing apart, or when the whole is here already.
    */
  private def told(
      id: EntityId,
      more: Vector[String] = Vector.empty,
      sites: Vector[String] = Vector.empty
  ): Option[Summary] =
    if answers.contains(id) then None
    else
      val before = apart.getOrElse(id, Told.Nothing)
      val lacking = (languages ++ more).distinct.filterNot(before.languages)
      val lackingSites = (site +: sites).distinct.filterNot(before.sites)
      if lacking.isEmpty && lackingSites.isEmpty then Some(before.summary)
      else
        source
          .summaries(Vector(id), lacking, lackingSites)
          .get(id)
          .map(summary => keep(id, before.and(Told(summary, lacking.toSet, lackingSites.toSet))))

  private def keep(id: EntityId, now: Told): Summary =
    apart(id) = now
    // What it was merged into is known by that as well
    if now.summary.isThere then
      now.summary.mergedInto.foreach(apart.getOrElseUpdate(_, now.ofItself): Unit)
    now.summary

  /** Asks for the names of `ids` and their pages on this wiki in one question, of a source that has
    * them apart.
    */
  def expectNames(ids: Vector[EntityId]): Unit =
    val lacking = ids.filterNot(id => answers.contains(id) || apart.contains(id))
    if lacking.nonEmpty then
      source
        .summaries(lacking, languages, Vector(site))
        .foreach((id, summary) => keep(id, Told(summary, languages.toSet, Set(site))): Unit)

  /** What `id` was merged into, if it was. */
  def mergedInto(id: EntityId): Option[EntityId] =
    told(id).fold(leadsTo(id))(_.mergedInto)

  private def leadsTo(id: EntityId): Option[EntityId] = answer(id) match
    case EntityAnswer.Redirect(to) => Some(to)
    case _                         => None

  /** Whether `id`, which is read whole if not, was merged. */
  def isMerged(id: EntityId): Boolean = leadsTo(id).isDefined

  /** Whether `id`, which is read whole, was merged into an entity that was merged itself. */
  def isMergedTwice(id: EntityId): Boolean = leadsTo(id).exists(leadsTo(_).isDefined)

  /** Whether there is an entity `id`, or one that it was merged into. */
  def exists(id: EntityId): Boolean = told(id).fold(found(id).isDefined)(_.isThere)

  /** Asks for `id` whole, and for what it was merged into, before anything else is asked of them,
    * since it will be read whole.
    */
  def expectWhole(id: EntityId): Unit = found(id): Unit

  /** The JSON of `id`, or of what it was merged into; of one merged twice there is none. */
  private def found(id: EntityId): Option[String] = itself(leadsTo(id).getOrElse(id))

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
  private def summary(id: EntityId, count: Long => Unit): Option[Summary] =
    summaries.getOrElseUpdate(
      id,
      itself(id).map: json =>
        count(json.length.toLong)
        EntityJson.summary(json).getOrElse(unknown(id.value))
    )

  /** The page of `id` itself on the wiki `site`. */
  def pageOf(id: EntityId, site: String, count: Long => Unit): Option[String] =
    told(id, sites = Vector(site))
      .fold(summary(id, count))(Some(_).filter(_.mergedInto.isEmpty))
      .flatMap(_.pages.get(site))

  /** The names of `id` in `languages`, and maybe in others: from where the source has them apart,
    * else from the whole entity.
    */
  def names(id: EntityId, languages: Vector[String], count: Long => Unit): Summary =
    told(id, languages).getOrElse:
      val into = leadsTo(id)
      summary(into.getOrElse(id), count).getOrElse(Summary.Missing).copy(mergedInto = into)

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

  /** What a source told of an entity apart from the whole, asked for the names in `languages` and
    * the pages on `sites`.
    */
  private final case class Told(summary: Summary, languages: Set[String], sites: Set[String]):

    def and(more: Told): Told = Told(
      more.summary.copy(
        labels = summary.labels ++ more.summary.labels,
        descriptions = summary.descriptions ++ more.summary.descriptions,
        pages = summary.pages ++ more.summary.pages
      ),
      languages ++ more.languages,
      sites ++ more.sites
    )

    /** The same of what the entity was merged into. */
    def ofItself: Told = copy(summary = summary.copy(mergedInto = None))

  private object Told:
    val Nothing: Told = Told(Summary.Missing, Set.empty, Set.empty)
