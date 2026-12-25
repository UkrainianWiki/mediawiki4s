package ua.org.wikimedia.mediawiki4s.replicas

import java.nio.charset.StandardCharsets.UTF_8
import java.sql.{ResultSet, SQLDataException, Types}
import java.util.Objects.checkIndex
import java.util.{Arrays, NoSuchElementException}

import ua.org.wikimedia.mediawiki4s.dumps.RowView

/** The row that `rs` is on, by position from 0; valid until `rs` moves. */
private[replicas] final class ResultRow(rs: ResultSet) extends RowView:

  private lazy val meta = rs.getMetaData

  def size: Int = meta.getColumnCount

  def isNull(index: Int): Boolean = Option(rs.getObject(place(index))).isEmpty

  def long(index: Int): Long =
    val column = place(index)
    meta.getColumnType(column) match
      case Types.TINYINT | Types.SMALLINT | Types.INTEGER | Types.BIGINT | Types.BIT |
          Types.BOOLEAN =>
        number(column)
      case _ =>
        Option(rs.getString(column)).flatMap(_.toLongOption).getOrElse(throw notLong(index))

  def text(index: Int): String = String(bytes(index), UTF_8)

  def bytes(index: Int): Array[Byte] =
    val column = place(index)
    val value = meta.getColumnType(column) match
      case Types.BINARY | Types.VARBINARY | Types.LONGVARBINARY | Types.BLOB =>
        Option(rs.getBytes(column))
      case _ => Option(rs.getString(column)).map(_.getBytes(UTF_8))
    value.getOrElse(throw NoSuchElementException(s"the column $index is NULL"))

  def holds(index: Int, value: Array[Byte]): Boolean = Arrays.equals(bytes(index), value)

  /** The column of `index` as JDBC counts it, from 1. */
  private def place(index: Int): Int = checkIndex(index, size) + 1

  /** A numeric column's value. The driver's message for one that no `Long` holds has the value in
    * it, so that exception is dropped.
    */
  private def number(column: Int): Long =
    val value =
      try rs.getLong(column)
      catch case _: SQLDataException => throw notLong(column - 1)
    if rs.wasNull() then throw notLong(column - 1)
    value

  private def notLong(index: Int): NumberFormatException =
    NumberFormatException(s"the column $index does not hold a long")
