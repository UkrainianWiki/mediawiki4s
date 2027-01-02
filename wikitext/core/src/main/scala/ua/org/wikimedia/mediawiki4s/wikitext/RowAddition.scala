package ua.org.wikimedia.mediawiki4s.wikitext

import RowAddition.*
import RowLayout.NewCell

/** Puts a row of `texts` below the row `above` of a table of `page`, as [[Table.addRow]] tells.
  *
  * The row is made in a small table of its own, where each text is set as that of a cell. That says
  * what is wrong with a text and how the row reads; [[TableGuard]] then looks for the same in the
  * page.
  */
private[wikitext] final class RowAddition(page: Document, above: RowPlace, texts: Vector[String]):

  private def table = above.table
  private def number = above.number

  /** The change, for [[Document.edited]] of `page`. */
  def edit: Edit =
    checkTable()
    checkPlace()
    val at = table.below(number)
    val layout = table
      .layoutBelow(number)
      .getOrElse:
        refuse(EditRefusal.Page, "the row above has cells in marks and in HTML")
    if layout.beginsLine && !table.startsLine(at) then
      refuse(EditRefusal.Page, "more stands in the line in which the row above ends")
    val lineEnd =
      if page.source.startsWith(LongLineEnd, at - LongLineEnd.length) then LongLineEnd else "\n"
    val cells = texts.zip(table.headers).map(NewCell(_, _))
    val (row, shape) = made(layout.written(cells, lineEnd), lineEnd)
    page.surroundings.conflict(row, row, at).foreach(refuse)
    val isLine = table.startsLine(at)
    val indent = if isLine && !layout.beginsLine then table.indentOf(number) else ""
    val text = s"$indent$row${if isLine then lineEnd else ""}"
    val part = Edit.Part.NewRow(what, table.table.span.start, shape.moved(indent.length))
    Edit(page.mark, Vector(Edit.Change(Span(at, at), text)), part)

  private def what: String = s"a row below ${table.nameOf(number)}"

  private def refuse(reason: EditRefusal, why: String): Nothing =
    throw EditRefusedException(reason, s"$what cannot be added: $why")

  private def checkTable(): Unit =
    if !table.table.grid.isWhole then refuse(EditRefusal.Page, TableRows.Unknown)
    if texts.size != table.columns then
      refuse(
        EditRefusal.Value,
        s"the table has ${table.columns} columns, and the cells are ${texts.size}"
      )
    if table.hasCallBetween then
      refuse(EditRefusal.Page, "a call stands between rows of the table and may give some")

  private def checkPlace(): Unit =
    if table.endsWithCallLine(number) then
      refuse(EditRefusal.Page, "a line of the cell above begins with a call and may give rows")
    if table.isJoinedAt(number + 1) then
      refuse(EditRefusal.Page, "a merged cell reaches over its place")
    if number + 1 == table.size && !page.tablePlaces.hasEnd(table.table) then
      refuse(EditRefusal.Page, "the table is not closed")

  /** The row `written`, whose cells have [[RowLayout.Plain]] for a text, with [[texts]] in its
    * cells, and how it reads.
    */
  private def made(written: String, lineEnd: String): (String, RowShape) =
    val (before, behind) = around(lineEnd)
    val small = Wikitext.parse(s"$before$written$behind", page.syntax)
    val changes = rowIn(small, before.length).toVector
      .flatMap(_.cells)
      .zip(texts)
      .zipWithIndex
      .filter { case ((_, text), _) => text.nonEmpty }
      .flatMap { case ((cell, text), n) =>
        cell.textEdit(text, () => s"column ${n + 1} of $what cannot be set").changes
      }
    val source = Edit.put(changes, small.source)
    val after = Wikitext.parse(source, page.syntax)
    val row = source.substring(before.length, source.length - behind.length)
    TableGuard
      .damage(small, changes, after)
      .fold(rowIn(after, before.length))(_ => None)
      .map(found => row -> RowShape.of(found, before.length))
      .getOrElse(refuse(EditRefusal.Value, "its texts would not be read as those of its cells"))

  /** What stands around the row in the small table, which is one as the page's. */
  private def around(lineEnd: String): (String, String) =
    if !table.table.isHtml then ("{|\n", s"$lineEnd|}")
    else if page.tablePlaces.isInMarks(table.table.span) then ("{|\n| x\n<table>", "</table>\n|}")
    else ("<table>", "</table>")

private object RowAddition:

  private val LongLineEnd = "\r\n"

  private def rowIn(page: Document, at: Int): Option[TableRow] =
    page.tables.flatMap(_.rows).find(_.span.start == at)
