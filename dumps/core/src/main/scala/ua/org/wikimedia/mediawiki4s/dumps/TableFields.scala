package ua.org.wikimedia.mediawiki4s.dumps

import scala.annotation.tailrec
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.query.{Fields, RowOf}

/** A table of a wiki's database dump and its columns, each a selection of one column that `++`
  * joins with others of the same table. The library defines the tables.
  *
  * @param tableName
  *   the table's name in the database (`categorylinks`)
  * @param job
  *   the name of the job that writes the table's file, as a run's `dumpstatus.json` has it
  *   (`categorylinkstable`)
  */
abstract class DumpTable private[mediawiki4s] (val tableName: String, val job: String):

  /** The selection of the column `name` of the database, whose value a row gives under `label`. */
  protected def column[L <: String & Singleton, A](
      label: L,
      name: String,
      of: ColumnType[A]
  ): DumpTable.Column[this.type, L, A] =
    if Fields.Reserved(label) then
      throw IllegalArgumentException(
        s"$label is a member of every named tuple; give the column another label"
      )
    new TableFields(Vector(TableFields.Spec(label, name, of)))

object DumpTable:

  /** One column of the table `T`: a selection whose rows have the field `L` of the type `A`. */
  type Column[T <: DumpTable, L <: String, A] = TableFields[T, L *: EmptyTuple, A *: EmptyTuple]

/** A selection of the columns of one table: the only ones decoded when the table is read.
  *
  * `T` is the table, `N` holds the labels and `V` the types of the selected columns; a row is a
  * named tuple with exactly those fields. Selections come from the columns of a [[DumpTable]] and
  * from `++`; columns of two tables, or one label twice, do not compile.
  */
final class TableFields[T <: DumpTable, N <: Tuple, V <: Tuple] private[dumps] (
    private val specs: Vector[TableFields.Spec]
):
  type Row = RowOf[N, V]

  private val labels = specs.map(_.label)

  /** The selected columns' names in the database, in the order of the selection. */
  private[mediawiki4s] def columns: Vector[String] = specs.map(_.name)

  def ++[N2 <: Tuple, V2 <: Tuple](that: TableFields[T, N2, V2])(using
      Fields.Distinct[N, N2]
  ): TableFields[T, Tuple.Concat[N, N2], Tuple.Concat[V, V2]] =
    new TableFields(specs ++ that.specs)

  /** Finds the selected columns among those of the dump, once for all rows; the function decodes a
    * row. A column that is not there fails with [[DumpError.NoColumn]] (the first of the selection)
    * and a value that does not read, when its row is decoded, with [[DumpError.Damaged]], which
    * names the dump as `source`.
    */
  private[mediawiki4s] def reader(
      table: String,
      columns: Vector[String],
      source: String
  ): RowView => Row = reader(table, columns, TableFields.damaged(source))

  /** The same, for rows from elsewhere than a dump: `unread` gives what is thrown for a value that
    * does not read.
    */
  private[mediawiki4s] def reader(
      table: String,
      columns: Vector[String],
      unread: TableFields.Unread
  ): RowView => Row =
    val cells = specs.map(_.in(table, columns, unread)).toArray
    row => RowOf.build[N, V](labels, TableFields.values(cells, row))

private[dumps] object TableFields:

  /** What is thrown for a value that does not read: from its column's name in the database, whether
    * it is `NULL`, which is looked up only when asked, and the failure of reading it, whose message
    * may hold the value.
    */
  type Unread = (String, () => Boolean, Throwable) => Throwable

  /** One selected column: its label, its name in the database and how its value is read. */
  final case class Spec(label: String, name: String, of: ColumnType[?]):

    /** The column at its place among the dump's. */
    def in(
        table: String,
        columns: Vector[String],
        unread: Unread
    ): Cell =
      val index = columns.indexOf(name)
      if index < 0 then throw DumpError.NoColumn(table, name)
      Cell(name, of, index, unread)

  /** A selected column at its place in the rows of one dump. */
  final class Cell(
      name: String,
      of: ColumnType[?],
      index: Int,
      unread: Unread
  ):

    /** The value, as a tuple holds it. */
    def read(row: RowView): Object =
      try of.read(row, index).asInstanceOf[Object]
      catch case NonFatal(failure) => throw unread(name, () => row.isNull(index), failure)

  /** The failure of a value of the dump `source`. It does not carry its cause, whose message may
    * hold the value.
    */
  private def damaged(source: String): Unread = (column, isNull, _) =>
    val what =
      if isNull() then s"the column $column holds NULL"
      else s"a value of the column $column does not read"
    DumpError.Damaged(s"$source: $what")

  private def values(cells: Array[Cell], row: RowView): Array[Object] =
    val read = new Array[Object](cells.length)
    @tailrec
    def loop(at: Int): Array[Object] =
      if at == cells.length then read
      else
        read(at) = cells(at).read(row)
        loop(at + 1)
    loop(0)
