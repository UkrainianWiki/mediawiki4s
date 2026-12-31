package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.util.regex.Pattern

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Using

import de.siegmar.fastcsv.reader.{CsvParseException, CsvReader, FieldMismatchStrategy}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile

/** How many cells most rows have, of those with several, and how many `rows` these are. */
private[budget] final case class CommonWidth(width: Int, rows: Int)

/** The rows of a text whose cells a separator parts, blank rows too. */
private[budget] object ExpenseRecords:

  /** With quotation marks as in a `.csv` file; or the number of the first row whose marks do not
    * match.
    */
  def quoted(text: String, separator: Char): Either[Int, Vector[Vector[String]]] =
    val read = mutable.ArrayBuffer.empty[Vector[String]]
    val reader = CsvReader
      .builder()
      .fieldSeparator(separator)
      .skipEmptyLines(false)
      .extraFieldStrategy(FieldMismatchStrategy.IGNORE)
      .missingFieldStrategy(FieldMismatchStrategy.IGNORE)
      .allowUnclosedQuote(false)
      .ofCsvRecord(text)
    try
      Using.resource(reader)(_.iterator.asScala.foreach(read += _.getFields.asScala.toVector))
      Right(read.toVector)
    catch case _: CsvParseException => Left(read.size + 1)

  /** A row a line. */
  def plain(lines: Iterator[String], separator: Char): Vector[Vector[String]] =
    val by = Pattern.quote(separator.toString)
    lines.map(_.split(by, -1).toVector.map(InputFile.unquoted)).toVector

  def commonWidth(rows: Vector[Vector[String]]): CommonWidth =
    rows
      .map(_.size)
      .filter(_ > 1)
      .groupMapReduce(identity)(_ => 1)(_ + _)
      .map((width, rows) => CommonWidth(width, rows))
      .maxByOption(of => (of.rows, of.width))
      .getOrElse(CommonWidth(1, 0))
