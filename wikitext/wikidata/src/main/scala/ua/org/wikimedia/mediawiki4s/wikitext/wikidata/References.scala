package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.id.EntityId

/** Looks for an entity that another leads to by one property, step by step
  * (`EntityRetrievingClosestReferencedEntityIdLookup.php`).
  */
private[wikidata] object References:

  enum Found:
    case Entity(id: EntityId)
    case Nothing

    /** It is too far, or on the way are too many. */
    case GivenUp

  /** The first entity is a step too. */
  private val MostSteps = 5
  private val MostVisits = 50

  /** @param next
    *   the entities that one leads to, `None` when the page may read no more
    */
  def find(from: EntityId, targets: Set[EntityId])(
      next: EntityId => Option[Vector[EntityId]]
  ): Found =

    @tailrec def step(level: Vector[EntityId], visited: Set[EntityId], left: Int): Found =
      if level.isEmpty then Found.Nothing
      else if left == 0 then Found.GivenUp
      else
        walk(level, visited, Vector.empty) match
          case Left(found)          => found
          case Right((after, seen)) =>
            step(after.distinct.filterNot(seen), seen, left - 1)

    @tailrec def walk(
        level: Vector[EntityId],
        visited: Set[EntityId],
        after: Vector[EntityId]
    ): Either[Found, (Vector[EntityId], Set[EntityId])] =
      level match
        case id +: rest =>
          if visited.size == MostVisits then Left(Found.GivenUp)
          else
            next(id) match
              case None        => Left(Found.GivenUp)
              case Some(named) =>
                named.find(targets) match
                  case Some(found) => Left(Found.Entity(found))
                  case None        => walk(rest, visited + id, after ++ named)
        case _ => Right(after -> visited)

    if targets.isEmpty then Found.Nothing else step(Vector(from), Set.empty, MostSteps)
