package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Entities that a program has as texts in JSON. */
object EntityTexts:

  /** All the entities that there are: any other is missing. Each is as `wbgetentities` writes it, a
    * merged one `{"id":"Q5","redirect":"Q2"}`; a text that is no entity is an
    * `IllegalArgumentException`. `site` is what Wikidata calls this wiki, `ukwiki`.
    */
  def of(entities: Vector[String], site: String): EntitySource = OfAll(entities, site)

  private final class OfAll(texts: Vector[String], own: String) extends EntitySource:

    private val answers: Map[EntityId, EntityAnswer] =
      texts.map(text => EntityJson.answer(text).getOrElse(refuse())).toMap

    private val links: Map[(String, String), EntityId] =
      (for
        case (id, EntityAnswer.Found(json)) <- answers.iterator
        link <- EntityJson.links(json)
      yield link -> id).toMap

    private val names: Map[(String, String), EntityId] =
      (for
        case (id, EntityAnswer.Found(json)) <- answers.iterator if id.isProperty
        name <- EntityJson.labels(json)
      yield name -> id).toMap

    private def refuse(): Nothing = throw IllegalArgumentException("a text that is no entity")

    def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
      titles.map(title => title -> links.get(own -> title.value)).toMap

    def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
      ids.map(id => id -> answers.getOrElse(id, EntityAnswer.Missing)).toMap

    override def itemsWith(site: String, titles: Vector[String]): Map[String, Option[EntityId]] =
      titles.map(title => title -> links.get(site -> title)).toMap

    override def properties(
        labels: Vector[String],
        language: String
    ): Map[String, Option[EntityId]] =
      labels.map(label => label -> names.get(language -> label)).toMap

/** Reads the JSON of an entity, in which PHP writes an empty object as `[]`. */
private[wikitext] object EntityJson:

  def answer(text: String): Option[(EntityId, EntityAnswer)] =
    for
      entity <- objectOf(text)
      id <- entity.get("id").flatMap(_.strOpt).flatMap(EntityId.parse)
      answer <- entity.get("redirect") match
        case Some(to) => to.strOpt.flatMap(EntityId.parse).map(EntityAnswer.Redirect(_))
        case None     => Some(EntityAnswer.Found(text))
    yield id -> answer

  /** The names of an entity in every language, and its pages. */
  def summary(json: String): Option[Summary] =
    for
      entity <- objectOf(json)
      _ <- entity.get("id").flatMap(_.strOpt).flatMap(EntityId.parse)
    yield summaryOf(entity)

  def summaryOf(entity: collection.Map[String, ujson.Value]): Summary = Summary(
    texts(entity, "labels", "value"),
    texts(entity, "descriptions", "value"),
    texts(entity, "sitelinks", "title"),
    None,
    isThere = true
  )

  /** The pages of an item with their wikis. */
  def links(json: String): Vector[(String, String)] = pairs(json, "sitelinks", "title")

  /** The labels with the codes of their languages. */
  def labels(json: String): Vector[(String, String)] = pairs(json, "labels", "value")

  private def pairs(json: String, field: String, name: String): Vector[(String, String)] =
    texts(objectOf(json).getOrElse(Map.empty), field, name).toVector

  /** What `name` is in each part of `field`. */
  private def texts(
      entity: collection.Map[String, ujson.Value],
      field: String,
      name: String
  ): Map[String, String] =
    entity
      .get(field)
      .flatMap(_.objOpt)
      .fold(Map.empty)(_.flatMap((key, value) => fieldOf(value, name).map(key -> _)).toMap)

  private def fieldOf(value: ujson.Value, name: String): Option[String] =
    value.objOpt.flatMap(_.get(name)).flatMap(_.strOpt)

  private def objectOf(text: String): Option[collection.Map[String, ujson.Value]] =
    Try(ujson.read(text)).toOption.flatMap(_.objOpt)
