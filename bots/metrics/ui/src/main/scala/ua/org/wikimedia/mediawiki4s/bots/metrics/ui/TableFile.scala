package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile

/** A row of a table: its line in the file, from 1, and a cell for each of the table's columns, as
  * it stands there.
  */
final case class TableRow(line: Long, cells: Vector[String])

/** A TSV file as a person sees it. It checks nothing, so that the table of a file with mistakes
  * opens too.
  */
final class TableFile private (val columns: Vector[String], val rows: Vector[TableRow])

object TableFile:

  private final case class Line(number: Long, text: String)

  /** The table of a file's text. As when the bot reads it, a byte-order mark is dropped, comments
    * and blank lines are skipped and the first line left is the header, its names trimmed. A cell
    * that a short row lacks is empty, and one beyond the header's columns is left out.
    */
  def read(text: String): TableFile =
    val lines = text.lines.iterator.asScala.zipWithIndex
      .map((line, index) => Line(index + 1L, if index == 0 then InputFile.unmarked(line) else line))
      .filterNot(line => line.text.isBlank || InputFile.isComment(line.text))
      .toVector
    val columns =
      lines.headOption.fold(Vector.empty)(header => InputFile.split(header.text).map(_.trim))
    val rows = lines
      .drop(1)
      .map(line =>
        TableRow(line.number, InputFile.split(line.text).padTo(columns.size, "").take(columns.size))
      )
    TableFile(columns, rows)
