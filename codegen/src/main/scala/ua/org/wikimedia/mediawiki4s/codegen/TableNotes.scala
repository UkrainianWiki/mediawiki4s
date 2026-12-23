package ua.org.wikimedia.mediawiki4s.codegen

import java.util.Locale

/** What the hand-kept file says of a column.
  *
  * @param name
  *   its Scala name, when dropping the prefix does not give a good one
  * @param kind
  *   how its values are read, when the type does not tell: one of [[TableNotes.Kinds]]
  * @param refers
  *   the column whose id it holds, as `table.column`
  * @param none
  *   the value that means none, as a dump writes it: `''` or `0`
  */
final case class ColumnNote(
    name: Option[String],
    kind: Option[String],
    refers: Option[String],
    none: Option[String]
)

/** An accepted difference between a table's schema and the table the wikis publish.
  *
  * @param inProduction
  *   true for a column that only the published table has, false for one that only the schema has
  */
final case class TableDifference(inProduction: Boolean, reason: String)

/** What the schema files do not say about the dump tables, kept by hand: `table-names.tsv`,
  * `table-columns.tsv` and `table-differences.tsv`.
  *
  * @param differences
  *   the accepted differences, by `table.column`
  */
final class TableNotes private (
    names: Map[String, TableNotes.Names],
    columns: Map[String, ColumnNote],
    val differences: Map[String, TableDifference]
):
  import TableNotes.*

  /** The name of the object generated for `table`. */
  def className(table: String): String = namesOf(table).className

  /** The job that writes `table` in a run's status. */
  def job(table: String): String = namesOf(table).job

  /** What is noted of a column, an empty note when nothing is. */
  def column(table: String, column: String): ColumnNote =
    columns.getOrElse(s"$table.$column", NoNote)

  /** Compares the files with the recorded tables: `tables` as the schemas describe them, `created`
    * as the wikis publish them, in any order of the columns. Whatever does not agree is told in one
    * `GenerationError`, a line for each.
    */
  def check(tables: Vector[SchemaTable], created: Map[String, Vector[String]]): Unit =
    val problems = nameProblems(tables) ++ columnProblems(tables) ++
      differenceProblems(tables, created)
    if problems.nonEmpty then throw GenerationError(problems.mkString("\n"))

  private def namesOf(table: String): Names =
    names.getOrElse(table, throw GenerationError(s"$NamesFile: no line for the table $table"))

  private def nameProblems(tables: Vector[SchemaTable]): Vector[String] =
    val published = tables.map(_.name)
    val missing = published.filterNot(names.contains).map(t => s"no line for the table $t")
    val unknown =
      names.keys.toVector.sorted.diff(published).map(t => s"$t is not a published table")
    (missing ++ unknown).map(problem => s"$NamesFile: $problem")

  private def columnProblems(tables: Vector[SchemaTable]): Vector[String] =
    val all =
      for
        table <- tables
        column <- table.columns
      yield (s"${table.name}.${column.name}", column.kind)
    val unknown = columns.keys.toVector.sorted
      .diff(all.map((name, _) => name))
      .map(name => s"$name is not a column of a published table's schema")
    val unsuited = all.flatMap { (name, kind) =>
      unsuitedNote(kind, columns.getOrElse(name, NoNote)).map(problem => s"$name $problem")
    }
    (unknown ++ unsuited).map(problem => s"$ColumnsFile: $problem")

  /** What of `note` does not suit a column of the schema's type `kind`. */
  private def unsuitedNote(kind: String, note: ColumnNote): Vector[String] =
    val unread = Option.when(TextTypes(kind) && note.kind.isEmpty) {
      s"is $kind: say whether it is $Text or $Bytes"
    }
    val wrongKind = note.kind.filterNot(Kinds(_)(kind)).map(k => s"is $kind and cannot be $k")
    val wrongNone = note.none
      .filterNot(NoneValues(_)(kind))
      .map(value => s"is $kind, where $value cannot mean none")
    Vector(unread, wrongKind, wrongNone).flatten

  private def differenceProblems(
      tables: Vector[SchemaTable],
      created: Map[String, Vector[String]]
  ): Vector[String] =
    val found = tables.flatMap { table =>
      val inSchema = table.columns.map(_.name)
      val inProduction = created.getOrElse(table.name, Vector.empty)
      inSchema.diff(inProduction).map(column => s"${table.name}.$column" -> false) ++
        inProduction.diff(inSchema).map(column => s"${table.name}.$column" -> true)
    }.toMap
    val unlisted = found.toVector.sorted.collect {
      case (column, inProduction)
          if !differences.get(column).exists(_.inProduction == inProduction) =>
        s"$column is ${side(inProduction)}, which no line says"
    }
    val gone = differences.toVector.sortBy((column, _) => column).collect {
      case (column, listed) if !found.get(column).contains(listed.inProduction) =>
        s"$column is listed as ${side(listed.inProduction)}, which it is not"
    }
    (unlisted ++ gone).map(problem => s"$DifferencesFile: $problem")

object TableNotes:

  private val NamesFile = "table-names.tsv"
  private val ColumnsFile = "table-columns.tsv"
  private val DifferencesFile = "table-differences.tsv"

  /** The fields of a line of each file. */
  private val NamesFields = 3
  private val ColumnsFields = 5
  private val DifferencesFields = 3

  private val Text = "text"
  private val Bytes = "bytes"

  /** The schema's types whose values are text or bytes, which the type does not tell. */
  private val TextTypes = Set("binary", "blob", "string", "text")
  private val WholeNumbers = Set("integer", "bigint", "smallint")

  /** The kinds a line may name, each with the schema's types it is for. */
  private[codegen] val Kinds: Map[String, Set[String]] = Map(
    Text -> TextTypes,
    Bytes -> TextTypes,
    "boolean" -> Set("mwtinyint"),
    "namespace" -> WholeNumbers,
    "expiry" -> Set("mwtimestamp", "datetimetz")
  )

  /** The values that may mean none, each with the schema's types it is for. */
  private val NoneValues: Map[String, Set[String]] =
    Map("''" -> TextTypes, "0" -> WholeNumbers)

  private val NoNote = ColumnNote(None, None, None, None)

  /** An empty field of a line. */
  private val Empty = "-"

  private val ColumnPath = "[A-Za-z0-9_]+\\.[A-Za-z0-9_]+".r
  private val Job = "[a-z0-9]+table".r

  private val Absent = "not in production"
  private val Extra = "only in production"
  private def side(inProduction: Boolean): String = if inProduction then Extra else Absent

  private final case class Names(className: String, job: String)

  def load(): TableNotes =
    parse(
      TsvFile.read(s"/$NamesFile"),
      TsvFile.read(s"/$ColumnsFile"),
      TsvFile.read(s"/$DifferencesFile")
    )

  /** The notes of the three files' texts; a line that is not an entry is a `GenerationError` naming
    * the file and the line.
    */
  def parse(names: String, columns: String, differences: String): TableNotes =
    TableNotes(
      entries(NamesFile, names, NamesFields)(nameEntry),
      entries(ColumnsFile, columns, ColumnsFields)(columnEntry),
      entries(DifferencesFile, differences, DifferencesFields)(differenceEntry)
    )

  /** The entries of a file by their first field, each the value `read` gives for the others. */
  private def entries[A](file: String, text: String, fields: Int)(
      read: (String, Vector[String]) => Either[String, A]
  ): Map[String, A] =
    try
      TsvFile.entries(text, fields).foldLeft(Map.empty[String, A]) { (earlier, entry) =>
        val key = entry.fields.head
        if earlier.contains(key) then throw TsvFile.bad(entry.number, s"a second line for $key")
        read(key, entry.fields.tail) match
          case Right(value)  => earlier.updated(key, value)
          case Left(problem) => throw TsvFile.bad(entry.number, s"$problem: ${entry.line}")
      }
    catch case e: IllegalArgumentException => throw GenerationError(s"$file: ${e.getMessage}")

  /** A class name is the table's name and `Table`, without the separators and in any case. */
  private def nameEntry(table: String, fields: Vector[String]): Either[String, Names] =
    fields match
      case Vector(className, job @ Job())
          if className.head.isUpper && Naming.isIdentifier(className) &&
            className.toLowerCase(Locale.ROOT) == s"${table.replace("_", "")}table" =>
        Right(Names(className, job))
      case _ => Left("not a table with its class name and job")

  private def columnEntry(column: String, fields: Vector[String]): Either[String, ColumnNote] =
    def isName(name: String) = Naming.isIdentifier(name) && name.head.isLower
    fields.map(field => Option.when(field != Empty)(field)) match
      case Vector(name, kind, refers, none)
          if ColumnPath.matches(column) && name.forall(isName) && kind.forall(Kinds.contains) &&
            refers.forall(ColumnPath.matches) && none.forall(NoneValues.contains) &&
            Vector(name, kind, refers, none).exists(_.isDefined) =>
        Right(ColumnNote(name, kind, refers, none))
      case _ => Left("not a column with its name, kind, reference and none value")

  private def differenceEntry(
      column: String,
      fields: Vector[String]
  ): Either[String, TableDifference] =
    fields match
      case Vector(Absent, reason) if ColumnPath.matches(column) =>
        Right(TableDifference(false, reason))
      case Vector(Extra, reason) if ColumnPath.matches(column) =>
        Right(TableDifference(true, reason))
      case _ => Left(s"not a column with '$Absent' or '$Extra' and the reason")
