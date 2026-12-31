package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

/** What the wiki calls the fields of a type: from a field's name to that of a parameter or of a
  * table's column. For `as` and `to` a field that is not in it is called as in the type, while
  * `over` leaves it alone and reads only what is in it. Names are compared as they are written,
  * capitals too.
  *
  * A field told twice, and one that the type does not have, are refused with an
  * `IllegalArgumentException` when the names are used, not when they are made: so the settings of
  * one wiki do not stop a program that reads another. Two fields may have one name; both read it.
  */
final class FieldNames private (private[wikitext] val pairs: Vector[(String, String)]):

  /** The wiki's names that none of `rows` has, not even empty: mistyped ones, or parameters that
    * these pages never use. A field with such a name is empty in every row, and with an `Option` or
    * `over` nothing else tells it. A column is had by every row of its table, also by one that ends
    * before it. Of no rows it gives all names. The rows are gone through once, only until every
    * name is found.
    */
  def unseen(rows: Iterable[Fields]): Set[String] =
    val each = rows.iterator
    @tailrec def without(left: Set[String]): Set[String] =
      if left.isEmpty || !each.hasNext then left
      else
        val row = each.next()
        without(left.filterNot(row.has))
    without(byField.values.toSet)

  /** The names by field. */
  private[wikitext] lazy val byField: Map[String, String] =
    val named = pairs.toMap
    val repeated = pairs.map((field, _) => field).diff(named.keys.toVector)
    require(repeated.isEmpty, s"more than one name is given for the field: ${told(repeated)}")
    named

  /** The name told for each of `fields`, which are all that the type has. */
  private[wikitext] def checked(fields: Vector[String]): Vector[Option[String]] =
    val called = fields.map(byField.get)
    if called.count(_.isDefined) != byField.size then
      val others = byField.keys.filterNot(fields.contains)
      throw IllegalArgumentException(s"a name is given for what is no field: ${told(others)}")
    called

  private def told(fields: Iterable[String]): String =
    fields.toVector.distinct.sorted.mkString(", ")

object FieldNames:

  /** Each field by its own name, for `as` and `to`; `over` has nothing to read by it. */
  val Same: FieldNames = FieldNames()

  /** `FieldNames("id" -> "ID", "photo" -> "фото")`: the field first. */
  def apply(names: (String, String)*): FieldNames = new FieldNames(names.toVector)

  /** As a settings file has them, by field. */
  def of(names: Map[String, String]): FieldNames = new FieldNames(names.toVector)
