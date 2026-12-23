package ua.org.wikimedia.mediawiki4s.tables.json

import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns}

/** The columns of rows that are JSON values, as `mwx` shows an API's answers in a table or CSV. */
object JsonColumns:

  /** The most columns taken. */
  val MaxColumns: Int = 20

  /** The column a row that is not an object is shown in. */
  val ValueColumn: String = "value"

  /** The columns of `first`: its scalar fields (all its fields when none is scalar), at most
    * [[MaxColumns]], or [[ValueColumn]] when it is not an object. A cell is a string as it is,
    * `null` empty, anything else compact JSON; a later row that is not an object goes in the first
    * column, the others empty. Every column is left-aligned.
    */
  def fromFirst(first: ujson.Value): Columns[ujson.Value] = first.objOpt match
    case None         => Columns(Column.cell[ujson.Value](ValueColumn, Align.Left)(cell))
    case Some(fields) =>
      val scalar = fields.collect { case (key, value) if isScalar(value) => key }.toVector
      val names = (if scalar.nonEmpty then scalar else fields.keys.toVector).take(MaxColumns)
      Columns(
        names.zipWithIndex.map((name, at) =>
          Column.cell[ujson.Value](name, Align.Left)(row =>
            row.objOpt match
              case Some(rowFields) => rowFields.get(name).fold(Cell.Empty)(cell)
              case None            => if at == 0 then cell(row) else Cell.Empty
          )
        )*
      )

  private def isScalar(value: ujson.Value): Boolean = value match
    case _: ujson.Obj | _: ujson.Arr => false
    case _                           => true

  private def cell(value: ujson.Value): Cell = value match
    case ujson.Str(text) => Cell.Text(text)
    case ujson.Null      => Cell.Empty
    case other           => Cell.Text(ujson.write(other))
