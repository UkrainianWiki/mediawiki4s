package ua.org.wikimedia.mediawiki4s.tables.json

import ua.org.wikimedia.mediawiki4s.tables.{Cell, Columns}

/** Cells and rows as JSON text: numbers written exactly (never through a `Double`), empty as
  * `null`, a link as its label else its title.
  */
private[json] object JsonCell:

  /** The cell's JSON. */
  def text(cell: Cell): String = cell match
    case Cell.Text(value)               => ujson.write(ujson.Str(value))
    case Cell.Whole(value)              => value.toString
    case Cell.Decimal(value)            => value.bigDecimal.toPlainString
    case Cell.Empty                     => "null"
    case Cell.PageLink(_, title, label) => label.fold(ujson.write(ujson.Str(title.value)))(text)

  /** The row as one compact object keyed by the headers, in order; a markup column gives its plain
    * form.
    */
  def row[R](columns: Columns[R], row: R): String =
    columns.columns
      .map(column => ujson.write(ujson.Str(column.header)) + ":" + text(column.cell(row)))
      .mkString("{", ",", "}")
