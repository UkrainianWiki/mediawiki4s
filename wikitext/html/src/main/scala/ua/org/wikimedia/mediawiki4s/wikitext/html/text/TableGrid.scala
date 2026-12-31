package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import scala.collection.mutable.ArrayBuffer

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Element, PlainTree}

/** Tells in which column each cell of a table stands, as a browser lays it out, where cells cover
  * places beside them and below them.
  */
final private[text] class TableGrid(budget: TableGrid.Budget):

  import TableGrid.*

  /** For each column the row in which it is free again. */
  private val freeFrom = ArrayBuffer.empty[Int]

  // scalafix:off DisableSyntax.var
  private var row = 0
  private var next = 0
  private var previous = 0
  // scalafix:on DisableSyntax.var

  /** A part of the table begins (`<thead>`, `<tbody>`, `<tfoot>`): no cell goes further than its
    * own.
    */
  def beginPart(): Unit = freeFrom.clear()

  def beginRow(): Unit =
    row += 1
    next = 0
    previous = 0

  /** Puts `cell` into its row.
    *
    * @return
    *   how many columns it stands after the cell before it, or after the beginning of the row
    */
  def place(cell: Element): Int =
    while next < freeFrom.length && freeFrom(next) > row && budget.spend(1) do next += 1
    val columns =
      val asked = Span.of(cell, "colspan").getOrElse(1).max(1).min(MostColumns)
      if budget.spend(asked - 1) then asked else 1
    Span.of(cell, "rowspan").filter(_ != 1).foreach(cover(columns, _))
    val step = next - previous
    previous = next
    next += columns
    step

  private def cover(columns: Int, rows: Int): Unit =
    val until = if rows == 0 then Int.MaxValue else row + rows.min(MostRows)
    while freeFrom.length < next + columns do freeFrom += 0
    for column <- next until next + columns do freeFrom(column) = freeFrom(column).max(until)

private[text] object TableGrid:

  /** What the tables of a page may have of covered places, or a short page of cells that cover
    * thousands of rows would have a text without end. A cell after them covers nothing but itself.
    */
  val MostCovered: Int = 100_000

  /** As browsers have it. */
  private val MostColumns = 1_000
  private val MostRows = 65_534

  final class Budget:

    // scalafix:off DisableSyntax.var
    private var left = MostCovered
    // scalafix:on DisableSyntax.var

    /** Whether `places` more may be covered. */
    def spend(places: Int): Boolean =
      val isThere = places <= left
      if isThere then left -= places
      isThere

  private object Span:

    private val Number = "[ \\t\\n\\f\\r]*+\\+?0*([0-9]{1,9})(?![0-9]).*+".r

    def of(cell: Element, attribute: String): Option[Int] =
      PlainTree.attribute(cell, attribute).collect { case Number(digits) => digits.toInt }
