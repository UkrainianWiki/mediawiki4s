package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.id.EntityId

<<<<<<< HEAD
import ValueText.Form

=======
>>>>>>> origin/main
/** Writes what an entity has for a property (`StatementTransclusionInteractor.php`). */
private[wikidata] final class StatementText(reads: EntityReads, values: ValueText):

  /** The values of the best statements of `id` about the property called `name`, or of those with
    * one of `ranks`, as a list; `None` when there is no such property but there is the entity.
    * `beyond` is for an entity more than the page may read.
    */
<<<<<<< HEAD
  def written(id: EntityId, name: String, ranks: Option[Set[Long]], form: Form)(
=======
  def plain(id: EntityId, name: String, ranks: Option[Set[Long]])(
>>>>>>> origin/main
      beyond: => Nothing
  ): Option[String] =
    val entity = reads.opened(id)(beyond)
    val property = reads.property(name)
    property.foreach(property => reads.uses(id, s"C.${property.value}"))
    entity match
      case None         => Some("")
      case Some(entity) =>
        property.map: property =>
          val snaks = EntityTables.mainSnaks(entity, property.value, ranks).flatMap(Snak.of)
<<<<<<< HEAD
          values.list(snaks.map(values.written(_, form)), form)
=======
          values.list(snaks.map(values.plain))
>>>>>>> origin/main
