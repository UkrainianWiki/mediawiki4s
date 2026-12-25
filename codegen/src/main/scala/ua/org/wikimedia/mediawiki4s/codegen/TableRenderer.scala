package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.Path

import scala.collection.immutable.SortedMap

import ScalaText.code

/** The files of the dump tables, by name, and what the generation had to say. */
final case class RenderedTables(files: Map[String, String], warnings: Vector[String])

/** The file of one table: the name of its object, its text and the warnings. */
final case class RenderedTable(className: String, source: String, warnings: Vector[String])

/** Writes the Scala object of each published dump table: a `DumpTable` with a value for each column
  * of the table's schema.
  */
object TableRenderer:

  /** Where the objects go, below the repository's root. */
  val Folder: String = "dumps/core/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/tables"

  private val Root = "ua.org.wikimedia.mediawiki4s"
  private val DumpsPackage = s"$Root.dumps"
  private val TablesPackage = s"$DumpsPackage.tables"

  /** The members of every named tuple, `Fields.Reserved` in core. */
  private[codegen] val ReservedLabels: Set[String] =
    TsvFile
      .entries(TsvFile.read("/table-reserved-labels.tsv"), 1)
      .flatMap(_.fields)
      .toSet

  /** The members that an object has as a `DumpTable`. */
  private val TableMembers = Set("tableName", "job", "column")

  /** Renders the tables recorded in `directory`, once `notes` agree with them. */
  def generate(directory: Path, notes: TableNotes): RenderedTables =
    val tables = TableSchema.read(directory)
    notes.check(tables, TableSchema.created(directory), TableSchema.recorded(directory))
    val published = TableSchema.published(directory)
    val rendered =
      for
        table <- tables
        line <- published.find(_.table == table.name)
      yield render(table, notes, line)
    RenderedTables(
      rendered.map(table => s"${table.className}.scala" -> table.source).toMap,
      rendered.flatMap(_.warnings)
    )

  /** The file of `table`, not yet formatted; `published` is its line of `published.tsv`. */
  def render(
      table: SchemaTable,
      notes: TableNotes,
      published: TableCrawl.Published
  ): RenderedTable =
    val cls = notes.className(table.name)
    val columns =
      table.columns.map(column => columnOf(table.name, cls, column, notes))
    checkNames(table.name, cls, columns)
    val enumerations = columns.flatMap(_.reading.enumeration)
    val arguments =
      Vector(table.name, published.job).map(Naming.stringLiteral).mkString(", ")
    val source = Vector(
      Vector(Header + ScalaText.packageClause(TablesPackage)),
      imports(columns),
      Vector(s"${tableDoc(table, published)}\nobject $cls extends DumpTable($arguments):"),
      columns.map(definition(cls, _)),
      enumerations.map(_.render)
    ).flatten.mkString("", "\n\n", "\n")
    RenderedTable(cls, source, enumerations.flatMap(_.warnings))

  private val Header =
    s"${Output.Header}snapshots/tables/ and codegen's table-*.tsv files.\n" +
      "// Do not edit: change the snapshot, those files or the generator, then regenerate.\n"

  private final case class Import(pkg: String, name: String)

  /** How a column's values are read: the Scala type, the expression of its `ColumnType`, and what
    * the file needs for them.
    */
  private final case class Reading(
      scalaType: String,
      reader: String,
      imported: Option[Import],
      enumeration: Option[ScalaEnum]
  )

  private object Reading:

    /** A type of the standard library that every file sees. */
    def plain(scalaType: String, reader: String): Reading =
      Reading(scalaType, s"ColumnType.$reader", None, None)

    def imported(pkg: String, scalaType: String, reader: String): Reading =
      Reading(scalaType, s"ColumnType.$reader", Some(Import(pkg, scalaType)), None)

  /** A column as its object has it. */
  private final case class TableColumn(
      schema: SchemaColumn,
      note: ColumnNote,
      difference: Option[DifferenceKind],
      label: String,
      reading: Reading,
      ownId: Boolean
  )

  private val WholeNumber = Reading.plain("Long", "long")
  private val Instant = Reading.imported("java.time", "Instant", "instant")
  private val Expiry = Reading.plain("String", "expiry")

  /** An id of the shared model; its `ColumnType` has the type's name with a small first letter. */
  private def modelId(kind: IdKind): Reading =
    val name = kind.modelName
    Reading.imported(ScalaParam.IdPackage, name, s"${name.head.toLower}${name.tail}")

  /** The columns whose ids have a type of their own, as `table.column`. */
  private val Ids: Map[String, Reading] = Map(
    "page.page_id" -> modelId(IdKind.Page),
    "revision.rev_id" -> modelId(IdKind.Revision),
    "user.user_id" -> modelId(IdKind.User),
    "logging.log_id" -> modelId(IdKind.Log),
    "linktarget.lt_id" -> Reading.imported(DumpsPackage, "LinkTargetId", "linkTargetId")
  )

  /** The kinds a line of `table-columns.tsv` names. */
  private val Kinds: Map[String, Reading] = Map(
    "text" -> Reading.plain("String", "text"),
    "bytes" -> Reading.plain("Array[Byte]", "bytes"),
    "boolean" -> Reading.plain("Boolean", "boolean"),
    "namespace" -> Reading.imported(s"$Root.title", "Namespace", "namespace"),
    "expiry" -> Expiry,
    "title-text" -> titleType("TitleText"),
    "file-name" -> titleType("FileName"),
    "category-name" -> titleType("CategoryName"),
    "page-title" -> titleType("PageTitle")
  )

  /** A title type of the shared model; its `ColumnType` has the type's name with a small first
    * letter.
    */
  private def titleType(name: String): Reading =
    Reading.imported(s"$Root.title", name, s"${name.head.toLower}${name.tail}")

  /** The schema's types that tell by themselves how a value is read. */
  private val Types: Map[String, Reading] = Map(
    "integer" -> WholeNumber,
    "bigint" -> WholeNumber,
    "smallint" -> WholeNumber,
    "mwtinyint" -> Reading.plain("Int", "int"),
    "float" -> Reading.plain("Double", "double"),
    "decimal" -> Reading.plain("BigDecimal", "decimal"),
    "mwtimestamp" -> Instant,
    "datetimetz" -> Instant
  )

  /** A value that means none, as `table-columns.tsv` writes it: its text in a dump, and what the
    * documentation calls it.
    */
  private final case class NoneValue(text: String, name: String)

  private val NoneValues: Map[String, NoneValue] =
    Map("''" -> NoneValue("", "an empty value"), "0" -> NoneValue("0", "0"))

  private def columnOf(
      table: String,
      cls: String,
      schema: SchemaColumn,
      notes: TableNotes
  ): TableColumn =
    val path = s"$table.${schema.name}"
    val note = notes.column(table, schema.name)
    val label = note.name.getOrElse(
      Renderer.guarded(path, "the column")(Naming.variable(withoutPrefix(schema.name)))
    )
    val taken = Vector(
      "a member of every named tuple" -> ReservedLabels,
      "a member of every table" -> TableMembers,
      "reserved for the members of an object" -> Naming.ReservedMembers
    ).collectFirst { case (why, members) if members(label) => why }
    taken.foreach { why =>
      throw GenerationError(
        s"$path: $label is $why: give the column another name in " +
          "table-columns.tsv"
      )
    }
    TableColumn(
      schema,
      note,
      notes.differences.get(path).map(_.kind),
      label,
      readingOf(table, cls, schema, note, label),
      note.refers.contains(path)
    )

  /** A column's name without the prefix that MediaWiki gives the columns of a table, the text up to
    * its first `_`; a name without one is kept.
    */
  private def withoutPrefix(name: String): String = name.drop(name.indexOf('_') + 1)

  private def readingOf(
      table: String,
      cls: String,
      schema: SchemaColumn,
      note: ColumnNote,
      label: String
  ): Reading =
    note.kind
      .flatMap(Kinds.get)
      .orElse(note.refers.flatMap(Ids.get))
      .orElse(Types.get(schema.kind))
      .getOrElse {
        if schema.kind != TableSchema.Enumeration then
          throw GenerationError(
            s"$table.${schema.name} is ${schema.kind}, which does not tell how its values are read"
          )
        val typeName = Naming.enumType(label)
        Reading(
          typeName,
          s"ColumnType.enumeration($typeName.of)",
          Some(Import(s"$Root.modules", "WireValue")),
          Some(ScalaEnum.ofColumn(table, schema.name, cls, typeName, schema.values))
        )
      }

  /** A name the object defines or uses, and what it comes from. */
  private final case class NameSource(name: String, source: String)

  /** The names of outside that an object may use, which none of its enumerations may shadow. */
  private val UsedNames: Vector[String] =
    val types = (Ids.values ++ Kinds.values ++ Types.values).map(_.scalaType.takeWhile(_ != '['))
    (types.toVector ++ Vector(
      "Byte",
      "Option",
      "Vector",
      "DumpTable",
      "ColumnType",
      "WireValue"
    )).distinct

  /** Refuses two columns, two enumerations or one of these and a name in use with one name. */
  private def checkNames(table: String, cls: String, columns: Vector[TableColumn]): Unit =
    val labels = columns.map(c => NameSource(c.label, s"the column ${c.schema.name}"))
    val enumerations = columns.flatMap(c =>
      c.reading.enumeration.map(e => NameSource(e.typeName, s"the enumeration of ${c.schema.name}"))
    )
    val used = (cls +: UsedNames).map(NameSource(_, "what the object uses"))
    SortedMap.from((labels ++ enumerations ++ used).groupMap(_.name)(_.source)).foreach {
      (name, sources) =>
        if sources.size > 1 then
          throw GenerationError(
            s"$table: the name $name is that of ${sources.mkString(" and of ")}: " +
              "give the column another in table-columns.tsv"
          )
    }

  /** The imports as Scalafix's `OrganizeImports` has them: java's in a block of its own, then the
    * library's, a line a package.
    */
  private def imports(columns: Vector[TableColumn]): Vector[String] =
    val base = Vector("ColumnType", "DumpTable").map(Import(DumpsPackage, _))
    val byPackage = SortedMap.from(
      (base ++ columns.flatMap(_.reading.imported)).distinct.groupMap(_.pkg)(_.name)
    )
    val (java, library) = byPackage.partition((pkg, _) => pkg.startsWith("java."))
    Vector(java, library)
      .map(_.toVector.flatMap((pkg, names) => Renderer.importOf(pkg, names.sorted)))
      .filter(_.nonEmpty)
      .map(_.mkString("\n"))

  /** The wikis that have tables an ordinary wiki lacks. */
  private val SpecialWikis = Map("wikidatawiki" -> "Wikidata's", "commonswiki" -> "Commons'")

  private def tableDoc(table: SchemaTable, published: TableCrawl.Published): String =
    val special = SpecialWikis.get(published.wiki)
    val where =
      if published.kept then
        val owner = special.getOrElse(s"${code(published.wiki)}'s")
        val ordinary = special.fold("")(_ => ", and an ordinary wiki does not have it")
        s" It was recorded from $owner run of ${code(published.run)}; " +
          s"later runs may lack it$ordinary."
      else special.fold("")(owner => s" It is in $owner dumps; an ordinary wiki does not have it.")
    documented("", table.comment, s"The table ${code(table.name)}.$where")

  private def definition(cls: String, column: TableColumn): String =
    import column.{label, reading, schema}
    val none = column.note.none.flatMap(NoneValues.get)
    val optional = none
      .map(value => s"ColumnType.noneWhen(${Naming.stringLiteral(value.text)}, ${reading.reader})")
      .orElse(Option.when(schema.nullable)(s"ColumnType.nullable(${reading.reader})"))
    val scalaType =
      if optional.isDefined then s"Option[${reading.scalaType}]" else reading.scalaType
    val name = Naming.stringLiteral(label)
    documented("  ", schema.comment, columnFacts(column, none)) + "\n" + ScalaText.define(
      "  ",
      s"val ${Naming.identifier(label)}: DumpTable.Column[$cls.type, $name, $scalaType]",
      s"column($name, ${Naming.stringLiteral(schema.name)}, ${optional.getOrElse(reading.reader)})"
    )

  /** What the schema's comment does not say: the column's name, what an id refers to, when an
    * `Option` is `None`, what a difference of the published table does to a read, and the remark.
    */
  private def columnFacts(column: TableColumn, none: Option[NoneValue]): String =
    val reference = column.note.refers.map { target =>
      if column.ownId then ", the id of the table's own rows" else s", an id of ${code(target)}"
    }
    val absent = Option.when(column.schema.nullable)(code("NULL")) ++ none.map(_.name)
    Vector(
      Some(s"The column ${code(column.schema.name)}${reference.getOrElse("")}."),
      Option.when(column.reading == Expiry)("A timestamp or `infinity`, as it is written."),
      Option.when(absent.nonEmpty)(s"`None` for ${absent.mkString(" or ")}."),
      column.difference.collect {
        case DifferenceKind.Nullable if none.isEmpty =>
          "The published table lets it be `NULL`; a `NULL` would fail the read."
        case DifferenceKind.Absent =>
          "The published table does not have it: selecting it fails with `NoColumn`."
      },
      column.note.remark.map(plain)
    ).flatten.mkString(" ")

  /** A scaladoc of the schema's comment, as plain text in one paragraph, and then `facts`. */
  private def documented(indent: String, comment: Option[String], facts: String): String =
    ScalaText.doc(indent, (comment.map(plain) ++ Vector(facts)).mkString("\n\n"))

  /** Text that neither the compiler nor scaladoc reads as anything but text. */
  private def plain(comment: String): String =
    val words = comment.trim.replaceAll("\\s+", " ")
    val text = DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text(words)))))
    CodeBlock.replaceAllIn(HelpText.scaladoc(text, _ => None), "&#123;")

  /** A brace that starts a code block (`{{{`) of scaladoc. */
  private val CodeBlock = "\\{(?=\\{\\{)".r
