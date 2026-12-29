package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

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

  private val answers = mutable.Map.empty[EntityId, EntityAnswer]
  private val read = mutable.Map.empty[EntityId, Option[Php]]
  private val opened = mutable.Set.empty[EntityId]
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

  /** Whether there is an entity `id`, or one that it was merged into. */
  def exists(id: EntityId): Boolean = found(id).isDefined

  /** The JSON of `id`, or of what it was merged into; of one merged twice there is none. */
  private def found(id: EntityId): Option[String] =
    answer(mergedInto(id).getOrElse(id)) match
      case EntityAnswer.Found(json) => Some(json)
      case _                        => None

  /** How many entities were opened. */
  def count: Int = opened.size

  /** Counts `id` among those read whole, unless it is one too many. */
  def mayOpen(id: EntityId): Boolean =
    opened(id) || (opened.size < most && opened.add(id))

  /** The entity `id` as it is, read by `parse` when it is first asked for. */
  def whole(id: EntityId, parse: String => Option[Php]): Option[Php] =
    read.getOrElseUpdate(id, found(id).flatMap(parse))

  /** The labels and descriptions of `id` in `languages`, and maybe in others. */
  def terms(id: EntityId, languages: Vector[String]): Terms =
    val lacking = languages.filterNot(code => asked(id -> code))
    if lacking.nonEmpty then
      val more = source.terms(Vector(id), lacking).getOrElse(id, unknown(id.value))
      asked ++= lacking.map(id -> _)
      val before = known.getOrElse(id, Terms.Empty)
      known(id) = Terms(
        before.labels ++ more.labels,
        before.descriptions ++ more.descriptions,
        more.mergedInto
      )
    known.getOrElse(id, Terms.Empty)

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
