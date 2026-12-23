package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

/** A column of a dump table as its schema file describes it.
  *
  * @param kind
  *   MediaWiki's name for the type, such as `integer` or `mwtimestamp`
  * @param values
  *   the values of an enumeration (`mwenum`), empty for any other type
  */
final case class SchemaColumn(
    name: String,
    kind: String,
    nullable: Boolean,
    values: Vector[String],
    comment: Option[String]
)

/** A dump table as its schema file describes it. */
final case class SchemaTable(name: String, comment: Option[String], columns: Vector[SchemaColumn])

/** A column of a published table's `CREATE TABLE`. */
final case class CreatedColumn(name: String, nullable: Boolean)

/** Reads what [[TableCrawl]] recorded in `snapshots/tables/`. What cannot be read is a
  * `GenerationError` naming the file, and the table and column where there is one.
  */
object TableSchema:

  /** MediaWiki's type of an enumeration. */
  private[codegen] val Enumeration = "mwenum"

  /** A column's line of a `CREATE TABLE`; a key's line does not start with a name. */
  private val ColumnLine = "(?m)^  `([^`]+)` (.*)$".r

  /** A text of a `CREATE TABLE`: a default, a comment or an enumeration's value. */
  private val Quoted = "'(?:[^'\\\\]|\\\\.)*'"
  private val NotNull = "NOT NULL"

  /** The published tables, by name, each from the one schema file that describes it. */
  def read(directory: Path): Vector[SchemaTable] =
    val described =
      for
        file <- schemaFiles(directory)
        table <- tablesOf(file)
      yield (file.getFileName.toString, table)
    val byName = described.groupBy((_, table) => table("name").str)
    published(directory).sorted.map { name =>
      byName.getOrElse(name, Vector.empty) match
        case Vector((file, table)) => tableOf(file, name, table)
        case Vector()              => throw GenerationError(s"no file of schemas/ describes $name")
        case several               =>
          val files = several.map((file, _) => file).mkString(", ")
          throw GenerationError(s"schemas/ describes $name more than once: $files")
    }

  /** The columns of each published table's `CREATE TABLE`, in its order. */
  def created(directory: Path): Map[String, Vector[CreatedColumn]] =
    published(directory).map(table => table -> createdColumns(directory, table)).toMap

  private def createdColumns(directory: Path, table: String): Vector[CreatedColumn] =
    val file = s"created/$table.sql"
    val text =
      try Files.readString(directory.resolve(file))
      catch case e: IOException => throw unreadable(file, e)
    val columns = ColumnLine.findAllIn(text).toVector.collect { case ColumnLine(name, definition) =>
      CreatedColumn(name, !definition.replaceAll(Quoted, "").contains(NotNull))
    }
    if columns.isEmpty then throw GenerationError(s"$file has no column")
    columns

  /** Every column of the schema files as `table.column`, those of unpublished tables included. */
  def recorded(directory: Path): Set[String] =
    val columns =
      for
        file <- schemaFiles(directory)
        table <- tablesOf(file)
        column <- reading(s"schemas/${file.getFileName}: ${table("name").str}") {
          table("columns").arr.toVector.map(_("name").str)
        }
      yield s"${table("name").str}.$column"
    columns.toSet

  /** The wiki each published table was recorded from: the first of [[TableCrawl.Wikis]] with it. */
  def wikis(directory: Path): Map[String, String] = listed(directory)(TableCrawl.wikis)

  private def published(directory: Path): Vector[String] = listed(directory)(TableCrawl.published)

  /** What `read` gives of the published tables; a list that is missing or malformed is an error,
    * unlike for a crawl.
    */
  private def listed[A](directory: Path)(read: Path => A): A =
    if !Files.isRegularFile(directory.resolve(TableCrawl.PublishedFile)) then
      throw GenerationError(s"${TableCrawl.PublishedFile} is missing")
    try read(directory)
    catch
      case e: CrawlError  => throw GenerationError(e.getMessage)
      case e: IOException => throw unreadable(TableCrawl.PublishedFile, e)

  private def schemaFiles(directory: Path): Vector[Path] =
    try
      Using.resource(Files.list(directory.resolve("schemas"))) { files =>
        files.iterator.asScala.filter(_.getFileName.toString.endsWith(".json")).toVector.sorted
      }
    catch case e: IOException => throw unreadable("schemas", e)

  /** The tables of a schema file, whose names are read; their columns are not. */
  private def tablesOf(file: Path): Vector[ujson.Value] =
    val name = s"schemas/${file.getFileName}"
    try
      val tables = ujson.read(Files.readString(file)).arr.toVector
      tables.foreach(table => table("name").str)
      tables
    catch
      case e: IOException => throw unreadable(name, e)
      case NonFatal(_)    => throw GenerationError(s"$name is not a list of tables")

  private def tableOf(file: String, name: String, table: ujson.Value): SchemaTable =
    val columns = reading(s"schemas/$file: $name")(table("columns").arr.toVector)
    SchemaTable(
      name,
      comment(table),
      columns.zipWithIndex.map { (column, index) =>
        val label = column.objOpt.flatMap(_.get("name")).flatMap(_.strOpt)
        columnOf(s"schemas/$file: $name.${label.getOrElse(s"column ${index + 1}")}", column)
      }
    )

  /** A column at `where`; one that may be null says so with `notnull` false. */
  private def columnOf(where: String, column: ujson.Value): SchemaColumn = reading(where) {
    val options = column.obj.get("options").flatMap(_.objOpt)
    val kind = column("type").str
    val values = options
      .flatMap(_.get("PlatformOptions"))
      .flatMap(_.objOpt)
      .flatMap(_.get("enum_values"))
      .fold(Vector.empty)(_.arr.toVector.map(_.str))
    if kind == Enumeration && values.isEmpty then
      throw GenerationError(s"$where is an enumeration without values")
    SchemaColumn(
      column("name").str,
      kind,
      options.flatMap(_.get("notnull")).exists(!_.bool),
      values,
      comment(column)
    )
  }

  private def comment(value: ujson.Value): Option[String] =
    value.objOpt.flatMap(_.get("comment")).flatMap(_.strOpt).filterNot(_.isBlank)

  private def reading[A](where: String)(read: => A): A =
    try read
    catch
      case e: GenerationError => throw e
      case NonFatal(_)        => throw GenerationError(s"$where is not as a schema file has it")

  private def unreadable(file: String, e: IOException): GenerationError =
    GenerationError(s"$file cannot be read (${e.getClass.getSimpleName})")
