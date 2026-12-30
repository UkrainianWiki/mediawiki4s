package ua.org.wikimedia.mediawiki4s.wikitext

/** What the wiki calls the fields of a type: from a field's name to that of a parameter or of a
  * table's column. A field that is not in it is called as in the type. Names are compared as they
  * are written, capitals too.
  *
  * A field told twice, and one that the type does not have, are refused with an
  * `IllegalArgumentException` when the names are used, not when they are made: so the settings of
  * one wiki do not stop a program that reads another. Two fields may have one name; both read it.
  */
final class FieldNames private (private[wikitext] val pairs: Vector[(String, String)]):

  /** The names by field. */
  private[wikitext] lazy val byField: Map[String, String] =
    val named = pairs.toMap
    val repeated = pairs.map((field, _) => field).diff(named.keys.toVector)
    require(repeated.isEmpty, s"more than one name is given for the field: ${told(repeated)}")
    named

  /** The names by field, of a type with these `fields`. */
  private[wikitext] def checked(fields: Vector[String]): Map[String, String] =
    val others = byField.keys.filterNot(fields.contains)
    require(others.isEmpty, s"a name is given for what is no field: ${told(others)}")
    byField

  private def told(fields: Iterable[String]): String =
    fields.toVector.distinct.sorted.mkString(", ")

object FieldNames:

  /** Each field by its own name. */
  val Same: FieldNames = FieldNames()

  /** `FieldNames("id" -> "ID", "photo" -> "фото")`: the field first. */
  def apply(names: (String, String)*): FieldNames = new FieldNames(names.toVector)

  /** As a settings file has them, by field. */
  def of(names: Map[String, String]): FieldNames = new FieldNames(names.toVector)
