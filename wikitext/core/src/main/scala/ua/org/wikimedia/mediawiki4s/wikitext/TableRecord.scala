package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.AbstractMap

/** A row of a [[Table]] as [[Table.records]] gives it: its cells by the words of the headers above
  * them. The methods of [[Fields]] read it into a named tuple or a class; what is made of it as of
  * any `Map`, such as `updated`, is a `Map` without them.
  */
final class TableRecord private[wikitext] (
    cells: Map[String, TableCell],
    headings: Set[String]
) extends AbstractMap[String, TableCell],
      Fields:

  def get(name: String): Option[TableCell] = cells.get(name)

  def iterator: Iterator[(String, TableCell)] = cells.iterator

  def removed(name: String): Map[String, TableCell] = cells.removed(name)

  def updated[V >: TableCell](name: String, value: V): Map[String, V] = cells.updated(name, value)

  override def knownSize: Int = cells.knownSize

  private[wikitext] def field(name: String): Option[FieldValue] =
    cells.get(name).flatMap(FieldValue.present)

  private[wikitext] def has(name: String): Boolean = headings(name)

  private[wikitext] def lacking: String = "no such column"

  private[wikitext] def fieldNames: Iterable[String] = cells.keys
