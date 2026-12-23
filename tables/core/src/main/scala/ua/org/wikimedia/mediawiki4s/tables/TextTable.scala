package ua.org.wikimedia.mediawiki4s.tables

import java.io.Writer

import scala.collection.mutable

/** Aligned columns for a terminal or a text file: a header, a rule of `-`, then a line per row. The
  * first [[TextTable.SampleRows]] rows set the widths (in code points); with a `width` the columns
  * are fitted to it and a cell that does not fit is cut, ending in [[TextTable.Cut]], and without
  * one nothing is cut. A [[Align.Right]] column pads on the left, its header too; every line loses
  * its trailing blanks.
  *
  * @param width
  *   the room a line has, a terminal's columns
  */
final case class TextTable(width: Option[Int]) extends TableFormat:

  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R] =
    TextTable.Sink(this, columns, out, onRow)

object TextTable:

  /** Between two columns. */
  val Gap: String = "  "

  /** What ends a cell cut to fit. */
  val Cut: String = "…"

  /** How many rows set the column widths; the rest are written in them. */
  val SampleRows: Int = 100

  private val RuleChar = "-"
  private val LineEnd = "\n"

  private final class Sink[R](
      table: TextTable,
      columns: Columns[R],
      out: Writer,
      onRow: () => Unit
  ) extends RowSink[R]:
    private val sample = mutable.ArrayBuffer.empty[R]
    // Set once, when the sample is laid out.
    private val laidOut = mutable.ArrayBuffer.empty[Vector[Int]]

    def emit(row: R): Unit = laidOut.headOption match
      case Some(widths) => written(widths, row)
      case None         =>
        sample += row
        if sample.size >= SampleRows then layOut()

    def finish(): Unit =
      if laidOut.isEmpty then layOut()
      out.flush()

    private def layOut(): Unit =
      val cells = sample.toVector.map(texts)
      val headers = columns.headers.map(Plain.oneLine)
      val natural = headers.indices.toVector.map { at =>
        (headers +: cells).map(row => length(row(at))).max
      }
      val widths =
        table.width.fold(natural)(room => fitted(natural, room - Gap.length * (natural.size - 1)))
      laidOut += widths
      line(widths, headers)
      out.write(widths.map(RuleChar * _).mkString(Gap) + LineEnd)
      sample.foreach(written(widths, _))
      sample.clear()

    private def written(widths: Vector[Int], row: R): Unit =
      line(widths, texts(row))
      onRow()

    private def texts(row: R): Vector[String] =
      columns.columns.map(column => Plain.oneLine(Plain.text(column.cell(row))))

    private def line(widths: Vector[Int], cells: Vector[String]): Unit =
      val shown = columns.columns.indices.map { at =>
        val text = if table.width.isDefined then cut(cells(at), widths(at)) else cells(at)
        val padding = " " * (widths(at) - length(text)).max(0)
        columns.columns(at).align match
          case Align.Left  => text + padding
          case Align.Right => padding + text
      }
      out.write(shown.mkString(Gap).stripTrailing + LineEnd)

  /** Widths that fit `room`: a column narrower than its share keeps its width, the others share
    * what is left; at least 1 each.
    */
  private[tables] def fitted(natural: Vector[Int], room: Int): Vector[Int] =
    if natural.sum <= room then natural
    else
      val narrowFirst = natural.indices.sortBy(natural).zipWithIndex
      val shared = narrowFirst.foldLeft(Fit(room, Map.empty)) { case (fit, (column, rank)) =>
        val width = math.min(natural(column), math.max(1, fit.left / (natural.size - rank)))
        Fit(fit.left - width, fit.widths.updated(column, width))
      }
      natural.indices.toVector.map(shared.widths)

  /** The room left and the widths given so far. */
  private final case class Fit(left: Int, widths: Map[Int, Int])

  /** `text` cut to `width` code points, its last one [[Cut]] when anything was cut. */
  private[tables] def cut(text: String, width: Int): String =
    if length(text) <= width then text
    else text.substring(0, text.offsetByCodePoints(0, math.max(0, width - 1))) + Cut

  private def length(text: String): Int = text.codePointCount(0, text.length)
