package ua.org.wikimedia.mediawiki4s.replicas

import java.time.{DateTimeException, Instant}
import java.util.NoSuchElementException

import ua.org.wikimedia.mediawiki4s.dumps.RowView

/** A lookup's row, valid as long as `row` is. A value that does not read, `NULL` included, fails as
  * [[ReplicaError.Unreadable]], which names `about`, what was asked, and the value's column.
  *
  * @param columns
  *   the names of the row's columns, in their order
  */
private[replicas] final class LookupRow(row: RowView, about: String, columns: Vector[String])
    extends RowView:

  def size: Int = row.size

  def isNull(index: Int): Boolean = row.isNull(index)

  def long(index: Int): Long = reading(index)(row.long(index))

  def text(index: Int): String = reading(index)(row.text(index))

  def bytes(index: Int): Array[Byte] = reading(index)(row.bytes(index))

  def holds(index: Int, value: Array[Byte]): Boolean = reading(index)(row.holds(index, value))

  /** A number that says yes unless it is 0. */
  def flag(index: Int): Boolean = long(index) != 0

  /** A time of 14 digits. */
  def time(index: Int): Instant = reading(index)(Times.read(row.text(index)))

  /** What `read` makes of the column's text; a text that it gives `None` for does not read. */
  def parsed[A](index: Int)(read: String => Option[A]): A =
    reading(index)(read(row.text(index)).getOrElse(throw NoSuchElementException()))

  /** What `read` gives of the column, `None` for a `NULL`. */
  def optional[A](index: Int)(read: (LookupRow, Int) => A): Option[A] =
    Option.when(!isNull(index))(read(this, index))

  /** The exceptions are dropped, since a message may hold the value. */
  private def reading[A](index: Int)(value: => A): A =
    try value
    catch
      case _: NumberFormatException | _: NoSuchElementException | _: DateTimeException =>
        throw ReplicaError.Unreadable(about, columns(index))
