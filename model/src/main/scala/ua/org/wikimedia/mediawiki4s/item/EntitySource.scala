package ua.org.wikimedia.mediawiki4s.item

import scala.annotation.unused

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What an [[EntitySource]] knows about an item or a property of Wikidata. */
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

  /** This source and, for what it does not know about, `other`: a small store before a whole dump.
    * What this one answers stands, also that something is not there. `other` is asked once a
    * question, and not at all when nothing is left.
    */
  def orElse(other: EntitySource): EntitySource = OneBeforeAnother(this, other)

private final class OneBeforeAnother(first: EntitySource, second: EntitySource)
    extends EntitySource:

  def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] =
    both(titles)(_.itemsOf(_))

  def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] = both(ids)(_.entities(_))

  override def summaries(
      ids: Vector[EntityId],
      languages: Vector[String],
      sites: Vector[String]
  ): Map[EntityId, Summary] = both(ids)(_.summaries(_, languages, sites))

  override def itemsWith(site: String, titles: Vector[String]): Map[String, Option[EntityId]] =
    both(titles)(_.itemsWith(site, _))

  override def properties(
      labels: Vector[String],
      language: String
  ): Map[String, Option[EntityId]] = both(labels)(_.properties(_, language))

  private def both[A, B](asked: Vector[A])(
      question: (EntitySource, Vector[A]) => Map[A, B]
  ): Map[A, B] =
    val known = question(first, asked)
    val left = asked.filterNot(known.contains)
    if left.isEmpty then known else question(second, left) ++ known
