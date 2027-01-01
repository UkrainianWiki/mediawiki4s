package ua.org.wikimedia.mediawiki4s.replicas

import java.time.Instant

/** A field that the replica and the wiki's API both tell: `same` takes the replica's item and then
  * the API's.
  */
final case class Field[A](name: String, same: (A, A) => Boolean)

object Field:

  /** A field whose value has to be equal. */
  def equal[A, B](name: String)(value: A => B): Field[A] =
    Field(name, (replica, api) => value(replica) == value(api))

/** What the replica and the API gave of the same question, each item by the number of its id. */
final case class Sides[A](replica: Map[Long, A], api: Map[Long, A]):

  /** The ids of both sides. */
  def ids: Set[Long] = replica.keySet ++ api.keySet

  /** Both sides' items with these ids. */
  def items(ids: Set[Long]): Vector[A] = (replica.toVector ++ api.toVector).collect {
    case (id, item) if ids(id) => item
  }

  /** Without the items of `left`. */
  def without(left: Set[Long]): Sides[A] = Sides(replica -- left, api -- left)

  /** Without the items that either side says were made at `time` or later. */
  def before(time: Instant)(made: A => Option[Instant]): Sides[A] =
    def late(side: Map[Long, A]) =
      side.filter((_, item) => made(item).exists(!_.isBefore(time))).keySet
    without(late(replica) ++ late(api))

/** An item that the two sides do not tell alike: its id and what is wrong, never a value. */
final case class Difference(id: Long, what: Difference.What)

object Difference:
  enum What:
    case OnlyReplica
    case OnlyApi
    case Fields(names: Vector[String])

/** The differences that a second reading still had, and how many of the first reading's it no
  * longer had an item for, on either side.
  */
final case class Lasting(differences: Vector[Difference], gone: Int)

/** The comparison of a lookup's answer with the API's. */
object Differences:

  /** How many differences a message names. */
  private val Shown = 10

  def of[A](sides: Sides[A], fields: Vector[Field[A]]): Vector[Difference] =
    sides.ids.toVector.sorted.flatMap { id =>
      val what = (sides.replica.get(id), sides.api.get(id)) match
        case (Some(replica), Some(api)) =>
          val names = fields.filterNot(_.same(replica, api)).map(_.name)
          Option.when(names.nonEmpty)(Difference.What.Fields(names))
        case (Some(_), None) => Some(Difference.What.OnlyReplica)
        case (None, _)       => Some(Difference.What.OnlyApi)
      what.map(Difference(id, _))
    }

  /** The differences of `first` that are still there when `again` has read the items with these ids
    * once more from both sides. A change of the wiki between the two answers of one reading is gone
    * from the second. An item that neither side of the second has is not compared, but counted.
    */
  def lasting[A](first: Sides[A], fields: Vector[Field[A]])(
      again: Set[Long] => Sides[A]
  ): Lasting =
    val differing = of(first, fields).map(_.id).toSet
    if differing.isEmpty then Lasting(Vector.empty, 0)
    else
      val second = again(differing)
      Lasting(
        of(second, fields).filter(difference => differing(difference.id)),
        (differing -- second.ids).size
      )

  /** The number of `differences` and the first of them, by ids and names of fields. */
  def told(differences: Vector[Difference]): String =
    val listed = differences.take(Shown).map { difference =>
      difference.what match
        case Difference.What.OnlyReplica   => s"${difference.id} only in the replica"
        case Difference.What.OnlyApi       => s"${difference.id} only in the API"
        case Difference.What.Fields(names) => s"${difference.id} ${names.mkString(", ")}"
    }
    val more = Option.when(differences.size > Shown)(s"and ${differences.size - Shown} more")
    val noun = if differences.size == 1 then "difference" else "differences"
    s"${differences.size} $noun: ${(listed ++ more).mkString("; ")}"
