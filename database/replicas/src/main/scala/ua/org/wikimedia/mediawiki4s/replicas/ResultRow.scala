package ua.org.wikimedia.mediawiki4s.replicas

import java.nio.charset.StandardCharsets.UTF_8
import java.sql.{ResultSet, SQLDataException, SQLException, Types}
import java.util.Objects.checkIndex
import java.util.{Arrays, NoSuchElementException}

import ua.org.wikimedia.mediawiki4s.dumps.RowView

/** The row that `rs` is on, by position from 0; valid until `rs` moves. `failed` gives what is
  * thrown for a failure of the driver.
  */
private[replicas] final class ResultRow(rs: ResultSet, failed: SQLException => Throwable)
    extends RowView:

  private lazy val meta = rs.getMetaData

  def size: Int = reading(meta.getColumnCount)

  def isNull(index: Int): Boolean =
    val column = place(index)
    reading(Option(rs.getObject(column)).isEmpty)

  def long(index: Int): Long =
    val column = place(index)
    reading(meta.getColumnType(column)) match
      case Types.TINYINT | Types.SMALLINT | Types.INTEGER | Types.BIGINT | Types.BIT |
          Types.BOOLEAN =>
        number(column)
      case _ =>
        reading(Option(rs.getString(column)))
          .flatMap(_.toLongOption)
          .getOrElse(throw notLong(index))

  def text(index: Int): String = String(bytes(index), UTF_8)

  def bytes(index: Int): Array[Byte] =
    val column = place(index)
    val value = reading:
      meta.getColumnType(column) match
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
      reading:
        try rs.getLong(column)
        catch case _: SQLDataException => throw notLong(column - 1)
    if reading(rs.wasNull()) then throw notLong(column - 1)
    value

  private def reading[A](value: => A): A =
    try value
    catch case e: SQLException => throw failed(e)

  private def notLong(index: Int): NumberFormatException =
    NumberFormatException(s"the column $index does not hold a long")
