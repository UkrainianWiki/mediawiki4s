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
  * @param remark
  *   what else a reader of the column has to know, in plain sentences
  */
final case class ColumnNote(
    name: Option[String],
    kind: Option[String],
    refers: Option[String],
    none: Option[String],
    remark: Option[String]
)

/** How a column of a published table may differ from its schema.
  *
  * @param text
  *   what a line of `table-differences.tsv` calls it
  */
enum DifferenceKind(val text: String):
  /** Only the schema has the column. */
  case Absent extends DifferenceKind("not in production")

  /** Only the published table has the column. */
  case Extra extends DifferenceKind("only in production")

  /** The published table lets the column be null and the schema does not. */
  case Nullable extends DifferenceKind("may be null in production")

/** An accepted difference between a table's schema and the table the wikis publish. */
final case class TableDifference(kind: DifferenceKind, reason: String)

/** What the schema files do not say about the dump tables, kept by hand: `table-names.tsv`,
  * `table-columns.tsv` and `table-differences.tsv`.
  *
  * @param differences
  *   the accepted differences, by `table.column`
  */
final class TableNotes private (
    names: Map[String, String],
    columns: Map[String, ColumnNote],
    val differences: Map[String, TableDifference]
):
  import TableNotes.*

  /** The name of the object generated for `table`. */
  def className(table: String): String =
    names.getOrElse(table, throw GenerationError(s"$NamesFile: ${noName(table)}"))

  /** What is noted of a column, an empty note when nothing is. */
  def column(table: String, column: String): ColumnNote =
    columns.getOrElse(s"$table.$column", NoNote)

  /** Compares the files with the recorded tables: `tables` as the schemas describe them, `created`
    * as the wikis publish them, in any order of the columns. A reference has to name one of the
    * `recorded` columns ([[TableSchema.recorded]]). Whatever does not agree is told in one
    * `GenerationError`, a line for each.
    */
  def check(
      tables: Vector[SchemaTable],
      created: Map[String, Vector[CreatedColumn]],
      recorded: Set[String]
  ): Unit =
    val problems = nameProblems(tables) ++ columnProblems(tables, recorded) ++
      differenceProblems(tables, created)
    if problems.nonEmpty then throw GenerationError(problems.mkString("\n"))

  private def noName(table: String): String =
    s"no line for the published table $table: add one with its class name to $Folder/$NamesFile"

  private def nameProblems(tables: Vector[SchemaTable]): Vector[String] =
    val published = tables.map(_.name)
    val missing = published.filterNot(names.contains).map(noName)
    val unknown =
      names.keys.toVector.sorted.diff(published).map(t => s"$t is not a published table")
    // one file for each class, also where the case of a name does not count
    val shared = names.toVector
      .groupMap((_, className) => className.toLowerCase(Locale.ROOT))((table, _) => table)
      .values
      .filter(_.size > 1)
      .map(_.sorted)
      .toVector
      .sortBy(_.head)
      .map { tables =>
        s"${tables.mkString(" and ")} have class names that are one file: " +
          tables.map(names).distinct.mkString(" and ")
      }
    (missing ++ unknown ++ shared).map(problem => s"$NamesFile: $problem")

  private def columnProblems(
      tables: Vector[SchemaTable],
      recorded: Set[String]
  ): Vector[String] =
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
    val dangling =
      for
        (name, note) <- columns.toVector.sortBy((name, _) => name)
        target <- note.refers.filterNot(recorded)
      yield s"$name refers to $target, which no schema file has"
    (unknown ++ unsuited ++ dangling).map(problem => s"$ColumnsFile: $problem")

  /** What of `note` does not suit a column of the schema's type `kind`. */
  private def unsuitedNote(kind: String, note: ColumnNote): Vector[String] =
    val unread = Option.when(TextTypes(kind) && note.kind.isEmpty) {
      s"is $kind: say whether it is $Text or $Bytes"
    }
    val wrongKind = note.kind.filterNot(Kinds(_)(kind)).map(k => s"is $kind and cannot be $k")
    val wrongNone = note.none
      .filterNot(NoneValues(_)(kind))
      .map(value => s"is $kind, where $value cannot mean none")
    val wrongReference = note.refers
      .filterNot(_ => WholeNumbers(kind))
      .map(target => s"is $kind and cannot hold the id $target")
    Vector(unread, wrongKind, wrongNone, wrongReference).flatten

  private def differenceProblems(
      tables: Vector[SchemaTable],
      created: Map[String, Vector[CreatedColumn]]
  ): Vector[String] =
    val found = tables
      .flatMap(table => differencesOf(table, created.getOrElse(table.name, Vector.empty)))
      .toMap
    val unlisted = found.toVector.sortBy((column, _) => column).collect {
      case (column, kind) if !differences.get(column).exists(_.kind == kind) =>
        s"$column: '${kind.text}', which no line says: add one with the reason to " +
          s"$Folder/$DifferencesFile"
    }
    val gone = differences.toVector.sortBy((column, _) => column).collect {
      case (column, listed) if !found.get(column).contains(listed.kind) =>
        s"$column is listed with '${listed.kind.text}', which is not so"
    }
    (unlisted ++ gone).map(problem => s"$DifferencesFile: $problem")

  /** How `table` differs from its published columns, by `table.column`. A column that only the
    * schema lets be null is no difference: its values are read all the same.
    */
  private def differencesOf(
      table: SchemaTable,
      published: Vector[CreatedColumn]
  ): Vector[(String, DifferenceKind)] =
    val inSchema = table.columns.map(_.name)
    val inProduction = published.map(_.name)
    val neverNull = table.columns.filterNot(_.nullable).map(_.name).toSet
    val nullable = published.filter(column => column.nullable && neverNull(column.name))
    val all = inSchema.diff(inProduction).map(_ -> DifferenceKind.Absent) ++
      inProduction.diff(inSchema).map(_ -> DifferenceKind.Extra) ++
      nullable.map(_.name -> DifferenceKind.Nullable)
    all.map((column, kind) => s"${table.name}.$column" -> kind)

object TableNotes:

  private val Folder = "codegen/src/main/resources"
  private val NamesFile = "table-names.tsv"
  private val ColumnsFile = "table-columns.tsv"
  private val DifferencesFile = "table-differences.tsv"

  /** The fields of a line of each file. */
  private val NamesFields = 2
  private val ColumnsFields = 6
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
    "expiry" -> Set("mwtimestamp", "datetimetz"),
    "title-text" -> TextTypes,
    "file-name" -> TextTypes,
    "category-name" -> TextTypes,
    "page-title" -> TextTypes
  )

  /** The values that may mean none, each with the schema's types it is for. */
  private val NoneValues: Map[String, Set[String]] =
    Map("''" -> TextTypes, "0" -> WholeNumbers)

  private val NoNote = ColumnNote(None, None, None, None, None)

  /** An empty field of a line. */
  private val Empty = "-"

  private val ColumnPath = "[A-Za-z0-9_]+\\.[A-Za-z0-9_]+".r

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
  private def nameEntry(table: String, fields: Vector[String]): Either[String, String] =
    fields match
      case Vector(className)
          if className.head.isUpper && Naming.isIdentifier(className) &&
            className.toLowerCase(Locale.ROOT) == s"${table.replace("_", "")}table" =>
        Right(className)
      case _ => Left("not a table with its class name")

  private def columnEntry(column: String, fields: Vector[String]): Either[String, ColumnNote] =
    def isName(name: String) = Naming.isIdentifier(name) && name.head.isLower
    fields.map(field => Option.when(field != Empty)(field)) match
      case Vector(name, kind, refers, none, remark)
          if ColumnPath.matches(column) && name.forall(isName) && kind.forall(Kinds.contains) &&
            refers.forall(ColumnPath.matches) && none.forall(NoneValues.contains) &&
            remark.forall(_.endsWith(".")) &&
            Vector(name, kind, refers, none, remark).exists(_.isDefined) =>
        Right(ColumnNote(name, kind, refers, none, remark))
      case _ => Left("not a column with its name, kind, reference, none value and remark")

  private def differenceEntry(
      column: String,
      fields: Vector[String]
  ): Either[String, TableDifference] =
    val read =
      for
        kind <- DifferenceKind.values.find(kind => fields.headOption.contains(kind.text))
        reason <- fields.lift(1)
        if ColumnPath.matches(column)
      yield TableDifference(kind, reason)
    read.toRight {
      val kinds = DifferenceKind.values.map(kind => s"'${kind.text}'").mkString(", ")
      s"not a column with one of $kinds and the reason"
    }
