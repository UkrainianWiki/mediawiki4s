package ua.org.wikimedia.mediawiki4s.wikitext

/** Takes `row`, which has `nodes`, out of `page`, as [[TableRow.remove]] tells. */
private[wikitext] final class RowRemoval(
    page: Document,
    row: TableRow,
    nodes: Vector[Node],
    swallowed: Swallowed
):

  private val place = page.tablePlaces.rowPlaces(row)
  private def table = place.table
  private def number = place.number

  /** The change, for [[Document.edited]] of `page`. It asks each cell by `cellAt` what would go. */
  def edit(cellAt: (TableCell, () => String) => CellEdit): Edit =
    checkMerged()
    if number + 1 == table.size && !page.tablePlaces.hasEnd(table.table) then
      refuse(EditRefusal.Page, "the table is not closed, so the row has what follows it")
    checkTexts()
    if CellEdit.hasUnanswered(page, nodes.iterator) then
      refuse(EditRefusal.Page, "it has a call of a name that no page can have")
    val lines = table.linesOf(number)
    page.surroundings.loss(lines).foreach(refuse(EditRefusal.Page, _))
    row.cells.foreach(cellAt(_, () => what).checkLoss())
    Edit(page.mark, Vector(Edit.Change(lines, "")), Edit.Part.OldRow(table.nameOf(number)))

  private def what: String = s"${table.nameOf(number)} cannot be removed"

  private def refuse(reason: EditRefusal, why: String): Nothing =
    throw EditRefusedException(reason, s"$what: $why")

  private def checkMerged(): Unit =
    if !table.table.grid.isWhole then refuse(EditRefusal.Page, TableRows.Unknown)
    val next = number + 1
    if table.isJoinedAt(number) || (next < table.size && table.isJoinedAt(next)) then
      refuse(EditRefusal.Page, "a merged cell covers it and another row")

  /** Of what stands in no cell a call may be dropped, but a text shows before the table. */
  private def checkTexts(): Unit =
    if table.hasText(row.span) then
      refuse(EditRefusal.Page, "a text in no cell stands before its cells")
    if swallowed == Swallowed.Refuse && page.tablePlaces.hasCallLine(row.span) then
      refuse(
        EditRefusal.OtherCalls,
        "a line in it begins with a call, which may stand for rows or cells"
      )
