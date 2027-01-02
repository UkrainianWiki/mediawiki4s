package ua.org.wikimedia.mediawiki4s.wikitext

/** How a row reads: the places of the row, of its attributes and of its cells with their contents
  * and attributes, counted from where its source begins, and what the cells are.
  */
private[wikitext] final case class RowShape(
    places: Vector[Span],
    cells: Vector[(Boolean, Covered)]
):

  /** The same with so many characters more before the row. */
  def moved(by: Int): RowShape =
    copy(places = places.map(span => Span(span.start + by, span.end + by)))

private[wikitext] object RowShape:

  /** That of `row`, whose source begins at `from`. */
  def of(row: TableRow, from: Int): RowShape =
    val places = Vector(row.span, row.attributes) ++
      row.cells.flatMap(cell => Vector(cell.span, cell.content, cell.attributes))
    RowShape(places, row.cells.map(cell => cell.isHeader -> cell.covered)).moved(-from)
