package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.tables.{Field, ReadError, ReadOptions, Record, Tsv}

/** What a file holds, or every problem of it, in line order. */
type Checked[A] = Either[Vector[ReadError], A]

/** What reading the bot's files shares: TSV files that staff edit, the columns found by their
  * header, lines that start with `#` and blank lines skipped, cells trimmed.
  */
private[metrics] object InputFile:

  val Yes: String = "yes"
  val No: String = "no"

  /** The file that a problem is told of, in its message. */
  val TheFile: String = "the file"

  private val Comment = '#'
  private val Tab = "\t"
  private val ByteOrderMark = "\uFEFF"
  private val Options = ReadOptions(Some(Comment), true)

  /** The lines of a file, or why there are none: `unread` when it cannot be read, and for one in
    * another encoding, which `what` names, that and how to mend it.
    */
  private def lines(file: Path, what: String, unread: String): Either[String, Vector[String]] =
    val read =
      try Right(Files.readAllBytes(file))
      catch case _: IOException => Left(unread)
    read.flatMap(lines(_, what))

  /** The lines of a file's `bytes`, or that they are in another encoding. */
  private def lines(bytes: Array[Byte], what: String): Either[String, Vector[String]] =
    try
      // Unlike a String of the bytes, a decoder fails for one that is no UTF-8.
      val text = UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString
      Right(text.lines.iterator.asScala.toVector)
    catch
      case _: CharacterCodingException =>
        Left(s"$what is not UTF-8 text: save it as UTF-8, for example in a text editor")

  /** The accounts of a list, one a line, as [[AccountName.normal]] writes them; lines that start
    * with `#` and blank ones name none. Or why there are none: `unread` when the file, which `what`
    * names, cannot be read.
    */
  def names(file: Path, what: String, unread: String): Either[String, Vector[String]] =
    lines(file, what, unread).map(
      _.map(unmarked)
        .filterNot(isComment)
        .flatMap(AccountName.normal)
    )

  /** The rows of `file`, whose header must have the columns `required` and may have those of
    * `optional`; `unread` says that the file cannot be read. No message quotes another column's
    * name: an account may have been pasted there.
    */
  def records(
      file: Path,
      required: Vector[String],
      optional: Vector[String],
      unread: String
  ): Checked[Vector[Record]] =
    content(file, required, optional, unread).map(_.records)

  /** A file as [[content]] reads it: all its lines, the first without a byte-order mark, the names
    * of its header (none for a file without one) and its rows.
    */
  final case class Content(lines: Vector[String], header: Vector[String], records: Vector[Record])

  /** As [[records]], with the lines and the header the rows were read from. */
  def content(
      file: Path,
      required: Vector[String],
      optional: Vector[String],
      unread: String
  ): Checked[Content] =
    contentOf(file, lines(file, TheFile, unread), required, optional)

  /** As the other [[content]], of the `bytes` that `file` held when they were read. */
  def content(
      file: Path,
      bytes: Array[Byte],
      required: Vector[String],
      optional: Vector[String]
  ): Checked[Content] =
    contentOf(file, lines(bytes, TheFile), required, optional)

  private def contentOf(
      file: Path,
      lines: Either[String, Vector[String]],
      required: Vector[String],
      optional: Vector[String]
  ): Checked[Content] =
    val name = file.toString
    val columns = required.map(Field.optionalText(_).requireColumn)
    lines.left
      .map(ReadError(name, None, None, _))
      .flatMap { read =>
        // The rows are read from the lines as they are: `Tsv.records` drops the mark itself.
        val bare = withoutMark(read)
        Tsv
          .records(read.iterator, name, columns, Options)
          .map(records => Content(bare, header(bare), records.toVector))
      }
      .left
      .map { error =>
        if error.column.forall((required ++ optional).contains) then Vector(error)
        else Vector(ReadError(name, error.line, None, "the header has two columns of one name"))
      }

  /** The rows of a table that the bot wrote with the columns `required`, perhaps after one line
    * that begins with `mark`: any other line is a row, also one that starts with `#`. `None` for a
    * file that cannot be read or has no header.
    */
  def ofReport(file: Path, required: Vector[String], mark: String): Option[Vector[Record]] =
    val columns = required.map(Field.optionalText(_).requireColumn)
    for
      read <- lines(file, TheFile, "").toOption
      table = if read.headOption.exists(unmarked(_).startsWith(mark)) then read.drop(1) else read
      if withoutMark(table).exists(!_.isBlank)
      records <- Tsv
        .records(table.iterator, file.toString, columns, ReadOptions(None, true))
        .toOption
    yield records.toVector

  /** Whether a line is a comment, which no row or header is read from. */
  def isComment(line: String): Boolean = line.startsWith(Comment.toString)

  /** A line's cells, as they stand. */
  def split(line: String): Vector[String] = line.split(Tab, -1).toVector

  private def header(lines: Vector[String]): Vector[String] =
    lines
      .find(line => !line.isBlank && !isComment(line))
      .fold(Vector.empty)(split(_).map(_.trim))

  private def withoutMark(lines: Vector[String]): Vector[String] =
    lines.headOption.fold(lines)(first => lines.updated(0, unmarked(first)))

  /** A file's first line without its byte-order mark. */
  def unmarked(first: String): String = first.stripPrefix(ByteOrderMark)

  def cell(record: Record, column: String): String =
    record.cells.getOrElse(column, "").trim

  def problem(record: Record, column: String, message: String): ReadError =
    ReadError(record.file, Some(record.line), Some(column), message)

  /** A cell that must not be empty. */
  def filled(record: Record, column: String): Either[ReadError, String] =
    Some(cell(record, column))
      .filter(_.nonEmpty)
      .toRight(problem(record, column, s"no $column"))
