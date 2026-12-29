package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.annotation.unused
import scala.util.Try

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What an [[EntitySource]] knows about an item or a property. */
enum EntityAnswer:

  /** The entity as `wbgetentities` writes it in JSON with `formatversion=2`, with its own `id`: the
    * entity alone, not the whole answer. A text that is no entity is the same as one that the
    * source does not know about.
    */
  case Found(json: String)

  /** The entity was merged into `to`. */
  case Redirect(to: EntityId)

  /** There is no such entity. */
  case Missing

/** What pages ask of far more entities than they read whole.
  *
  * @param labels
  *   by the codes of their languages, as `descriptions` are
  * @param pages
  *   by what Wikidata calls their wikis, `ukwiki`
  * @param mergedInto
  *   the entity whose all this is, when the one asked for was merged into another
  * @param isThere
  *   whether there is such an entity, or one that it was merged into. An entity merged into one
  *   that was merged itself is not there.
  */
final case class Summary(
    labels: Map[String, String],
    descriptions: Map[String, String],
    pages: Map[String, String],
    mergedInto: Option[EntityId],
    isThere: Boolean
)

object Summary:

  /** That of an entity which is not there. */
  val Missing: Summary = Summary(Map.empty, Map.empty, Map.empty, None, isThere = false)

/** Where the items and properties of Wikidata come from that a page needs: a dump, a database, the
  * wiki or a map. What an implementation throws ends the expansion and passes to its caller. It is
  * asked by the thread that expands, so it must be safe for as many threads as use it. In each
  * answer what the source does not know about is left out, which is not the same as what is not
  * there.
  */
trait EntitySource:

  /** The item of each page of this wiki, `None` for a page without one. */
  def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]]

  /** The entities `ids`, whole. */
  def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer]

  /** The labels and descriptions of `ids` in `languages` and their pages on the wikis `sites`, and
    * maybe others, of a source that has them apart from the whole entities, which is worth having:
    * a page asks for the names of far more entities than it reads. Those of a merged entity are of
    * the one that it leads to; [[Summary.Missing]] is for one that is not there. An entity that is
    * left out, as all are unless the source says otherwise, is read whole from [[entities]].
    */
  def summaries(
      @unused ids: Vector[EntityId],
      @unused languages: Vector[String],
      @unused sites: Vector[String]
  ): Map[EntityId, Summary] = Map.empty

  /** The item that each of `titles`, pages of the wiki `site` (`enwiki`), has; `None` for a page
    * without one. The source knows about none unless it says otherwise.
    */
  def itemsWith(
      @unused site: String,
      @unused titles: Vector[String]
  ): Map[String, Option[EntityId]] = Map.empty

  /** The property that has each of `labels` in `language`, `None` when none has. The source knows
    * about none unless it says otherwise.
    */
  def properties(
      @unused labels: Vector[String],
      @unused language: String
  ): Map[String, Option[EntityId]] = Map.empty

object EntitySource:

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
