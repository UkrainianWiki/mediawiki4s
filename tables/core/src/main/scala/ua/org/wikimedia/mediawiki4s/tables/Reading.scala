package ua.org.wikimedia.mediawiki4s.tables

import scala.util.Try

/** A value read from a column found by its header.
  *
  * @param header
  *   the column's header
  * @param columnRequired
  *   whether the header must have the column; a file without it is refused before any row is read
  * @param read
  *   the value of a cell (an empty cell is `""`), or why the cell is not one
  * @param absent
  *   the value when the header has no such column; `None` for a field whose column must be there
  */
final case class Field[A](
    header: String,
    columnRequired: Boolean,
    read: String => Either[String, A],
    absent: Option[A]
):

  /** The same field, its column required in the header, its value still as read. */
  def requireColumn: Field[A] = copy(columnRequired = true)

/** The fields of the common types. A required field's column must be in the header and its cell
  * must not be empty; an optional field reads an empty cell, or a missing column, as `None`.
  */
object Field:

  /** A text that must be there. */
  def text(header: String): Field[String] = required(header)(Right(_))

  /** A text, `None` when empty. */
  def optionalText(header: String): Field[Option[String]] = optional(header)(Right(_))

  /** A whole number that must be there. */
  def long(header: String): Field[Long] = required(header)(whole(header, _.toLongOption))

  /** A whole number, `None` when empty. */
  def optionalLong(header: String): Field[Option[Long]] =
    optional(header)(whole(header, _.toLongOption))

  /** A whole number that must be there. */
  def int(header: String): Field[Int] = required(header)(whole(header, _.toIntOption))

  /** A whole number, `None` when empty. */
  def optionalInt(header: String): Field[Option[Int]] =
    optional(header)(whole(header, _.toIntOption))

  /** A decimal number that must be there. */
  def decimal(header: String): Field[BigDecimal] = required(header)(number(header))

  /** A decimal number, `None` when empty. */
  def optionalDecimal(header: String): Field[Option[BigDecimal]] =
    optional(header)(number(header))

  private def required[A](header: String)(parse: String => Either[String, A]): Field[A] =
    Field(header, true, cell => if cell.isEmpty then Left(s"no $header") else parse(cell), None)

  private def optional[A](header: String)(parse: String => Either[String, A]): Field[Option[A]] =
    Field(
      header,
      false,
      cell => if cell.isEmpty then Right(None) else parse(cell).map(Some(_)),
      Some(None)
    )

  private def whole[A](header: String, parse: String => Option[A])(cell: String) =
    parse(cell).toRight(s"$header $cell is not a whole number")

  private def number(header: String)(cell: String): Either[String, BigDecimal] =
    Try(BigDecimal(cell)).toOption.toRight(s"$header $cell is not a number")

/** Why a table could not be read: the file, the line when a cell is at fault, and the column. */
final case class ReadError(
    file: String,
    line: Option[Long],
    column: Option[String],
    message: String
):

  /** `{file}: {message}`, or `{file}:{line}: {message}` for a cell. */
  def text: String = line.fold(s"$file: $message")(number => s"$file:${number.toString}: $message")

/** One row of a file, its cells by header (a cell a short row lacks is `""`; of two columns with
  * one header, the first).
  */
final case class Record(file: String, line: Long, cells: Map[String, String]):

  /** The field's value in this row. */
  def apply[A](field: Field[A]): Either[ReadError, A] =
    def error(message: String) = ReadError(file, Some(line), Some(field.header), message)
    cells.get(field.header) match
      case Some(cell) => field.read(cell).left.map(error)
      case None       => field.absent.toRight(error(s"no ${field.header} column"))

  /** `{file}:{line}`, for a message about the row. */
  def where: String = s"$file:${line.toString}"

object Record:

  /** The row of `cells` under `header`. */
  private[tables] def of(
      file: String,
      line: Long,
      header: Vector[String],
      cells: Vector[String]
  ): Record =
    Record(file, line, header.zip(cells.padTo(header.size, "")).reverse.toMap)

/** How a file is read.
  *
  * @param comment
  *   the character that starts a line to skip
  * @param skipBlank
  *   whether blank lines are skipped
  */
final case class ReadOptions(comment: Option[Char], skipBlank: Boolean)

object ReadOptions:

  /** Blank lines skipped, no comments. */
  val Default: ReadOptions = ReadOptions(None, true)

/** The header's check, the same for every reader. */
private[tables] object Headers:

  /** What starts a file written with a byte-order mark. */
  val ByteOrderMark: String = "\uFEFF"

  /** The first name the header gives two columns (an empty name may repeat), else the first field,
    * in order, whose required column the header lacks.
    */
  def check(header: Vector[String], fields: Seq[Field[?]], file: String): Either[ReadError, Unit] =
    val named = header.filter(_.nonEmpty)
    val twice = named
      .diff(named.distinct)
      .headOption
      .map(name => ReadError(file, None, Some(name), s"the header has two $name columns"))
    def missing = fields
      .find(field => field.columnRequired && !header.contains(field.header))
      .map(field =>
        ReadError(file, None, Some(field.header), s"the header has no ${field.header} column")
      )
    twice.orElse(missing).toLeft(())
