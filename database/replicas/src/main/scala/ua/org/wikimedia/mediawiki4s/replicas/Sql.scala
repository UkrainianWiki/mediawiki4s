package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.title.TitleText

/** A query or a part of one: its text, with `?` at each place of a value, and the values in the
  * order of their places. The text is written by the module and its names are the module's own; a
  * value is only ever bound.
  */
private[replicas] final case class Sql(text: String, values: Vector[Sql.Value]):

  def ++(other: Sql): Sql = Sql(text + other.text, values ++ other.values)

  /** Shows neither the text nor a value. */
  override def toString: String = s"Sql(${values.size} values)"

private[replicas] object Sql:

  /** What can be bound to a place. */
  type Value = String | Long

  private val Place = "?"
  private val Separator = ", "
  private val Column = "[A-Za-z0-9_]+".r

  /** A column's name, maybe after its table's alias and a point. */
  private val Aliased = s"($Column\\.)?$Column".r

  /** A text without values. */
  def apply(text: String): Sql = Sql(text, Vector.empty)

  /** The place of one value. */
  def value(value: Value): Sql = Sql(Place, Vector(value))

  /** The places of a list's values, as `IN (…)` takes them.
    *
    * @throws IllegalArgumentException
    *   for an empty list, which SQL has no form for
    */
  def list(values: Seq[Value]): Sql =
    require(values.nonEmpty, "a list of values in a query cannot be empty")
    Sql(Vector.fill(values.size)(Place).mkString(Separator), values.toVector)

  /** The condition that `column`, a name of the module's own, has one of `values`. The name may
    * have its table's alias before it.
    *
    * @throws IllegalArgumentException
    *   for an empty list, as [[list]], and for a name that is not a column's
    */
  def in(column: String, values: Seq[Value]): Sql =
    require(Aliased.matches(column), "a condition needs a column's name, maybe with an alias")
    Sql(s"$column IN (") ++ list(values) ++ Sql(")")

  /** `text` as the tables hold a title, with `_` for each space. */
  def title(text: TitleText): String = text.value.replace(' ', '_')

  /** `sql` when `on`, else nothing. */
  def when(on: Boolean)(sql: => Sql): Sql = if on then sql else Sql("")

  /** `text` as a `LIKE` pattern that matches it alone. */
  def like(text: String): String =
    text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

  /** The names of columns, each in backticks.
    *
    * @throws IllegalArgumentException
    *   for no name, and for one that is not a column's
    */
  def columns(names: Vector[String]): Sql =
    require(names.nonEmpty, "a query needs a column")
    require(names.forall(Column.matches), "a column's name takes letters, digits and _")
    Sql(names.map(name => s"`$name`").mkString(Separator))
